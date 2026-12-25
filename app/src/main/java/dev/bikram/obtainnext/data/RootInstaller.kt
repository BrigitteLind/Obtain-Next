package dev.bikram.obtainnext.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/** Result of a privileged (`su`) shell operation. */
sealed interface RootResult {
    /** The command completed successfully. */
    data object Success : RootResult

    /** `su` is missing, denied or otherwise unusable; callers should fall back to the system installer. */
    data object Unavailable : RootResult

    /** `su` worked but the package manager command failed. [message] is the raw failure line. */
    data class Failed(val message: String) : RootResult
}

/** Pure helpers for building and parsing root shell commands (unit-testable on the JVM). */
object RootCommand {

    /** POSIX single-quote escaping so paths and package names can never be injected into `su -c`. */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun installCommand(apkPath: String): String = "pm install -r -d ${shellQuote(apkPath)}"

    fun uninstallCommand(packageName: String): String = "pm uninstall ${shellQuote(packageName)}"

    fun isRootIdOutput(output: String): Boolean {
        val text = output.trim()
        return Regex("""uid=\d+\(root\)""").containsMatchIn(text) || text == "uid=0"
    }

    fun isSuFailure(output: String): Boolean {
        val lower = output.lowercase()
        return lower.contains("permission denied") ||
            lower.contains("not allowed") ||
            lower.contains("access denied") ||
            lower.contains("su: not found") ||
            lower.contains("not found: su") ||
            lower.contains("su: inaccessible") ||
            lower.contains("cannot execute")
    }

    fun parseResult(output: String, exitCode: Int): RootResult {
        val text = output.trim()
        if (text.contains("Success")) return RootResult.Success
        if (isSuFailure(text)) return RootResult.Unavailable
        val firstLine = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?: return RootResult.Failed("exit code $exitCode")
        return RootResult.Failed(firstLine)
    }
}

/**
 * Runs package-manager commands through `su`. Only used when the user enabled root silent install
 * and `su` actually grants uid 0; every other case reports [RootResult.Unavailable] so the caller
 * can fall back to `PackageInstaller`.
 */
class RootInstaller {

    suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        val result = runSu("id", timeoutSeconds = 8)
        result is RootResult.Success
    }

    suspend fun install(apk: File): RootResult = withContext(Dispatchers.IO) {
        runSu(RootCommand.installCommand(apk.absolutePath), timeoutSeconds = 180)
    }

    suspend fun uninstall(packageName: String): RootResult = withContext(Dispatchers.IO) {
        runSu(RootCommand.uninstallCommand(packageName), timeoutSeconds = 60)
    }

    private fun runSu(command: String, timeoutSeconds: Long): RootResult {
        val process = try {
            ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            return RootResult.Unavailable
        }
        return try {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                RootResult.Failed("timed out after ${timeoutSeconds}s")
            } else {
                val output = runCatching {
                    process.inputStream.bufferedReader().use { it.readText() }
                }.getOrDefault("")
                if (command == "id") {
                    if (process.exitValue() == 0 && RootCommand.isRootIdOutput(output)) {
                        RootResult.Success
                    } else {
                        RootResult.Unavailable
                    }
                } else {
                    RootCommand.parseResult(output, process.exitValue())
                }
            }
        } catch (e: Exception) {
            runCatching { process.destroyForcibly() }
            RootResult.Failed(e.message ?: "shell error")
        } finally {
            runCatching { process.destroy() }
        }
    }
}
