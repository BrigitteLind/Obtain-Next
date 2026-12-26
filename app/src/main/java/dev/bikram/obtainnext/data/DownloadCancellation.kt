package dev.bikram.obtainnext.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Call
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Thrown when the user cancels a download; never reported as a download failure. */
class DownloadCancelledException : CancellationException("Download cancelled by user")

/**
 * Per-app cancellation token. [InstallQueue] already reserves each appId once, so one token
 * covers both the queued coroutine and the active OkHttp transfer.
 */
class DownloadToken(val appId: String) {
    @Volatile var cancelled: Boolean = false
        private set

    /** Cleared once the download has finished and installation has started. */
    @Volatile var cancellable: Boolean = true
        private set

    @Volatile var call: Call? = null
    @Volatile var job: Job? = null

    /** Atomically wins the race against completion; only the winner decides cancel vs install. */
    @Synchronized
    fun cancel(): Boolean {
        if (!cancellable || cancelled) return false
        cancelled = true
        // Interrupt a blocked OkHttp connect/read immediately, then cancel the coroutine so a
        // queued item waiting on the install mutex is removed without ever starting a request.
        call?.cancel()
        job?.cancel(DownloadCancelledException())
        return true
    }

    /**
     * Claims download completion and closes the cancellation window. Returns false if the user
     * already cancelled first, in which case the caller must not launch the installer.
     */
    @Synchronized
    fun tryComplete(): Boolean {
        if (cancelled) return false
        cancellable = false
        call = null
        job = null
        return true
    }

    @Synchronized
    fun isCancellable(): Boolean = cancellable && !cancelled

    fun throwIfCancelled() {
        if (cancelled) throw DownloadCancelledException()
    }
}

class DownloadRegistry {
    private val tokens = ConcurrentHashMap<String, DownloadToken>()
    private val stopBatch = AtomicBoolean(false)
    private val _active = MutableStateFlow<Set<String>>(emptySet())

    /** Apps with a queued, requesting or transferring download; cleared before installation. */
    val active: StateFlow<Set<String>> = _active.asStateFlow()

    private fun markActive(appId: String) { _active.update { it + appId } }

    /**
     * Registers a token for [appId]. If an active token already exists for the same app
     * (for example a duplicate install request), the returned token is detached and cannot
     * disturb the active one; [finish] with it is a no-op.
     */
    @Synchronized
    fun register(appId: String, job: Job?): DownloadToken {
        val token = DownloadToken(appId).also { it.job = job }
        val existing = tokens.putIfAbsent(appId, token)
        if (existing == null) {
            markActive(appId)
            return token
        }
        if (existing.job?.isActive == true || existing.isCancellable()) return token
        tokens.replace(appId, existing, token)
        markActive(appId)
        return token
    }

    /** Attaches the transfer call to the token for [appId]; cancels it right away if already cancelled. */
    @Synchronized
    fun attachCall(appId: String, call: Call): DownloadToken {
        var created = false
        val token = tokens.computeIfAbsent(appId) {
            created = true
            DownloadToken(it)
        }
        if (created) markActive(appId)
        token.call = call
        if (token.cancelled) call.cancel()
        return token
    }

    /** Removes [token] only if it is still the current token for [appId] (prevents retry races). */
    @Synchronized
    fun finish(appId: String, token: DownloadToken) {
        if (tokens.remove(appId, token)) _active.update { it - appId }
        token.call = null
        token.job = null
    }

    /**
     * Atomically completes the download phase. Returns false when a cancel won the race, and the
     * installer must not be started. The token is removed either way.
     */
    @Synchronized
    fun finishDownload(appId: String, token: DownloadToken): Boolean {
        val completed = token.tryComplete()
        // Do not drop the marker when a quick retry already registered a new token.
        if (tokens.remove(appId, token)) _active.update { it - appId }
        return completed
    }

    @Synchronized
    fun cancel(appId: String): Boolean {
        val token = tokens[appId] ?: return false
        val cancelled = token.cancel()
        if (cancelled) _active.update { it - appId }
        return cancelled
    }

    /** Cancels the batch flag and every active download; returns how many tokens were cancelled. */
    @Synchronized
    fun cancelAll(): Int {
        stopBatch.set(true)
        var count = 0
        for (token in tokens.values) {
            if (token.cancel()) {
                _active.update { it - token.appId }
                count++
            }
        }
        return count
    }

    fun isBatchStopped(): Boolean = stopBatch.get()

    fun resetBatch() {
        stopBatch.set(false)
    }

    fun isCancelled(appId: String): Boolean = tokens[appId]?.cancelled == true
}

/** Process-wide registry shared by the ViewModel, coordinator, installer and notification receiver. */
object DownloadRuntime {
    val registry: DownloadRegistry = DownloadRegistry()
}
