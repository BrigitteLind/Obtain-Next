package dev.bikram.obtainnext

import android.app.Application
import android.app.UiModeManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.AppStrings
import dev.bikram.obtainnext.data.AppUiState
import dev.bikram.obtainnext.data.BackupCodec
import dev.bikram.obtainnext.data.CheckResult
import dev.bikram.obtainnext.data.GitHubTokenStore
import dev.bikram.obtainnext.data.InstallBatch
import dev.bikram.obtainnext.data.InstallCoordinator
import dev.bikram.obtainnext.data.InstallEvent
import dev.bikram.obtainnext.data.InstallMethod
import dev.bikram.obtainnext.data.InstalledIconCache
import dev.bikram.obtainnext.data.Installer
import dev.bikram.obtainnext.data.InstallerOption
import dev.bikram.obtainnext.data.PermissionHelper
import dev.bikram.obtainnext.data.RootInstaller
import dev.bikram.obtainnext.data.RootResult
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.ShizukuInstaller
import dev.bikram.obtainnext.data.ShizukuStatus
import dev.bikram.obtainnext.data.SourceResolver
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.ThirdPartyInstaller
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.UpdateWorker
import dev.bikram.obtainnext.data.canInstall
import dev.bikram.obtainnext.data.checkInOrder
import dev.bikram.obtainnext.data.cleanTextOrNull
import dev.bikram.obtainnext.data.installedVersionOf
import dev.bikram.obtainnext.data.sameSourceAs
import dev.bikram.obtainnext.data.sortApps
import dev.bikram.obtainnext.data.uiState
import dev.bikram.obtainnext.data.withRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface UiEvent {
    data class RequestInstallPermission(val requestId: String) : UiEvent
    data class Removed(val app: TrackedApp) : UiEvent
}

data class UpdateReport(val installed: Int, val failures: List<String>)

class ObtainXViewModel(app: Application) : AndroidViewModel(app) {

    private val store = AppStore.get(app)
    private val tokens = GitHubTokenStore(app)
    private val tokenLock = Mutex()
    private val _hasGitHubToken = MutableStateFlow(false)
    val hasGitHubToken: StateFlow<Boolean> = _hasGitHubToken
    private val _report = MutableStateFlow<UpdateReport?>(null)
    val report: StateFlow<UpdateReport?> = _report
    private val installer = Installer(app)
    private val rootInstaller = RootInstaller()
    private val shizukuInstaller = ShizukuInstaller(app)
    private val thirdPartyInstaller = ThirdPartyInstaller(app)

    val apps: StateFlow<List<TrackedApp>> = store.apps
    val settings: StateFlow<Settings> = store.settings
    internal val permissions = PermissionHelper(app, viewModelScope) {
        updateSettings { it.copy(backgroundChecks = true) }
    }

    val downloadProgress: StateFlow<Map<String, Float>> = installer.progress
    val downloading: StateFlow<Set<String>> = installer.downloading

    val installedVersions = MutableStateFlow<Map<String, String?>>(emptyMap())
    val refreshing = MutableStateFlow(false)
    val checking = MutableStateFlow<Set<String>>(emptySet())
    val busyInstalling = MutableStateFlow<Set<String>>(emptySet())

    /** null = still checking, true = su granted root, false = unavailable or denied. */
    val rootAvailable: MutableStateFlow<Boolean?> = MutableStateFlow(null)

    val shizukuStatus: StateFlow<ShizukuStatus> = shizukuInstaller.status
    private val _thirdPartyInstallers = MutableStateFlow<List<InstallerOption>>(emptyList())
    val thirdPartyInstallers: StateFlow<List<InstallerOption>> = _thirdPartyInstallers

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages

    private val _events = Channel<UiEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()
    private val coordinator = InstallCoordinator(
        app, store, installer, rootInstaller, shizukuInstaller, thirdPartyInstaller, rootAvailable, busyInstalling,
        onEvent = ::onInstallEvent,
        onMessage = { _messages.tryEmit(it) },
        requestPermission = { id -> _events.trySend(UiEvent.RequestInstallPermission(id)) },
    )

    /** Apps merged with live install state and ordered by the fixed home-list order. */
    val appStates: StateFlow<List<AppUiState>> =
        combine(store.apps, installedVersions) { list, versions ->
            sortApps(list.map { it.uiState(versions) })
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        AppStrings.init(app)
        AppStrings.setLanguage(store.settings.value.language)
        viewModelScope.launch { installer.cleanup() }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                thirdPartyInstaller.cleanupStale()
            } catch (_: Exception) {
                // Startup housekeeping must not crash the app; a later handoff retries cleanup.
            }
        }
        shizukuInstaller.start()
        viewModelScope.launch(Dispatchers.IO) {
            tokenLock.withLock { _hasGitHubToken.value = runCatching { tokens.hasToken() }.getOrDefault(false) }
        }
        if (InstallMethod.fromId(settings.value.installMethod) == InstallMethod.ROOT) refreshRootState()
        refreshThirdPartyInstallers()
        UpdateWorker.schedule(app, settings.value.backgroundChecks)
        configureLaunchTheme(settings.value.themeMode)
        refreshInstalledVersions()
        if (store.settings.value.checkOnLaunch && store.apps.value.isNotEmpty()) {
            viewModelScope.launch {
                delay(500)
                refreshAll(silent = true)
            }
        }
    }

    // ------------------------------------------------------ installed state

    fun refreshInstalledVersions() {
        val pm = getApplication<Application>().packageManager
        installedVersions.value = store.apps.value.mapNotNull { cleanTextOrNull(it.packageName) }
            .distinct().associateWith(pm::installedVersionOf)
    }

    fun refreshRootState() {
        viewModelScope.launch {
            rootAvailable.value = rootInstaller.isAvailable()
        }
    }

    /** Re-reads Shizuku's binder and runtime permission state (e.g. after returning from manager). */
    fun refreshShizukuState() {
        shizukuInstaller.refresh()
    }

    /** Shows the Shizuku permission dialog, or opens the manager when it cannot be shown. */
    fun requestShizukuPermission() {
        shizukuInstaller.requestPermission()
    }

    /** Re-queries user-installed apps that can handle APK installation. */
    fun refreshThirdPartyInstallers() {
        viewModelScope.launch {
            _thirdPartyInstallers.value = withContext(Dispatchers.IO) {
                thirdPartyInstaller.availableInstallers()
            }
        }
    }

    fun onAppResume() {
        // Also runs on return from notification and OEM app-list permission settings.
        permissions.refresh()
        refreshInstalledVersions()
        InstalledIconCache.clear()
        refreshShizukuState()
        refreshThirdPartyInstallers()
    }

    override fun onCleared() {
        shizukuInstaller.stop()
        super.onCleared()
    }

    fun isPermissionPending(requestId: String) = coordinator.isPermissionPending(requestId)

    fun onPermissionResult(requestId: String) = coordinator.onPermissionResult(requestId)

    private fun onInstallEvent(event: InstallEvent) {
        when (event) {
            is InstallEvent.Success -> {
                store.update(event.appId) { app ->
                    app.copy(
                        installedVersion = cleanTextOrNull(event.version) ?: cleanTextOrNull(app.latestVersion),
                        lastError = null,
                    )
                }
                InstalledIconCache.clear()
                refreshInstalledVersions()
                val name = store.apps.value.find { it.id == event.appId }?.name ?: AppStrings.get(R.string.app_name)
                val template = when {
                    event.viaRoot -> R.string.msg_installed_via_root
                    event.viaShizuku -> R.string.msg_installed_via_shizuku
                    else -> R.string.msg_installed
                }
                _messages.tryEmit(AppStrings.get(template, name, cleanTextOrNull(event.version).orEmpty()).trim())
            }

            is InstallEvent.HandedOff -> {
                // Third-party installers are asynchronous and give no result callback; do not mark
                // the app installed here. onAppResume() refreshes the real installed version.
                val name = store.apps.value.find { it.id == event.appId }?.name ?: AppStrings.get(R.string.app_name)
                _messages.tryEmit(AppStrings.get(R.string.msg_install_handed_off, name))
            }

            is InstallEvent.Failed -> {
                InstalledIconCache.clear()
                _messages.tryEmit(AppStrings.get(R.string.msg_install_failed, event.message))
            }
        }
    }

    // ------------------------------------------------------------- refresh

    private suspend fun fetch(app: TrackedApp): AppRelease {
        val token = if (app.sourceType == SourceType.GITHUB) withContext(Dispatchers.IO) {
            tokenLock.withLock { tokens.read() }
        } else null
        return SourceResolver.fetch(app, token)
    }

    private suspend fun check(app: TrackedApp): CheckResult {
        val skipped = CheckResult(app, AppStrings.get(R.string.batch_skipped))
        if (app.id in checking.value) return skipped
        checking.update { it + app.id }
        try {
            val release = fetch(app)
            var result = skipped
            withContext(Dispatchers.IO) {
                store.update(app.id) { current ->
                    if (!current.sameSourceAs(app) || current.lastCheckedAt != app.lastCheckedAt) current
                    else current.withRelease(release).also { result = CheckResult(it) }
                }
            }
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = e.message ?: AppStrings.get(R.string.msg_check_failed_short)
            withContext(Dispatchers.IO) {
                store.update(app.id) { current ->
                    if (!current.sameSourceAs(app) || current.lastCheckedAt != app.lastCheckedAt) current
                    else current.copy(lastError = detail, lastCheckedAt = System.currentTimeMillis())
                }
            }
            return CheckResult(app, detail)
        } finally {
            checking.update { it - app.id }
        }
    }

    fun refreshApp(id: String, silent: Boolean = false) {
        val app = apps.value.find { it.id == id } ?: return
        if (id in checking.value) return
        viewModelScope.launch {
            val (updated, error) = check(app)
            refreshInstalledVersions()
            if (silent) return@launch
            val msg = if (error != null) AppStrings.get(R.string.msg_check_failed, error) else {
                val name = updated.name
                val latest = updated.latestVersion ?: AppStrings.get(R.string.unknown)
                when (updated.uiState(installedVersions.value).status) {
                    UpdateStatus.UPDATE_AVAILABLE -> AppStrings.get(R.string.msg_app_update_available, name, latest)
                    UpdateStatus.UP_TO_DATE -> AppStrings.get(R.string.msg_app_up_to_date, name)
                    UpdateStatus.NOT_INSTALLED -> AppStrings.get(R.string.msg_app_latest, name, latest)
                }
            }
            _messages.tryEmit(msg)
        }
    }

    fun refreshAll(silent: Boolean = false) = runBatch(install = false, silent = silent)

    fun updateAll() = runBatch(install = true, silent = false)

    private fun runBatch(install: Boolean, silent: Boolean) {
        if (!refreshing.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val results = checkInOrder(apps.value, ::check)
                refreshInstalledVersions()
                if (install) {
                    installChecked(results)
                } else if (!silent) {
                    val failed = results.count { it.error != null }
                    _messages.tryEmit(when {
                        results.isEmpty() -> AppStrings.get(R.string.msg_no_apps_to_check)
                        failed == 0 -> AppStrings.get(R.string.msg_checked_count, results.size)
                        else -> AppStrings.get(R.string.msg_checked_summary, results.size - failed, failed)
                    })
                }
            } finally {
                refreshing.value = false
            }
        }
    }

    private suspend fun installChecked(results: List<CheckResult>) {
        val failures = results.mapNotNull { result ->
            result.error?.let { "${result.app.name}: $it" }
        }.toMutableList()
        val queue = results.filter { it.canInstall(it.app, installedVersions.value) }
        val batch = InstallBatch()
        var installed = 0
        var handedOff: String? = null
        if (queue.isNotEmpty()) _messages.tryEmit(AppStrings.get(R.string.msg_updating, queue.size))
        for (result in queue) {
            val app = result.app
            val current = apps.value.find { it.id == app.id } ?: continue
            // Re-check after every system dialog. A version may since have been skipped or installed.
            if (!result.canInstall(current, installedVersions.value)) continue
            when (val event = coordinator.install(app.id, batch)) {
                is InstallEvent.Success -> installed++
                is InstallEvent.HandedOff -> {
                    // The chooser now covers Obtain-Next; starting another background activity would
                    // be blocked on modern Android, so stop the batch until the user returns.
                    handedOff = app.name
                    break
                }
                is InstallEvent.Failed -> failures += "${app.name}: ${event.message}"
            }
        }
        if (failures.isNotEmpty()) _report.value = UpdateReport(installed, failures)
        val handed = handedOff
        when {
            handed != null -> _messages.tryEmit(AppStrings.get(R.string.msg_batch_handed_off, handed))
            failures.isNotEmpty() -> Unit
            results.isEmpty() -> _messages.tryEmit(AppStrings.get(R.string.msg_no_apps_to_check))
            queue.isEmpty() -> _messages.tryEmit(AppStrings.get(R.string.msg_all_up_to_date))
            else -> _messages.tryEmit(AppStrings.get(R.string.batch_result, installed, 0))
        }
    }

    fun dismissReport() { _report.value = null }

    // ----------------------------------------------------------- add / edit

    fun addApp(
        rawUrl: String,
        includePrereleases: Boolean,
        nameOverride: String,
        versionRegex: String,
        apkFilterRegex: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val url = rawUrl.trim()
        if (url.isBlank()) {
            onResult(false, AppStrings.get(R.string.msg_enter_url))
            return
        }
        val normalized = url.trimEnd('/').lowercase()
        val duplicate = store.apps.value.find { it.url.trim().trimEnd('/').lowercase() == normalized }
        if (duplicate != null) {
            onResult(false, AppStrings.get(R.string.msg_already_tracked, duplicate.name))
            return
        }
        viewModelScope.launch {
            try {
                val type = SourceResolver.detectSource(url)
                val seed = TrackedApp(
                    id = AppStore.newId(),
                    url = url,
                    sourceType = type,
                    name = "",
                    includePrereleases = includePrereleases,
                    versionRegex = versionRegex.trim().takeIf { it.isNotEmpty() },
                    apkFilterRegex = apkFilterRegex.trim().takeIf { it.isNotEmpty() },
                )
                val rel = fetch(seed)
                val app = seed.withRelease(rel).copy(
                    name = nameOverride.trim().ifBlank { rel.name.ifBlank { url } },
                    author = rel.author,
                    addedAt = System.currentTimeMillis(),
                )
                if (store.appendUnique(listOf(app)) == 0) {
                    onResult(false, AppStrings.get(R.string.msg_already_tracked, app.name))
                    return@launch
                }
                refreshInstalledVersions()
                _messages.tryEmit(AppStrings.get(R.string.msg_added, app.name, app.latestVersion.orEmpty()).trim())
                onResult(true, null)
            } catch (e: Exception) {
                onResult(false, e.message ?: AppStrings.get(R.string.msg_could_not_resolve))
            }
        }
    }

    fun updateOptions(
        id: String,
        name: String,
        versionRegex: String,
        apkFilterRegex: String,
        includePrereleases: Boolean,
    ) {
        store.update(id) {
            it.copy(
                name = name.trim().ifBlank { it.name },
                versionRegex = versionRegex.trim().takeIf { v -> v.isNotEmpty() },
                apkFilterRegex = apkFilterRegex.trim().takeIf { v -> v.isNotEmpty() },
                includePrereleases = includePrereleases,
            )
        }
        _messages.tryEmit(AppStrings.get(R.string.msg_options_saved))
        refreshApp(id, silent = true)
    }

    fun setIncludePrereleases(id: String, value: Boolean) {
        store.update(id) { it.copy(includePrereleases = value) }
        refreshApp(id, silent = true)
    }

    fun togglePin(id: String) {
        store.update(id) { it.copy(pinned = !it.pinned) }
    }

    fun skipVersion(id: String) {
        val app = store.apps.value.find { it.id == id } ?: return
        val v = app.latestVersion ?: return
        store.update(id) { it.copy(skipVersion = if (it.skipVersion == v) null else v) }
        _messages.tryEmit(
            if (app.skipVersion == v) {
                AppStrings.get(R.string.msg_version_unskipped, v)
            } else {
                AppStrings.get(R.string.msg_version_skipped, v)
            },
        )
    }

    fun deleteApp(id: String) {
        val app = store.apps.value.find { it.id == id } ?: return
        store.remove(id)
        _events.trySend(UiEvent.Removed(app))
    }

    fun undoDelete(app: TrackedApp) {
        if (store.appendUnique(listOf(app)) == 0) {
            _messages.tryEmit(AppStrings.get(R.string.restore_conflict))
        } else refreshInstalledVersions()
    }

    fun downloadAndInstall(appId: String) {
        viewModelScope.launch { coordinator.install(appId) }
    }

    // ---------------------------------------------------------- app actions

    fun openApp(pkg: String?) {
        if (pkg.isNullOrBlank()) {
            _messages.tryEmit(AppStrings.get(R.string.msg_package_unknown))
            return
        }
        val ctx = getApplication<Application>()
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            _messages.tryEmit(AppStrings.get(R.string.msg_could_not_launch, pkg))
            return
        }
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun openUrl(url: String) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { _messages.tryEmit(AppStrings.get(R.string.msg_no_browser)) }
    }

    fun copyApkLink(url: String) {
        val ctx = getApplication<Application>()
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("APK link", url))
        _messages.tryEmit(AppStrings.get(R.string.msg_copied_apk_link))
    }

    private fun openSystemUninstall(ctx: Application, pkg: String) {
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun uninstallApp(pkg: String?) {
        if (pkg.isNullOrBlank()) return
        val ctx = getApplication<Application>()
        val method = InstallMethod.fromId(store.settings.value.installMethod)
        if (method == InstallMethod.ROOT && rootAvailable.value == true) {
            viewModelScope.launch {
                when (val result = rootInstaller.uninstall(pkg)) {
                    RootResult.Success -> {
                        store.apps.value.filter { it.packageName == pkg }.forEach { app ->
                            store.update(app.id) { it.copy(installedVersion = null) }
                        }
                        refreshInstalledVersions()
                        _messages.tryEmit(AppStrings.get(R.string.msg_uninstalled_via_root, pkg))
                    }

                    RootResult.Unavailable -> {
                        rootAvailable.value = false
                        openSystemUninstall(ctx, pkg)
                    }

                    is RootResult.Failed -> {
                        _messages.tryEmit(AppStrings.get(R.string.msg_root_uninstall_failed, result.message))
                    }
                }
            }
            return
        }
        openSystemUninstall(ctx, pkg)
    }

    // ------------------------------------------------------------ settings

    fun saveGitHubToken(token: String) {
        viewModelScope.launch {
            tokenLock.withLock {
                try {
                    withContext(Dispatchers.IO) { tokens.save(token) }
                    _hasGitHubToken.value = token.isNotBlank()
                    _messages.tryEmit(AppStrings.get(
                        if (token.isBlank()) R.string.credential_cleared else R.string.credential_saved,
                    ))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    _messages.tryEmit(AppStrings.get(R.string.credential_error))
                }
            }
        }
    }

    private fun configureLaunchTheme(mode: Int) {
        if (Build.VERSION.SDK_INT >= 31) {
            val night = when (AppStore.normalizeThemeMode(mode)) {
                1 -> UiModeManager.MODE_NIGHT_NO
                2 -> UiModeManager.MODE_NIGHT_YES
                else -> UiModeManager.MODE_NIGHT_AUTO
            }
            getApplication<Application>().getSystemService(UiModeManager::class.java)?.setApplicationNightMode(night)
        }
    }

    fun updateSettings(transform: (Settings) -> Settings) {
        val previous = settings.value
        store.updateSettings { current ->
            val next = transform(current)
            // Keep the legacy rootInstall flag in sync with the explicit install method.
            next.copy(rootInstall = InstallMethod.fromId(next.installMethod) == InstallMethod.ROOT)
        }
        val next = settings.value
        AppStrings.setLanguage(next.language)
        if (previous.themeMode != next.themeMode) configureLaunchTheme(next.themeMode)
        if (previous.backgroundChecks != next.backgroundChecks) {
            UpdateWorker.schedule(getApplication<Application>(), next.backgroundChecks)
        }
        val previousMethod = InstallMethod.fromId(previous.installMethod)
        val nextMethod = InstallMethod.fromId(next.installMethod)
        if (nextMethod == InstallMethod.ROOT && previousMethod != InstallMethod.ROOT) refreshRootState()
        if (nextMethod == InstallMethod.SHIZUKU && previousMethod != InstallMethod.SHIZUKU) refreshShizukuState()
        if (nextMethod == InstallMethod.THIRD_PARTY && previousMethod != InstallMethod.THIRD_PARTY) {
            refreshThirdPartyInstallers()
        }
    }

    // -------------------------------------------------------------- backup

    private suspend fun importBackup(text: String): Int {
        val decoded = withContext(Dispatchers.Default) { BackupCodec.decode(text, apps.value) }
        val count = withContext(Dispatchers.IO) { store.appendUnique(decoded.apps) }
        decoded.settings?.let { parsed ->
            updateSettings { current ->
                parsed.copy(
                    rootInstall = current.rootInstall,
                    installMethod = current.installMethod,
                    thirdPartyInstallerPackage = current.thirdPartyInstallerPackage,
                    backgroundChecks = current.backgroundChecks,
                )
            }
        }
        refreshInstalledVersions()
        return count
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val json = BackupCodec.encode(apps.value, settings.value)
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException(AppStrings.get(R.string.msg_cannot_open_file))
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
                _messages.tryEmit(AppStrings.get(R.string.msg_backup_exported, store.apps.value.size))
            } catch (e: Exception) {
                _messages.tryEmit(
                    AppStrings.get(R.string.msg_export_failed, e.message ?: AppStrings.get(R.string.msg_unknown_error)),
                )
            }
        }
    }

    fun importBackupFrom(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val input = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException(AppStrings.get(R.string.msg_cannot_open_file))
                    input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val count = importBackup(text)
                _messages.tryEmit(
                    if (count > 0) {
                        AppStrings.get(R.string.msg_imported, count)
                    } else {
                        AppStrings.get(R.string.msg_no_new_apps)
                    },
                )
            } catch (e: Exception) {
                _messages.tryEmit(
                    AppStrings.get(
                        R.string.msg_import_failed,
                        AppStrings.get(R.string.msg_invalid_backup_file),
                    ),
                )
            }
        }
    }
}
