package dev.bikram.obtainnext

import android.app.Application
import android.app.UiModeManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.bikram.obtainnext.data.AppRelease
import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.AppStrings
import dev.bikram.obtainnext.data.AppUiState
import dev.bikram.obtainnext.data.BackupCodec
import dev.bikram.obtainnext.data.CustomIconStore
import dev.bikram.obtainnext.data.IconBackupZip
import dev.bikram.obtainnext.data.InstalledCandidate
import dev.bikram.obtainnext.data.CheckResult
import dev.bikram.obtainnext.data.DownloadRuntime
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
import dev.bikram.obtainnext.data.UpdateHealthReport
import dev.bikram.obtainnext.data.UpdateStatus
import dev.bikram.obtainnext.data.UpdateWorker
import dev.bikram.obtainnext.data.canInstall
import dev.bikram.obtainnext.data.checkInOrder
import dev.bikram.obtainnext.data.cleanTextOrNull
import dev.bikram.obtainnext.data.bulkSourcesFromPackages
import dev.bikram.obtainnext.data.filterInstalledCandidates
import dev.bikram.obtainnext.data.installedVersionCodeOf
import dev.bikram.obtainnext.data.installedVersionOf
import dev.bikram.obtainnext.data.normalizeBulkSource
import dev.bikram.obtainnext.data.sameSourceAs
import dev.bikram.obtainnext.data.sortApps
import dev.bikram.obtainnext.data.uiState
import dev.bikram.obtainnext.data.uniqueBulkUrls
import dev.bikram.obtainnext.data.parseBulkUrls
import dev.bikram.obtainnext.data.updateHealth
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

/** Preview of a backup file before selective import. */
data class BackupPreview(
    val apps: List<TrackedApp>,
    val settings: Settings?,
    val duplicates: Set<String>,
    /** Custom icons carried by a ZIP backup (key -> PNG bytes); empty for plain JSON backups. */
    val customIcons: Map<String, ByteArray> = emptyMap(),
)

/** A backup source: raw JSON text or the bytes of a `.json` / `.zip` file. */
sealed interface BackupInput {
    data class JsonText(val text: String) : BackupInput
    data class FileBytes(val bytes: ByteArray) : BackupInput
}

private data class ParsedRestore(
    val decoded: BackupCodec.Decoded,
    val icons: Map<String, ByteArray>,
    val replaceIcons: Boolean,
)

private const val MAX_BACKUP_INPUT_BYTES = 64 * 1024 * 1024

class ObtainXViewModel(app: Application) : AndroidViewModel(app) {

    private val store = AppStore.get(app)
    private val customIconStore = CustomIconStore.get(app)
    /** key -> revision of the stored custom icons; observed by the UI to refresh icons. */
    val customIconVersions: StateFlow<Map<String, Long>> = customIconStore.versions
    private val tokens = GitHubTokenStore(app)
    private val tokenLock = Mutex()
    private val _hasGitHubToken = MutableStateFlow(false)
    val hasGitHubToken: StateFlow<Boolean> = _hasGitHubToken
    private val _report = MutableStateFlow<UpdateReport?>(null)
    val report: StateFlow<UpdateReport?> = _report
    private val _lastReleases = MutableStateFlow<Map<String, AppRelease>>(emptyMap())
    /** Update-health summary for every tracked app, derived from persisted state and the last release. */
    val healthReports: StateFlow<Map<String, UpdateHealthReport>> =
        combine(store.apps, _lastReleases) { list, releases ->
            list.associate { app -> app.id to app.updateHealth(release = releases[app.id]) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val installer = Installer(app, DownloadRuntime.registry)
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
    /** Queued, downloading or verifying apps; shared with the notification cancel action. */
    val activeDownloads: StateFlow<Set<String>> = DownloadRuntime.registry.active

    val installedVersions = MutableStateFlow<Map<String, String?>>(emptyMap())
    /** Long versionCodes read live from PackageManager, in step with [installedVersions]. */
    val installedVersionCodes = MutableStateFlow<Map<String, Long?>>(emptyMap())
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
        combine(store.apps, installedVersions, installedVersionCodes) { list, versions, codes ->
            sortApps(list.map { app ->
                val state = app.uiState(versions, codes)
                // On-demand apps are hidden from the main list; track-only apps are informational.
                // Neither may report UPDATE_AVAILABLE, inflate the update badge, or rank as an update.
                if ((app.onDemandOnly || app.trackOnly) && state.status == UpdateStatus.UPDATE_AVAILABLE) {
                    state.copy(status = UpdateStatus.UP_TO_DATE)
                } else state
            })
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
        val packages = store.apps.value.mapNotNull { cleanTextOrNull(it.packageName) }.distinct()
        installedVersions.value = packages.associateWith(pm::installedVersionOf)
        // versionCode matching needs the numeric code from the very same live lookup. It is
        // kept separate so versionName matching keeps working when the code is unavailable.
        installedVersionCodes.value = packages.associateWith(pm::installedVersionCodeOf)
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

            is InstallEvent.Cancelled -> {
                // A user cancel is not an error: keep the installed state and only acknowledge it.
                _messages.tryEmit(AppStrings.get(R.string.msg_download_cancelled))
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
                    else {
                        val updated = current.withRelease(release, settings.value.minUpdateAgeDays)
                        val next = if (updated.latestVersion != app.latestVersion) {
                            updated.copy(updateHealthDismissedVersion = null)
                        } else updated
                        _lastReleases.update { it + (app.id to release) }
                        result = CheckResult(next)
                        next
                    }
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
                    else current.copy(
                        lastError = detail,
                        lastCheckedAt = System.currentTimeMillis(),
                        consecutiveFailedChecks = current.consecutiveFailedChecks + 1,
                    )
                }
            }
            _lastReleases.update { it - app.id }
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
                when (updated.uiState(installedVersions.value, installedVersionCodes.value).status) {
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
                val candidates = apps.value.filter { app ->
                    !app.onDemandOnly && (!install || !app.trackOnly)
                }
                val results = checkInOrder(candidates, ::check)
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
        val queue = results.filter {
            !it.app.trackOnly && it.canInstall(it.app, installedVersions.value, installedVersionCodes.value)
        }
        val batch = InstallBatch(isBatch = true)
        DownloadRuntime.registry.resetBatch()
        var installed = 0
        var handedOff: String? = null
        var cancelled = false
        var cancelSignalled = false
        if (queue.isNotEmpty()) _messages.tryEmit(AppStrings.get(R.string.msg_updating, queue.size))
        for (result in queue) {
            if (DownloadRuntime.registry.isBatchStopped()) {
                cancelled = true
                break
            }
            val app = result.app
            val current = apps.value.find { it.id == app.id } ?: continue
            // Re-check after every system dialog. A version may since have been skipped or installed.
            if (current.trackOnly || !result.canInstall(current, installedVersions.value, installedVersionCodes.value)) continue
            when (val event = coordinator.install(app.id, batch)) {
                is InstallEvent.Success -> installed++
                is InstallEvent.HandedOff -> {
                    // The chooser now covers Obtain-Next; starting another background activity would
                    // be blocked on modern Android, so stop the batch until the user returns.
                    handedOff = app.name
                    break
                }
                is InstallEvent.Failed -> failures += "${app.name}: ${event.message}"
                is InstallEvent.Cancelled -> {
                    // Cancelling one queued/active app skips only that app; only "cancel all"
                    // (which sets the batch stop flag) abandons the rest of the update batch.
                    if (DownloadRuntime.registry.isBatchStopped()) {
                        cancelled = true
                        cancelSignalled = true
                        break
                    }
                }
            }
        }
        if (failures.isNotEmpty()) _report.value = UpdateReport(installed, failures)
        val handed = handedOff
        when {
            handed != null -> _messages.tryEmit(AppStrings.get(R.string.msg_batch_handed_off, handed))
            cancelled -> if (!cancelSignalled) _messages.tryEmit(AppStrings.get(R.string.msg_download_cancelled))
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
        onAddedId: ((String) -> Unit)? = null,
        trackOnly: Boolean = false,
        onDemandOnly: Boolean = false,
        apkFilterInvert: Boolean = false,
        fallbackToOlderReleases: Boolean = true,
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
                    trackOnly = trackOnly,
                    onDemandOnly = onDemandOnly,
                    apkFilterInvert = apkFilterInvert,
                    fallbackToOlderReleases = fallbackToOlderReleases,
                )
                val rel = fetch(seed)
                val app = seed.withRelease(rel, settings.value.minUpdateAgeDays).copy(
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
                onAddedId?.invoke(app.id)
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
        trackOnly: Boolean = false,
        onDemandOnly: Boolean = false,
        apkFilterInvert: Boolean = false,
        fallbackToOlderReleases: Boolean = true,
        versionSource: String? = null,
        installedVersionMatch: String? = null,
        minUpdateAgeDays: Int? = null,
    ) {
        store.update(id) {
            it.copy(
                name = name.trim().ifBlank { it.name },
                versionRegex = versionRegex.trim().takeIf { v -> v.isNotEmpty() },
                apkFilterRegex = apkFilterRegex.trim().takeIf { v -> v.isNotEmpty() },
                includePrereleases = includePrereleases,
                trackOnly = trackOnly,
                onDemandOnly = onDemandOnly,
                apkFilterInvert = apkFilterInvert,
                fallbackToOlderReleases = fallbackToOlderReleases,
                versionSource = versionSource,
                installedVersionMatch = installedVersionMatch,
                minUpdateAgeDays = minUpdateAgeDays,
            )
        }
        _messages.tryEmit(AppStrings.get(R.string.msg_options_saved))
        refreshApp(id, silent = true)
    }

    fun setTrackOnly(id: String, value: Boolean) {
        store.update(id) { it.copy(trackOnly = value) }
        refreshInstalledVersions()
    }

    fun setOnDemandOnly(id: String, value: Boolean) {
        store.update(id) { it.copy(onDemandOnly = value) }
    }

    fun setApkFilterInvert(id: String, value: Boolean) {
        store.update(id) { it.copy(apkFilterInvert = value) }
        refreshApp(id, silent = true)
    }

    fun setFallbackToOlderReleases(id: String, value: Boolean) {
        store.update(id) { it.copy(fallbackToOlderReleases = value) }
        refreshApp(id, silent = true)
    }

    fun setVersionSource(id: String, value: String?) {
        store.update(id) { it.copy(versionSource = value) }
        refreshApp(id, silent = true)
    }

    fun setInstalledVersionMatch(id: String, value: String?) {
        store.update(id) { it.copy(installedVersionMatch = value) }
        refreshApp(id, silent = true)
    }

    fun setMinUpdateAgeDays(id: String, days: Int?) {
        store.update(id) { it.copy(minUpdateAgeDays = days?.coerceAtLeast(0)) }
        refreshApp(id, silent = true)
    }

    fun setAllowedSigningCertHashes(id: String, hashes: String?) {
        store.update(id) { it.copy(allowedSigningCertHashes = cleanTextOrNull(hashes)) }
    }

    fun dismissHealth(id: String) {
        val app = apps.value.find { it.id == id } ?: return
        val version = app.latestVersion ?: return
        store.update(id) { it.copy(updateHealthDismissedVersion = version) }
        _messages.tryEmit(AppStrings.get(R.string.health_msg_dismissed, version))
    }

    fun undismissHealth(id: String) {
        store.update(id) { it.copy(updateHealthDismissedVersion = null) }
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
        val key = iconKey(app)
        if (store.apps.value.none { iconKey(it) == key }) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    customIconStore.resetCustomIcon(key)
                    deleteMirroredIcon(key)
                }
            }
        }
        _events.trySend(UiEvent.Removed(app))
    }

    fun undoDelete(app: TrackedApp) {
        if (store.appendUnique(listOf(app)) == 0) {
            _messages.tryEmit(AppStrings.get(R.string.restore_conflict))
        } else refreshInstalledVersions()
    }

    fun downloadAndInstall(appId: String) {
        val target = apps.value.find { it.id == appId } ?: return
        if (target.trackOnly) {
            _messages.tryEmit(AppStrings.get(R.string.track_msg_install_blocked))
            return
        }
        // Re-evaluate the installed state with both live maps before downloading. This keeps the
        // individual install path consistent with the list: versionCode matching uses the real
        // installed code, and "off" or an already current installation offers nothing to install.
        val state = target.uiState(installedVersions.value, installedVersionCodes.value)
        if (state.status == UpdateStatus.UP_TO_DATE) {
            _messages.tryEmit(AppStrings.get(R.string.msg_app_up_to_date, target.name))
            return
        }
        viewModelScope.launch { coordinator.install(appId) }
    }

    /** Cancels the active download or queued update for [appId]; also reached via the notification. */
    fun cancelDownload(appId: String) {
        DownloadRuntime.registry.cancel(appId)
    }

    /** Cancels the running batch update and removes every queued download item. */
    fun cancelAllDownloads() {
        DownloadRuntime.registry.cancelAll()
    }

    // ------------------------------------------------------------ bulk add

    /** Queries installed apps on IO; callers filter system components with [filterInstalledCandidates]. */
    suspend fun loadInstalledCandidates(): List<InstalledCandidate> = withContext(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        pm.getInstalledApplications(0).mapNotNull { info ->
            val pkg = info.packageName ?: return@mapNotNull null
            if (pkg == ctx.packageName) return@mapNotNull null
            InstalledCandidate(
                packageName = pkg,
                label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg).ifBlank { pkg },
                sourceDir = info.sourceDir,
                flags = info.flags,
            )
        }.sortedBy { it.label.lowercase() }
    }

    /** Resolves and adds each new source sequentially, reporting added count and failed lines. */
    fun bulkAddSources(raw: String, onResult: (Int, List<String>) -> Unit) {
        val candidates = uniqueBulkUrls(parseBulkUrls(raw), apps.value.map { it.url })
        if (candidates.isEmpty()) {
            onResult(0, emptyList())
            return
        }
        viewModelScope.launch {
            var added = 0
            val failures = mutableListOf<String>()
            for (url in candidates) {
                try {
                    val type = SourceResolver.detectSource(url)
                    val seed = TrackedApp(
                        id = AppStore.newId(),
                        url = url,
                        sourceType = type,
                        name = "",
                    )
                    val rel = fetch(seed)
                    val app = seed.withRelease(rel, settings.value.minUpdateAgeDays).copy(
                        name = rel.name.ifBlank { url },
                        author = rel.author,
                        addedAt = System.currentTimeMillis(),
                    )
                    if (store.appendUnique(listOf(app)) > 0) added++ else failures += url
                } catch (_: Exception) {
                    failures += url
                }
            }
            refreshInstalledVersions()
            onResult(added, failures)
        }
    }

    fun bulkAddPackages(packages: List<String>, onResult: (Int, List<String>) -> Unit) {
        val sources = bulkSourcesFromPackages(packages, apps.value.map { it.url })
        if (sources.isEmpty()) {
            onResult(0, emptyList())
            return
        }
        bulkAddSources(sources.joinToString("\n"), onResult)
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

    // -------------------------------------------------------------- custom icons

    private fun iconKey(app: TrackedApp): String = CustomIconStore.keyFor(app.packageName, app.url, app.id)

    fun hasCustomIcon(app: TrackedApp): Boolean = customIconStore.hasCustomIcon(iconKey(app))

    /** Saves a user-picked image (PNG/JPEG/WebP...) as the app's custom icon. */
    fun setCustomIcon(app: TrackedApp, bytes: ByteArray, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val key = iconKey(app)
            val ok = withContext(Dispatchers.IO) {
                val saved = customIconStore.setCustomIcon(key, bytes)
                if (saved) mirrorIcon(key)
                saved
            }
            showMessage(AppStrings.get(if (ok) R.string.msg_icon_updated else R.string.msg_icon_invalid_image))
            onResult(ok)
        }
    }

    /** Reads an image chosen from the system picker (bounded) and saves it as a custom icon. */
    fun setCustomIconFromUri(app: TrackedApp, uri: Uri) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        CustomIconStore.readBoundedBytes(input, CustomIconStore.MAX_INPUT_BYTES)
                    }
                }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                showMessage(AppStrings.get(R.string.msg_icon_invalid_image))
                return@launch
            }
            val key = iconKey(app)
            val ok = withContext(Dispatchers.IO) {
                val saved = customIconStore.setCustomIcon(key, bytes)
                if (saved) mirrorIcon(key)
                saved
            }
            showMessage(AppStrings.get(if (ok) R.string.msg_icon_updated else R.string.msg_icon_invalid_image))
        }
    }

    /** Removes the custom icon so the app falls back to installed / remote icons. */
    fun resetCustomIcon(app: TrackedApp) {
        viewModelScope.launch {
            val key = iconKey(app)
            withContext(Dispatchers.IO) {
                customIconStore.resetCustomIcon(key)
                deleteMirroredIcon(key)
            }
            showMessage(AppStrings.get(R.string.msg_icon_reset_done))
        }
    }

    // ---- optional SAF folder mirroring (same <key>.user.png naming as ObtainX)

    private fun mirrorTree(): Uri? = customIconStore.mirrorTreeUri?.let { runCatching { Uri.parse(it) }.getOrNull() }

    private fun childrenUri(tree: Uri): Uri =
        DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private fun treeDocumentUri(tree: Uri): Uri =
        DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private fun findMirrorChild(tree: Uri, displayName: String): Uri? {
        val resolver = getApplication<Application>().contentResolver
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        resolver.query(childrenUri(tree), projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                if (name == displayName) {
                    val docId = cursor.getString(0) ?: continue
                    return DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                }
            }
        }
        return null
    }

    private fun mirrorIcon(key: String) {
        val tree = mirrorTree() ?: return
        runCatching {
            val file = customIconStore.iconFile(key) ?: return
            if (!file.isFile || file.length() <= 0L || file.length() > CustomIconStore.MAX_ICON_ENTRY_BYTES.toLong()) return
            val bytes = file.readBytes()
            if (!CustomIconStore.isPngBytes(bytes)) return
            val resolver = getApplication<Application>().contentResolver
            val name = "$key${CustomIconStore.ICON_SUFFIX}"
            findMirrorChild(tree, name)?.let { existing -> runCatching { DocumentsContract.deleteDocument(resolver, existing) } }
            val doc = DocumentsContract.createDocument(resolver, treeDocumentUri(tree), "image/png", name) ?: return
            resolver.openOutputStream(doc)?.use { it.write(bytes) }
        }
    }

    private fun deleteMirroredIcon(key: String) {
        val tree = mirrorTree() ?: return
        runCatching {
            val name = "$key${CustomIconStore.ICON_SUFFIX}"
            val existing = findMirrorChild(tree, name) ?: return
            DocumentsContract.deleteDocument(getApplication<Application>().contentResolver, existing)
        }
    }

    /**
     * Writes icons carried by a backup for keys that belong to a currently tracked app. Must be
     * called on Dispatchers.IO.
     */
    private suspend fun restoreIcons(icons: Map<String, ByteArray>) {
        if (icons.isEmpty()) return
        val allowed = store.apps.value.mapTo(HashSet()) { iconKey(it) }
        for ((key, bytes) in icons) {
            if (key !in allowed) continue
            if (customIconStore.setCustomIconPngVerified(key, bytes)) mirrorIcon(key)
        }
    }

    /** Mirrors every stored custom icon to the chosen SAF folder (skips unchanged files). */
    fun exportIconsToTree(uri: Uri, onResult: (Int) -> Unit = {}) {
        viewModelScope.launch {
            try {
                val written = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    runCatching {
                        resolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    }
                    customIconStore.mirrorTreeUri = uri.toString()
                    var count = 0
                    for ((key, file) in customIconStore.listCustomIcons()) {
                        val bytes = runCatching {
                            if (file.length() in 1..CustomIconStore.MAX_ICON_ENTRY_BYTES.toLong()) file.readBytes() else null
                        }.getOrNull() ?: continue
                        if (!CustomIconStore.isPngBytes(bytes)) continue
                        val name = "$key${CustomIconStore.ICON_SUFFIX}"
                        val existing = findMirrorChild(uri, name)
                        if (existing != null) {
                            val same = runCatching {
                                resolver.openInputStream(existing)?.use {
                                    CustomIconStore.readBoundedBytes(it, bytes.size)?.contentEquals(bytes) == true
                                } ?: false
                            }.getOrDefault(false)
                            if (same) continue
                            runCatching { DocumentsContract.deleteDocument(resolver, existing) }
                        }
                        val doc = DocumentsContract.createDocument(resolver, treeDocumentUri(uri), "image/png", name) ?: continue
                        resolver.openOutputStream(doc)?.use { it.write(bytes) }
                        count++
                    }
                    count
                }
                showMessage(AppStrings.get(R.string.msg_icons_mirrored, written))
                onResult(written)
            } catch (e: Exception) {
                showMessage(
                    AppStrings.get(R.string.msg_export_failed, e.message ?: AppStrings.get(R.string.msg_unknown_error)),
                )
                onResult(0)
            }
        }
    }

    /**
     * Imports `<key>.user.png` files from a SAF folder for currently tracked apps (same naming as
     * ObtainX's iconsDir). Unknown keys, non-PNG files and byte-identical icons are skipped.
     */
    fun importIconsFromTree(uri: Uri, onResult: (Int) -> Unit = {}) {
        viewModelScope.launch {
            try {
                val restored = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    // Import is read-only; only an explicit export may configure mirroring.
                    val tracked = store.apps.value.mapTo(HashSet()) { iconKey(it) }
                    var count = 0
                    val projection = arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    )
                    resolver.query(childrenUri(uri), projection, null, null, null)?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val name = cursor.getString(1) ?: continue
                            if (!name.endsWith(CustomIconStore.ICON_SUFFIX)) continue
                            val key = name.removeSuffix(CustomIconStore.ICON_SUFFIX)
                            if (!CustomIconStore.isValidKey(key) || key !in tracked) continue
                            val docId = cursor.getString(0) ?: continue
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, docId)
                            val bytes = runCatching {
                                resolver.openInputStream(docUri)?.use { input ->
                                    CustomIconStore.readBoundedBytes(input, CustomIconStore.MAX_ICON_ENTRY_BYTES)
                                }
                            }.getOrNull() ?: continue
                            if (!CustomIconStore.isPngBytes(bytes)) continue
                            val existing = customIconStore.readCustomIconPng(key)
                            if (existing != null && existing.contentEquals(bytes)) continue
                            if (customIconStore.setCustomIconPngVerified(key, bytes)) {
                                count++
                            }
                        }
                    }
                    count
                }
                showMessage(AppStrings.get(R.string.msg_icons_restored, restored))
                onResult(restored)
            } catch (e: Exception) {
                showMessage(
                    AppStrings.get(R.string.msg_import_failed, e.message ?: AppStrings.get(R.string.msg_invalid_backup_file)),
                )
                onResult(0)
            }
        }
    }

    // -------------------------------------------------------------- backup

    private fun applyImportedSettings(parsed: Settings) {
        updateSettings { current ->
            parsed.copy(
                rootInstall = current.rootInstall,
                installMethod = current.installMethod,
                thirdPartyInstallerPackage = current.thirdPartyInstallerPackage,
                backgroundChecks = current.backgroundChecks,
            )
        }
    }

    /** Decode a backup for checkbox selection without modifying the store. */
    fun showMessage(text: String) {
        _messages.tryEmit(text)
    }

    suspend fun inspectBackup(text: String): BackupPreview = inspectBackup(BackupInput.JsonText(text))

    /** Decodes a backup for checkbox selection without modifying the store. */
    suspend fun inspectBackup(input: BackupInput): BackupPreview = withContext(Dispatchers.Default) {
        val parsed: Pair<String, Map<String, ByteArray>> = when (input) {
            is BackupInput.JsonText -> input.text to emptyMap()
            is BackupInput.FileBytes -> if (IconBackupZip.isZipBytes(input.bytes)) {
                val zip = IconBackupZip.decodeZip(input.bytes)
                zip.json to zip.icons
            } else {
                String(input.bytes, Charsets.UTF_8) to emptyMap()
            }
        }
        val decoded = BackupCodec.decode(parsed.first, apps.value)
        val existing = apps.value.mapTo(HashSet()) { normalizeBulkSource(it.url) }
        BackupPreview(
            apps = decoded.apps,
            settings = decoded.settings,
            duplicates = decoded.apps.map { normalizeBulkSource(it.url) }
                .filter { it.isNotEmpty() && it in existing }.toSet(),
            customIcons = parsed.second,
        )
    }

    fun importSelectedBackup(selected: List<TrackedApp>, settings: Settings?, onResult: (Int) -> Unit) {
        importSelectedBackup(selected, settings, emptyMap(), onResult)
    }

    /** Merge-imports [selected]; icons from the backup are written for tracked apps (nothing is deleted). */
    fun importSelectedBackup(
        selected: List<TrackedApp>,
        settings: Settings?,
        customIcons: Map<String, ByteArray>,
        onResult: (Int) -> Unit,
    ) {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                val appended = store.appendUnique(selected)
                if (customIcons.isNotEmpty()) {
                    val keys = selected.mapTo(HashSet(), ::iconKey)
                    restoreIcons(customIcons.filterKeys { it in keys })
                }
                appended
            }
            if (settings != null) applyImportedSettings(settings)
            refreshInstalledVersions()
            onResult(count)
        }
    }

    /** Restore semantics: clear current apps first, then import the decoded backup. */
    fun restoreBackup(text: String, onResult: (Int, String?) -> Unit) {
        restoreBackup(BackupInput.JsonText(text), onResult)
    }

    /**
     * Restore semantics: everything is parsed before the store is touched. A ZIP backup replaces
     * the custom icon set (for apps present after the restore); a JSON backup leaves icons alone.
     */
    fun restoreBackup(input: BackupInput, onResult: (Int, String?) -> Unit) {
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.Default) {
                    when (input) {
                        is BackupInput.JsonText -> ParsedRestore(
                            BackupCodec.decode(input.text, emptyList()),
                            emptyMap(),
                            replaceIcons = false,
                        )
                        is BackupInput.FileBytes -> if (IconBackupZip.isZipBytes(input.bytes)) {
                            val zip = IconBackupZip.decodeZip(input.bytes)
                            ParsedRestore(BackupCodec.decode(zip.json, emptyList()), zip.icons, replaceIcons = true)
                        } else {
                            ParsedRestore(
                                BackupCodec.decode(String(input.bytes, Charsets.UTF_8), emptyList()),
                                emptyMap(),
                                replaceIcons = false,
                            )
                        }
                    }
                }
                withContext(Dispatchers.IO) {
                    store.apps.value.forEach { store.remove(it.id) }
                    store.appendUnique(parsed.decoded.apps)
                    if (parsed.replaceIcons) {
                        customIconStore.clearAll()
                        restoreIcons(parsed.icons)
                    }
                }
                parsed.decoded.settings?.let(::applyImportedSettings)
                _lastReleases.value = emptyMap()
                refreshInstalledVersions()
                onResult(parsed.decoded.apps.size, null)
            } catch (e: Exception) {
                onResult(0, e.message ?: AppStrings.get(R.string.msg_invalid_backup_file))
            }
        }
    }

    private suspend fun importBackup(input: BackupInput): Int {
        val parsed: Pair<BackupCodec.Decoded, Map<String, ByteArray>> = withContext(Dispatchers.Default) {
            when (input) {
                is BackupInput.JsonText -> BackupCodec.decode(input.text, apps.value) to emptyMap()
                is BackupInput.FileBytes -> if (IconBackupZip.isZipBytes(input.bytes)) {
                    val zip = IconBackupZip.decodeZip(input.bytes)
                    BackupCodec.decode(zip.json, apps.value) to zip.icons
                } else {
                    BackupCodec.decode(String(input.bytes, Charsets.UTF_8), apps.value) to emptyMap()
                }
            }
        }
        val count = withContext(Dispatchers.IO) {
            val appended = store.appendUnique(parsed.first.apps)
            if (parsed.second.isNotEmpty()) restoreIcons(parsed.second)
            appended
        }
        parsed.first.settings?.let(::applyImportedSettings)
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

    /** Exports a self-contained ZIP backup: backup.json + icons/<key>.user.png. */
    fun exportBackupZip(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val json = BackupCodec.encode(apps.value, settings.value)
                    val icons = HashMap<String, ByteArray>()
                    for ((key, file) in customIconStore.listCustomIcons()) {
                        val bytes = runCatching {
                            if (file.length() in 1..CustomIconStore.MAX_ICON_ENTRY_BYTES.toLong()) file.readBytes() else null
                        }.getOrNull() ?: continue
                        if (CustomIconStore.isPngBytes(bytes)) icons[key] = bytes
                    }
                    val archive = IconBackupZip.encodeZip(json, icons)
                    val out = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException(AppStrings.get(R.string.msg_cannot_open_file))
                    out.use { it.write(archive) }
                }
                _messages.tryEmit(AppStrings.get(R.string.msg_backup_exported, store.apps.value.size))
            } catch (e: Exception) {
                _messages.tryEmit(
                    AppStrings.get(R.string.msg_export_failed, e.message ?: AppStrings.get(R.string.msg_unknown_error)),
                )
            }
        }
    }

    /** Imports a `.json` or `.zip` backup file chosen from the system file picker. */
    fun importBackupFrom(uri: Uri) {
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    val input = getApplication<Application>().contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException(AppStrings.get(R.string.msg_cannot_open_file))
                    input.use { CustomIconStore.readBoundedBytes(it, MAX_BACKUP_INPUT_BYTES) }
                        ?: throw IllegalStateException(AppStrings.get(R.string.msg_invalid_backup_file))
                }
                val count = importBackup(BackupInput.FileBytes(bytes))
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
