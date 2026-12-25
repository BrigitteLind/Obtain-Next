package dev.bikram.obtainnext.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Snapshot of the Shizuku manager and its runtime permission state. */
data class ShizukuStatus(
    val installed: Boolean = false,
    val running: Boolean = false,
    val granted: Boolean = false,
) {
    /** Sui can provide the binder without the Shizuku manager app, so only service + grant matter. */
    val available: Boolean get() = running && granted
}

/** Pure command helpers shared with the root path; unit-testable on the JVM. */
internal object ShizukuShell {
    const val MANAGER_PACKAGE = "moe.shizuku.privileged.api"
    const val DOWNLOAD_PAGE = "https://github.com/RikkaApps/Shizuku/releases/latest"
    const val INSTALL_TIMEOUT_MS = 120_000L
    const val UNINSTALL_TIMEOUT_MS = 60_000L
    const val DEFAULT_TIMEOUT_MS = 60_000L

    fun shellArgs(command: String): Array<String> = arrayOf("sh", "-c", command)

    /**
     * `pm install -S <size>` reads the APK from stdin. The shell user cannot read the app's
     * private files/apks directory, so the APK bytes are streamed over the Shizuku process's
     * stdin instead of passing a path to the shell.
     */
    fun installCommand(size: Long): String = "pm install -S $size -r -d"

    /** Timeout policy for commands executed by [ShizukuInstaller]. */
    fun timeoutFor(command: String): Long = when {
        command.startsWith("pm install") -> INSTALL_TIMEOUT_MS
        command.startsWith("pm uninstall") -> UNINSTALL_TIMEOUT_MS
        else -> DEFAULT_TIMEOUT_MS
    }

    fun timeoutMessage(timeoutMs: Long): String = "Shizuku command timed out after ${timeoutMs / 1000}s"

    fun parseResult(output: String, exitCode: Int): RootResult = RootCommand.parseResult(output, exitCode)
}

/**
 * Installs APKs through a running, authorized Shizuku service. Shizuku runs the command as the
 * shell user, which cannot read the app's private `files/apks` directory. The APK is therefore
 * streamed to `pm install -S <size> -r -d` over the remote process's stdin; no temporary file is
 * created, and the downloaded source APK is deleted by [Installer.withDownload] only after the
 * stream has been consumed and the process has exited.
 *
 * Shizuku 13 removed the public `Shizuku.newProcess` helper, so this class uses the service AIDL
 * `newProcess` method and wraps the result in [ShizukuRemoteProcess] reflectively.
 */
class ShizukuInstaller(private val context: Context) {
    private val _status = MutableStateFlow(ShizukuStatus())
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private var listenersRegistered = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener { refresh() }
    private val binderDeadListener = Shizuku.OnBinderDeadListener { refresh() }
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
        if (requestCode == PERMISSION_REQUEST_CODE) refresh()
    }

    fun start() {
        if (listenersRegistered) {
            refresh()
            return
        }
        runCatching {
            if (!Shizuku.isPreV11()) {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionListener)
                listenersRegistered = true
            }
        }
        refresh()
    }

    fun stop() {
        if (!listenersRegistered) return
        runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
        runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
        listenersRegistered = false
    }

    fun refresh(): ShizukuStatus {
        val status = readStatus()
        _status.value = status
        return status
    }

    private fun readStatus(): ShizukuStatus {
        val installed = isManagerInstalled()
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) return ShizukuStatus(installed = installed, running = false, granted = false)
        val granted = runCatching {
            Shizuku.isPreV11() || Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return ShizukuStatus(installed = installed, running = true, granted = granted)
    }

    private fun isManagerInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo(ShizukuShell.MANAGER_PACKAGE, 0)
        true
    }.getOrDefault(false)

    /**
     * Requests Shizuku runtime permission. When the user previously chose "don't ask again" the
     * request dialog cannot be shown, so open the manager app (or its app details) instead.
     */
    fun requestPermission() {
        val status = refresh()
        if (!status.installed && !status.running) {
            openManager()
            return
        }
        if (!status.running) {
            openManager()
            return
        }
        runCatching {
            if (Shizuku.isPreV11()) return@runCatching
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) return@runCatching
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                openManager()
            } else {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            }
        }
        refresh()
    }

    /** Opens the Shizuku manager app so the user can start the service or grant permission. */
    fun openManager() {
        runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(ShizukuShell.MANAGER_PACKAGE)
            if (launch != null) {
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else if (isManagerInstalled()) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(Uri.fromParts("package", ShizukuShell.MANAGER_PACKAGE, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } else {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setData(Uri.parse(ShizukuShell.DOWNLOAD_PAGE))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    suspend fun install(apk: File): RootResult = withContext(Dispatchers.IO) {
        val current = refresh()
        if (!current.available) return@withContext RootResult.Unavailable
        val size = apk.length()
        if (size <= 0L) return@withContext RootResult.Failed("APK is empty")
        runCommand(ShizukuShell.installCommand(size), stdin = apk)
    }

    private suspend fun runCommand(command: String, stdin: File? = null): RootResult = withContext(Dispatchers.IO) {
        val timeoutMs = ShizukuShell.timeoutFor(command)
        val process = try {
            newProcess(ShizukuShell.shellArgs(command))
        } catch (e: Exception) {
            return@withContext RootResult.Unavailable
        } ?: return@withContext RootResult.Unavailable
        val stdout = AtomicReference("")
        val stderr = AtomicReference("")
        val exitCode = AtomicReference<Int?>(null)
        val exitError = AtomicReference<Exception?>(null)
        val transferError = AtomicReference<Exception?>(null)
        var outputStream: OutputStream? = null
        var inputStream: InputStream? = null
        var errorStream: InputStream? = null
        var stdoutThread: Thread? = null
        var stderrThread: Thread? = null
        var writerThread: Thread? = null
        var waiterThread: Thread? = null
        try {
            val out = process.outputStream
            val stdoutStream = process.inputStream
            val stderrStream = process.errorStream
            outputStream = out
            inputStream = stdoutStream
            errorStream = stderrStream

            // Drain both pipes concurrently on daemon threads. A command that fills stderr while
            // stdout is being read (or hangs without closing either pipe) must never block the
            // coroutine that owns the global install queue.
            stdoutThread = thread(start = true, isDaemon = true, name = "shizuku-stdout") {
                stdout.set(drain(stdoutStream))
            }
            stderrThread = thread(start = true, isDaemon = true, name = "shizuku-stderr") {
                stderr.set(drain(stderrStream))
            }
            waiterThread = thread(start = true, isDaemon = true, name = "shizuku-wait") {
                try {
                    exitCode.set(process.waitFor())
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                } catch (e: Exception) {
                    exitError.set(e)
                }
            }
            writerThread = if (stdin != null) {
                thread(start = true, isDaemon = true, name = "shizuku-stdin") {
                    try {
                        out.use { stream ->
                            stdin.inputStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (!Thread.currentThread().isInterrupted) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    stream.write(buffer, 0, read)
                                }
                            }
                            stream.flush()
                        }
                    } catch (e: Exception) {
                        transferError.set(e)
                    }
                }
            } else {
                runCatching { out.close() }
                null
            }

            val code = withTimeoutOrNull(timeoutMs) {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    exitError.get()?.let { throw it }
                    exitCode.get()?.let { return@withTimeoutOrNull it }
                    delay(EXIT_POLL_MS)
                }
                @Suppress("UNREACHABLE_CODE")
                0
            } ?: return@withContext RootResult.Failed(ShizukuShell.timeoutMessage(timeoutMs))

            // pm has exited. Give the pipe readers and stdin writer a bounded chance to observe
            // EOF/EPIPE; the timeout above has already protected the queue from a hung process.
            joinQuietly(waiterThread, THREAD_JOIN_TIMEOUT_MS)
            joinQuietly(stdoutThread, THREAD_JOIN_TIMEOUT_MS)
            joinQuietly(stderrThread, THREAD_JOIN_TIMEOUT_MS)
            joinQuietly(writerThread, THREAD_JOIN_TIMEOUT_MS)
            currentCoroutineContext().ensureActive()
            val transferFailure = transferError.get()
            val output = listOf(stdout.get(), stderr.get(), transferFailure?.message.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString("\n")
            val parsed = ShizukuShell.parseResult(output, code)
            if (transferFailure != null && parsed is RootResult.Success) {
                RootResult.Failed(transferFailure.message ?: "APK transfer failed")
            } else {
                parsed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RootResult.Failed(e.message ?: "Shizuku shell error")
        } finally {
            // Kill the remote command and close its pipes so blocked reader/writer threads are
            // released on timeout and coroutine cancellation as well as normal completion.
            runCatching { process.destroy() }
            runCatching { outputStream?.close() }
            runCatching { inputStream?.close() }
            runCatching { errorStream?.close() }
            joinQuietly(waiterThread, CLEANUP_JOIN_TIMEOUT_MS)
            joinQuietly(writerThread, CLEANUP_JOIN_TIMEOUT_MS)
            joinQuietly(stdoutThread, CLEANUP_JOIN_TIMEOUT_MS)
            joinQuietly(stderrThread, CLEANUP_JOIN_TIMEOUT_MS)
        }
    }

    /** Reads a pipe to EOF while capping retained text, so a chatty process cannot fill the pipe. */
    private fun drain(stream: InputStream): String = runCatching {
        stream.bufferedReader().use { reader ->
            val result = StringBuilder()
            val buffer = CharArray(4 * 1024)
            while (true) {
                val read = reader.read(buffer)
                if (read < 0) break
                if (result.length < MAX_OUTPUT_CHARS) {
                    result.append(buffer, 0, minOf(read, MAX_OUTPUT_CHARS - result.length))
                }
            }
            result.toString()
        }
    }.getOrDefault("")

    private fun joinQuietly(target: Thread?, timeoutMs: Long) {
        if (target == null || target === Thread.currentThread()) return
        runCatching { target.join(timeoutMs) }
    }

    private fun newProcess(command: Array<String>): Process? {
        // Shizuku 13 removed the public Shizuku.newProcess helper; the service AIDL still exposes it.
        val binder = Shizuku.getBinder() ?: return null
        val service = IShizukuService.Stub.asInterface(binder) ?: return null
        val remote = service.newProcess(command, null, null) ?: return null
        val ctor = ShizukuRemoteProcess::class.java.getDeclaredConstructor(IRemoteProcess::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(remote) as? Process
    }

    companion object {
        const val PERMISSION_REQUEST_CODE = 4107
        private const val EXIT_POLL_MS = 50L
        private const val THREAD_JOIN_TIMEOUT_MS = 1_000L
        private const val CLEANUP_JOIN_TIMEOUT_MS = 100L
        private const val MAX_OUTPUT_CHARS = 64 * 1024
    }
}
