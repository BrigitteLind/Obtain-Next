package dev.bikram.obtainnext.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.SystemClock
import dev.bikram.obtainnext.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

const val ACTION_INSTALL_STATUS = "dev.bikram.obtainnext.action.INSTALL_STATUS"
const val EXTRA_APP_ID = "dev.bikram.obtainnext.extra.APP_ID"
const val EXTRA_VERSION = "dev.bikram.obtainnext.extra.VERSION"
private const val EXTRA_SESSION = "dev.bikram.obtainnext.extra.SESSION"

sealed interface InstallEvent {
    data class Success(
        val appId: String,
        val version: String,
        val viaRoot: Boolean = false,
        val viaShizuku: Boolean = false,
    ) : InstallEvent

    /**
     * The APK was handed to a third-party installer app. Third-party installers are asynchronous
     * and do not report into [InstallResultReceiver], so this is not proof of installation; the
     * installed version is re-checked when the app returns to the foreground.
     */
    data class HandedOff(val appId: String, val version: String) : InstallEvent

    data class Failed(val appId: String, val message: String) : InstallEvent

    /** The user cancelled the download or removed the item from the update queue. */
    data class Cancelled(val appId: String) : InstallEvent
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val sessionId = intent.getIntExtra(EXTRA_SESSION, -1)
        if (!InstallBus.active(sessionId)) return
        val appId = intent.getStringExtra(EXTRA_APP_ID) ?: return
        val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                val launched = confirm != null && runCatching {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess
                if (!launched) {
                    InstallBus.complete(sessionId, InstallEvent.Failed(appId, AppStrings.get(R.string.install_no_confirmation)))
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                InstallBus.complete(sessionId, InstallEvent.Success(appId, version))
            }

            else -> {
                val raw = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                InstallBus.complete(sessionId, InstallEvent.Failed(appId, friendlyInstallError(status, raw)))
            }
        }
    }

    private fun friendlyInstallError(status: Int, raw: String?): String = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> AppStrings.get(R.string.install_aborted)
        PackageInstaller.STATUS_FAILURE_BLOCKED -> AppStrings.get(R.string.install_blocked)
        PackageInstaller.STATUS_FAILURE_CONFLICT -> AppStrings.get(R.string.install_conflict)
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> AppStrings.get(R.string.install_incompatible)
        PackageInstaller.STATUS_FAILURE_INVALID -> AppStrings.get(R.string.install_invalid_apk)
        PackageInstaller.STATUS_FAILURE_STORAGE -> AppStrings.get(R.string.install_no_storage)
        else -> raw?.takeIf { it.isNotBlank() } ?: AppStrings.get(R.string.install_failed_status, status)
    }
}

/** Downloads APKs and hands them to the system PackageInstaller. */
class Installer(
    private val context: Context,
    private val registry: DownloadRegistry = DownloadRegistry(),
) {
    private val notifications by lazy { DownloadNotificationController(context) }

    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress

    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading

    fun canInstall(): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    private val directory get() = File(context.filesDir, "apks")

    suspend fun cleanup() = withContext(Dispatchers.IO) {
        ApkFiles.cleanup(directory)
    }

    internal suspend fun <T> withDownload(app: TrackedApp, use: suspend (File) -> T): T =
        ApkFiles.use(directory) { apk, part ->
            download(app, apk, part)
            use(apk)
        }

    private suspend fun download(app: TrackedApp, outFile: File, tmp: File) = withContext(Dispatchers.IO) {
        val url = app.latestApkUrl ?: throw SourceException(AppStrings.get(R.string.err_no_apk_download_link))
        directory.mkdirs()

        _downloading.update { it + app.id }
        _progress.update { it + (app.id to 0f) }
        var token: DownloadToken? = null
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", HttpClient.USER_AGENT)
                .build()
            val call = HttpClient.client.newCall(req)
            val downloadToken = registry.attachCall(app.id, call)
            token = downloadToken
            // Cancellation may have arrived before the call was attached.
            downloadToken.throwIfCancelled()
            notifications.startOrUpdate(app, 0f, 0L, -1L)
            try {
                // Large APK transfers need a longer budget than source metadata requests.
                call.timeout().timeout(15, TimeUnit.MINUTES)
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw SourceException(AppStrings.get(R.string.err_download_failed, resp.code))
                    val body = resp.body ?: throw SourceException(AppStrings.get(R.string.err_empty_response))
                    val total = body.contentLength().takeIf { it > 0 } ?: app.latestApkSize ?: -1L
                    var done = 0L
                    var lastEmit = 0L
                    var lastEmitTimeMs = 0L
                    body.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                downloadToken.throwIfCancelled()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) {
                                    val p = (done.toFloat() / total).coerceIn(0f, 1f)
                                    val nowMs = SystemClock.elapsedRealtime()
                                    // Time-based throttle: cap emissions (and notification updates) to ~7/s
                                    // so UI progress animations are not restarted every few milliseconds.
                                    if (p >= 1f || nowMs - lastEmitTimeMs >= 150L) {
                                        lastEmit = done
                                        lastEmitTimeMs = nowMs
                                        _progress.update { it + (app.id to p) }
                                        notifications.startOrUpdate(app, p, done, total)
                                    }
                                } else if (done - lastEmit > 128 * 1024) {
                                    lastEmit = done
                                    notifications.startOrUpdate(app, null, done, total)
                                }
                            }
                            out.flush()
                        }
                    }
                    if (total > 0) _progress.update { it + (app.id to 1f) }
                    downloadToken.throwIfCancelled()
                }
            } catch (e: IOException) {
                // OkHttp reports Call.cancel() as a plain IOException; a user cancel is not a failure.
                if (downloadToken.cancelled) throw DownloadCancelledException() else throw e
            }
            // Do not keep a verified-looking partial file when the user cancels at the boundary.
            downloadToken.throwIfCancelled()

            // A real APK is a ZIP archive; reject HTML error pages early.
            val magic = ByteArray(2)
            tmp.inputStream().use { it.read(magic) }
            if (magic[0] != 'P'.code.toByte() || magic[1] != 'K'.code.toByte()) {
                throw SourceException(AppStrings.get(R.string.err_not_valid_apk))
            }
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile)
                tmp.delete()
            }
        } finally {
            // The coordinator still needs the token while checking package and signature.
            token?.call = null
            notifications.finish(app.id)
            _downloading.update { it - app.id }
            _progress.update { it - app.id }
        }
    }

    internal suspend fun installApk(appId: String, version: String, file: File): InstallEvent = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setSize(file.length())
        }
        val sessionId = installer.createSession(params)
        var success = false
        try {
            val intent = Intent(context, InstallResultReceiver::class.java).apply {
                action = ACTION_INSTALL_STATUS
                putExtra(EXTRA_APP_ID, appId)
                putExtra(EXTRA_VERSION, version)
                putExtra(EXTRA_SESSION, sessionId)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val pi = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            val job = currentCoroutineContext()
            val result = InstallBus.awaitResult(sessionId) {
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, file.length()).use { out ->
                        file.inputStream().use { input -> input.copyTo(out, 64 * 1024) }
                        session.fsync(out)
                    }
                    job.ensureActive()
                    session.commit(pi.intentSender)
                }
            }
            success = result is InstallEvent.Success
            result ?: InstallEvent.Failed(appId, AppStrings.get(R.string.install_result_timeout))
        } finally {
            // The OS normally destroys terminal sessions. Also abandon on exceptions or timeout.
            if (!success) runCatching { installer.abandonSession(sessionId) }
        }
    }
}
