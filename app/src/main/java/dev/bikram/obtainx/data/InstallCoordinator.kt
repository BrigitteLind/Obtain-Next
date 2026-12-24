package dev.bikram.obtainx.data

import android.content.Context
import androidx.annotation.StringRes
import dev.bikram.obtainx.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Single entry point for both individual and batch installs in the ViewModel. */
class InstallCoordinator(
    private val context: Context,
    private val store: AppStore,
    private val installer: Installer,
    private val rootInstaller: RootInstaller,
    private val rootAvailable: MutableStateFlow<Boolean?>,
    busyInstalling: MutableStateFlow<Set<String>>,
    private val onEvent: (InstallEvent) -> Unit,
    private val onMessage: (String) -> Unit,
    private val requestPermission: (String) -> Unit,
) {
    private val queue = InstallQueue(busyInstalling)
    private val permission = InstallPermission()

    fun isPermissionPending(requestId: String): Boolean = permission.isPending(requestId)

    fun onPermissionResult(requestId: String) = permission.returned(requestId)

    suspend fun install(appId: String, batch: InstallBatch = InstallBatch()): InstallEvent {
        val target = find(appId)
        val denialsAtEnqueue = permission.denials
        return queue.run(appId) {
            // A denial also covers individual requests already queued behind that dialog.
            val mayPrompt = !batch.permissionDeclined && denialsAtEnqueue == permission.denials
            if (!mayPrompt) batch.permissionDeclined = true
            val result = try {
                when {
                    target == null || !target.matches(find(appId)) -> stale(appId)
                    target.latestApkUrl.isNullOrBlank() -> failed(appId, R.string.msg_no_apk_link)
                    !mayPrompt && !installer.canInstall() && !canTryRoot() -> failed(appId, R.string.install_permission_denied)
                    else -> downloadAndInstall(target, batch)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                InstallEvent.Failed(appId, e.message ?: AppStrings.get(R.string.msg_unknown_error))
            }
            onEvent(result)
            result
        } ?: failed(appId, R.string.install_already_queued).also(onEvent)
    }

    private suspend fun downloadAndInstall(app: TrackedApp, batch: InstallBatch): InstallEvent {
        var downloaded = false
        return try {
            installer.withDownload(app) { file ->
                downloaded = true
                val archive = withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
                } ?: return@withDownload failed(app.id, R.string.err_not_valid_apk)
                if (!app.packageName.isNullOrBlank() && app.packageName != archive.packageName) {
                    return@withDownload failed(app.id, R.string.install_package_mismatch)
                }
                val version = archive.versionName?.takeIf { it.isNotBlank() } ?: app.latestVersion.orEmpty()
                val event = installDownloaded(app, version, file, batch)
                if (event is InstallEvent.Success) {
                    store.update(app.id) { it.copy(packageName = archive.packageName) }
                }
                event
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (downloaded) throw e
            val message = when (e) {
                is SourceException -> e.message
                is IOException -> AppStrings.get(R.string.install_download_io, e.message.orEmpty())
                else -> e.message
            } ?: AppStrings.get(R.string.msg_unknown_error)
            InstallEvent.Failed(app.id, AppStrings.get(R.string.msg_download_failed, message))
        }
    }

    private suspend fun installDownloaded(app: TrackedApp, version: String, file: File, batch: InstallBatch): InstallEvent {
        if (!app.matches(find(app.id))) return stale(app.id)
        if (canTryRoot() && rootAvailable.value == null) rootAvailable.value = rootInstaller.isAvailable()
        if (canTryRoot()) {
            if (!app.matches(find(app.id))) return stale(app.id)
            when (val result = rootInstaller.install(file)) {
                RootResult.Success -> return InstallEvent.Success(app.id, version, viaRoot = true)
                RootResult.Unavailable -> {
                    rootAvailable.value = false
                    onMessage(AppStrings.get(R.string.msg_root_unavailable_fallback))
                }
                is RootResult.Failed -> return InstallEvent.Failed(
                    app.id, AppStrings.get(R.string.msg_root_install_failed, result.message),
                )
            }
        }
        if (!installer.canInstall()) {
            if (batch.permissionDeclined) return failed(app.id, R.string.install_permission_denied)
            when (permission.request(batch, requestPermission, installer::canInstall)) {
                null -> return failed(app.id, R.string.install_permission_timeout)
                false -> return failed(app.id, R.string.install_permission_denied)
                true -> Unit
            }
        }
        if (!app.matches(find(app.id))) return stale(app.id)
        return installer.installApk(app.id, version, file)
    }

    private fun canTryRoot() = store.settings.value.rootInstall && rootAvailable.value != false
    private fun find(id: String) = store.apps.value.firstOrNull { it.id == id }
    private fun failed(id: String, @StringRes reason: Int) = InstallEvent.Failed(id, AppStrings.get(reason))
    private fun stale(id: String) = failed(id, R.string.install_target_changed)
}

/** Cosmetic edits, a check timestamp, and a refreshed icon do not invalidate a pending APK. */
internal fun TrackedApp.matches(current: TrackedApp?): Boolean = current != null &&
    id == current.id && url == current.url && sourceType == current.sourceType && packageName == current.packageName &&
    latestApkUrl == current.latestApkUrl && latestVersion == current.latestVersion && latestVersionCode == current.latestVersionCode &&
    includePrereleases == current.includePrereleases && versionRegex == current.versionRegex &&
    apkFilterRegex == current.apkFilterRegex && skipVersion == current.skipVersion
