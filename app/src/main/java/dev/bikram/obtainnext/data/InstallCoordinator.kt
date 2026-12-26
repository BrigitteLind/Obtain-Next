package dev.bikram.obtainnext.data

import android.content.Context
import androidx.annotation.StringRes
import dev.bikram.obtainnext.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Single entry point for both individual and batch installs in the ViewModel. */
class InstallCoordinator(
    private val context: Context,
    private val store: AppStore,
    private val installer: Installer,
    private val rootInstaller: RootInstaller,
    private val shizukuInstaller: ShizukuInstaller,
    private val thirdPartyInstaller: ThirdPartyInstaller,
    private val rootAvailable: MutableStateFlow<Boolean?>,
    busyInstalling: MutableStateFlow<Set<String>>,
    private val onEvent: (InstallEvent) -> Unit,
    private val onMessage: (String) -> Unit,
    private val requestPermission: (String) -> Unit,
    private val registry: DownloadRegistry = DownloadRuntime.registry,
) {
    private val queue = InstallQueue(busyInstalling)
    private val permission = InstallPermission()

    fun isPermissionPending(requestId: String): Boolean = permission.isPending(requestId)

    fun onPermissionResult(requestId: String) = permission.returned(requestId)

    suspend fun install(appId: String, batch: InstallBatch = InstallBatch()): InstallEvent {
        val target = find(appId)
        val denialsAtEnqueue = permission.denials
        // Each request gets its own child job. Cancelling a queued item (or the active item of a
        // batch) must not cancel the caller's batch loop or unrelated installs.
        var token: DownloadToken? = null
        val result: InstallEvent? = try {
            coroutineScope {
                val current = registry.register(appId, currentCoroutineContext().job)
                token = current
                try {
                    queue.run(appId) {
                        // Double check after acquiring the install mutex: a queued item may have
                        // been cancelled while it was waiting, and must not start a download.
                        if (current.cancelled || (batch.isBatch && registry.isBatchStopped())) {
                            return@run InstallEvent.Cancelled(appId)
                        }
                        // A denial also covers individual requests already queued behind that dialog.
                        val mayPrompt = !batch.permissionDeclined && denialsAtEnqueue == permission.denials
                        if (!mayPrompt) batch.permissionDeclined = true
                        try {
                            when {
                                target == null || !target.matches(find(appId)) -> stale(appId)
                                target.latestApkUrl.isNullOrBlank() -> failed(appId, R.string.msg_no_apk_link)
                                !mayPrompt && installMethod() == InstallMethod.SYSTEM && !installer.canInstall() ->
                                    failed(appId, R.string.install_permission_denied)
                                else -> downloadAndInstall(target, batch, current)
                            }
                        } catch (e: CancellationException) {
                            if (e is DownloadCancelledException || current.cancelled) {
                                InstallEvent.Cancelled(appId)
                            } else {
                                throw e
                            }
                        } catch (e: Exception) {
                            if (current.cancelled) {
                                InstallEvent.Cancelled(appId)
                            } else {
                                InstallEvent.Failed(appId, e.message ?: AppStrings.get(R.string.msg_unknown_error))
                            }
                        }
                    }
                } finally {
                    // Only removes this token; a quick retry that already registered a new token survives.
                    registry.finish(appId, current)
                }
            }
        } catch (e: CancellationException) {
            // Cancelling this request's child scope must not escape into the caller's batch loop.
            if (token?.cancelled == true) InstallEvent.Cancelled(appId) else throw e
        }
        val event = result ?: failed(appId, R.string.install_already_queued)
        onEvent(event)
        return event
    }

    private suspend fun downloadAndInstall(
        app: TrackedApp,
        batch: InstallBatch,
        token: DownloadToken,
    ): InstallEvent {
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
                verifySignature(app, file, archive.packageName)?.let { return@withDownload it }
                val version = cleanTextOrNull(archive.versionName) ?: cleanTextOrNull(app.latestVersion).orEmpty()
                // Download is complete: from here on the APK is being installed and must not be
                // interpreted as a cancelled download, even if the cancel action arrives late.
                token.throwIfCancelled()
                if (!registry.finishDownload(app.id, token)) throw DownloadCancelledException()
                val event = installDownloaded(app, version, file, batch)
                if (event is InstallEvent.Success || event is InstallEvent.HandedOff) {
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

    /**
     * Pre-install certificate verification. Runs before every install path (system, root,
     * Shizuku and third-party handoff). Unreadable signatures fail open; a learned signature
     * is persisted on [TrackedApp.allowedSigningCertHashes], which [TrackedApp.matches] ignores.
     */
    private suspend fun verifySignature(app: TrackedApp, file: File, packageName: String?): InstallEvent? {
        val apkHashes = withContext(Dispatchers.IO) { SigningVerifier.apkCertificateHashes(context, file) }
        val installedHashes = packageName?.let { pkg ->
            withContext(Dispatchers.IO) { SigningVerifier.installedCertificateHashes(context, pkg) }
        }
        val decision = SigningVerifier.evaluate(app.allowedSigningCertHashes, installedHashes, apkHashes)
        return when (decision.outcome) {
            SignatureOutcome.SKIP, SignatureOutcome.TRUSTED -> null
            SignatureOutcome.LEARNED -> {
                store.update(app.id) { it.copy(allowedSigningCertHashes = decision.learnedHashes) }
                onMessage(AppStrings.get(R.string.signature_msg_learned, app.name.ifBlank { app.id }))
                null
            }
            else -> app.signatureFailure(decision)
        }
    }

    private suspend fun installDownloaded(app: TrackedApp, version: String, file: File, batch: InstallBatch): InstallEvent {
        if (!app.matches(find(app.id))) return stale(app.id)
        when (installMethod()) {
            InstallMethod.SHIZUKU -> {
                if (!app.matches(find(app.id))) return stale(app.id)
                return when (val result = shizukuInstaller.install(file)) {
                    RootResult.Success -> InstallEvent.Success(app.id, version, viaShizuku = true)
                    RootResult.Unavailable -> failed(app.id, R.string.install_shizuku_unavailable)
                    is RootResult.Failed -> InstallEvent.Failed(
                        app.id, AppStrings.get(R.string.install_shizuku_failed, result.message),
                    )
                }
            }
            InstallMethod.THIRD_PARTY -> return handOffToThirdParty(app, version, file)
            InstallMethod.ROOT -> {
                if (rootAvailable.value == null) rootAvailable.value = rootInstaller.isAvailable()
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
            }
            InstallMethod.SYSTEM -> Unit
        }
        // System installer path: also the existing root fallback when `su` is unavailable.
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

    private suspend fun handOffToThirdParty(app: TrackedApp, version: String, file: File): InstallEvent {
        val directory = File(context.filesDir, ThirdPartyInstall.DIR_NAME)
        val retained = try {
            retainApkForThirdParty(file, directory)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return InstallEvent.Failed(
                app.id, AppStrings.get(R.string.install_handoff_failed, e.message.orEmpty()),
            )
        }
        val launched = thirdPartyInstaller.launch(retained, store.settings.value.thirdPartyInstallerPackage)
        return if (launched) {
            InstallEvent.HandedOff(app.id, version)
        } else {
            deleteRetainedApk(retained)
            failed(app.id, R.string.install_no_third_party_app)
        }
    }

    private fun installMethod() = InstallMethod.fromId(store.settings.value.installMethod)
    private fun canTryRoot() = installMethod() == InstallMethod.ROOT && rootAvailable.value != false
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

/** Blocks an install when the APK signature is not trusted, with a localized reason. */
internal fun TrackedApp.signatureFailure(decision: SignatureDecision): InstallEvent? = when (decision.outcome) {
    SignatureOutcome.MISMATCH -> InstallEvent.Failed(
        id, AppStrings.get(R.string.signature_err_mismatch, name.ifBlank { id }),
    )
    SignatureOutcome.CONFLICT -> InstallEvent.Failed(id, AppStrings.get(R.string.signature_err_conflict))
    else -> null
}
