package dev.bikram.obtainnext.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** One batch must not send the user back to Settings after they declined. */
class InstallBatch(val isBatch: Boolean = false) {
    internal var permissionDeclined = false
}

internal class InstallQueue(private val busy: MutableStateFlow<Set<String>>) {
    private val mutex = Mutex()

    /** Reserve at enqueue time, including while waiting behind another app. */
    suspend fun run(appId: String, action: suspend () -> InstallEvent): InstallEvent? {
        while (true) {
            val before = busy.value
            if (appId in before) return null
            if (busy.compareAndSet(before, before + appId)) break
        }
        return try {
            mutex.withLock { action() }
        } finally {
            busy.update { it - appId }
        }
    }
}

/** Only the current queue item may request permission. A delayed activity result has its own ID. */
internal class InstallPermission(private val timeoutMs: Long = 180_000L) {
    private data class Request(val id: String, val result: CompletableDeferred<Unit>)

    @Volatile private var pending: Request? = null
    @Volatile var denials: Long = 0
        private set

    fun isPending(id: String): Boolean = pending?.let { it.id == id && it.result.isActive } == true

    fun returned(id: String) {
        pending?.takeIf { it.id == id }?.result?.complete(Unit)
    }

    /** Returns null on timeout. The activity result code is not a reliable permission check. */
    suspend fun request(batch: InstallBatch, launch: (String) -> Unit, granted: () -> Boolean): Boolean? {
        val request = Request(UUID.randomUUID().toString(), CompletableDeferred())
        check(pending == null)
        pending = request
        return try {
            launch(request.id)
            val result = withTimeoutOrNull(timeoutMs) {
                request.result.await()
                granted()
            }
            if (result != true) {
                denials++
                batch.permissionDeclined = true
            }
            result
        } finally {
            pending = null
            request.result.cancel()
        }
    }
}

/** A result may arrive before commit() returns. Never match by app ID alone on retries. */
internal object InstallBus {
    private val sessions = ConcurrentHashMap<Int, CompletableDeferred<InstallEvent>>()

    fun active(sessionId: Int): Boolean = sessions[sessionId]?.isActive == true

    fun complete(sessionId: Int, event: InstallEvent) {
        sessions[sessionId]?.complete(event)
    }

    suspend fun awaitResult(sessionId: Int, timeoutMs: Long = 300_000L, commit: () -> Unit): InstallEvent? {
        val result = CompletableDeferred<InstallEvent>()
        check(sessions.putIfAbsent(sessionId, result) == null)
        return try {
            commit()
            withTimeoutOrNull(timeoutMs) { result.await() }
        } finally {
            sessions.remove(sessionId, result)
            result.cancel()
        }
    }
}
