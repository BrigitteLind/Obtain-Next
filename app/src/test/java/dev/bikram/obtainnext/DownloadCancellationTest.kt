package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.ApkFiles
import dev.bikram.obtainnext.data.DownloadCancelledException
import dev.bikram.obtainnext.data.DownloadRegistry
import dev.bikram.obtainnext.data.InstallEvent
import dev.bikram.obtainnext.data.InstallQueue
import dev.bikram.obtainnext.data.ACTION_CANCEL_DOWNLOAD
import dev.bikram.obtainnext.data.handleDownloadCancelAction
import dev.bikram.obtainnext.data.DownloadRuntime
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadCancellationTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeCall : Call {
        @Volatile var canceled = false
        override fun request(): Request = Request.Builder().url("https://example.org/app.apk").build()
        override fun execute(): Response = error("FakeCall is not executed")
        override fun enqueue(responseCallback: Callback) = error("FakeCall is not enqueued")
        override fun cancel() { canceled = true }
        override fun isCanceled(): Boolean = canceled
        override fun clone(): Call = FakeCall()
        override fun isExecuted(): Boolean = false
        override fun timeout(): Timeout = Timeout()
    }

    @Test fun tokenCancelMarksCancelledAndCancelsAttachedJob() = runBlocking {
        val registry = DownloadRegistry()
        val job = launch { awaitCancellation() }
        val token = registry.register("app-a", job)
        assertTrue(registry.active.value.contains("app-a"))

        assertTrue(registry.cancel("app-a"))
        assertTrue(token.cancelled)
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(registry.isCancelled("app-a"))
        assertFalse(registry.active.value.contains("app-a"))
        assertFalse(registry.cancel("unknown-app"))
        // A second cancel is a no-op and reports nothing left to cancel.
        assertFalse(registry.cancel("app-a"))
    }

    @Test fun tokenCancelBeforeAttachingCallCancelsCallImmediately() = runBlocking {
        val registry = DownloadRegistry()
        val token = registry.register("app-b", null)
        assertTrue(registry.cancel("app-b"))
        assertTrue(token.cancelled)

        val call = FakeCall()
        val attached = registry.attachCall("app-b", call)
        assertTrue(attached.cancelled)
        assertTrue(call.canceled)
    }

    @Test fun finishOnlyRemovesMatchingTokenInstance() {
        val registry = DownloadRegistry()
        val first = registry.register("app-c", null)
        assertTrue(registry.cancel("app-c"))

        // A retry after cancel gets a fresh token for the same app id.
        val retry = registry.register("app-c", null)
        assertTrue(retry !== first)
        assertFalse(retry.cancelled)
        assertTrue(registry.active.value.contains("app-c"))

        // The old (already cancelled) attempt finishing late must not delete the new token.
        registry.finish("app-c", first)
        assertTrue(registry.active.value.contains("app-c"))
        assertTrue(registry.cancel("app-c"))
        assertTrue(retry.cancelled)

        val replacement = registry.register("app-c", null)
        registry.finishDownload("app-c", replacement)
        assertFalse(registry.active.value.contains("app-c"))
        assertFalse(registry.cancel("app-c"))
    }

    @Test fun duplicateRegisterWhileActiveReturnsDetachedToken() {
        val registry = DownloadRegistry()
        val active = registry.register("app-d", null)
        val duplicate = registry.register("app-d", null)
        assertTrue(duplicate !== active)

        // Finishing the duplicate must not disturb the active download's cancel token.
        registry.finish("app-d", duplicate)
        assertTrue(registry.cancel("app-d"))
        assertTrue(active.cancelled)
        assertFalse(duplicate.cancelled)
    }

    @Test fun cancelAllStopsBatchFlagAndCancelsEveryActiveToken() {
        val registry = DownloadRegistry()
        val a = registry.register("app-e1", null)
        val b = registry.register("app-e2", null)
        val done = registry.register("app-e3", null)
        registry.finishDownload("app-e3", done)

        assertEquals(2, registry.cancelAll())
        assertTrue(registry.isBatchStopped())
        assertTrue(a.cancelled)
        assertTrue(b.cancelled)
        assertFalse(done.cancelled)
        assertTrue(registry.active.value.isEmpty())
        assertEquals(0, registry.cancelAll())

        registry.resetBatch()
        assertFalse(registry.isBatchStopped())
    }

    @Test fun completionAndCancelAreMutuallyExclusive() {
        val registry = DownloadRegistry()
        val cancelled = registry.register("app-f", null)
        assertTrue(registry.cancel("app-f"))
        // Cancel won the race: completion must refuse to hand the APK to the installer.
        assertFalse(registry.finishDownload("app-f", cancelled))
        assertFalse(registry.active.value.contains("app-f"))

        val completed = registry.register("app-g", null)
        assertTrue(registry.finishDownload("app-g", completed))
        // Completion won the race: a late cancel must be a no-op.
        assertFalse(completed.cancelled)
        assertFalse(registry.cancel("app-g"))
        assertFalse(registry.active.value.contains("app-g"))
    }

    @Test fun staleFinishAfterRetryKeepsNewActiveMarker() {
        val registry = DownloadRegistry()
        val old = registry.register("app-h", null)
        assertTrue(registry.cancel("app-h"))
        val retry = registry.register("app-h", null)

        registry.finish("app-h", old)
        assertTrue(registry.active.value.contains("app-h"))
        registry.finishDownload("app-h", old)
        assertTrue(registry.active.value.contains("app-h"))
        assertTrue(registry.cancel("app-h"))
        assertTrue(retry.cancelled)
    }

    @Test fun coroutineCancellationRemovesQueuedItemWithoutRunningItsAction() = runBlocking {
        val busy = MutableStateFlow<Set<String>>(emptySet())
        val queue = InstallQueue(busy)
        val registry = DownloadRegistry()

        val first = async(start = CoroutineStart.UNDISPATCHED) {
            queue.run("queued-first") { awaitCancellation() }
        }
        val firstToken = registry.register("queued-first", first)
        var secondRan = false
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            queue.run("queued-second") {
                secondRan = true
                InstallEvent.Success("queued-second", "1")
            }
        }
        val secondToken = registry.register("queued-second", second)
        assertEquals(setOf("queued-first", "queued-second"), busy.value)
        assertTrue(registry.active.value.containsAll(setOf("queued-first", "queued-second")))

        assertTrue(registry.cancel("queued-second"))
        second.cancelAndJoin()
        yield()
        assertFalse(secondRan)
        assertTrue(secondToken.cancelled)
        assertEquals(setOf("queued-first"), busy.value)
        assertFalse(registry.active.value.contains("queued-second"))

        // The head of the queue is still untouched and can itself be cancelled.
        assertTrue(registry.cancel("queued-first"))
        first.join()
        assertTrue(firstToken.cancelled)
        assertTrue(busy.value.isEmpty())
        assertTrue(registry.active.value.isEmpty())
    }

    @Test fun apkFilesUseDeletesPartAndApkOnCancellation() = runBlocking {
        val dir = File(tmp.root, "apks").apply { mkdirs() }
        var part: File? = null
        var apk: File? = null
        val thrown = runCatching {
            ApkFiles.use(dir) { targetApk, targetPart ->
                apk = targetApk
                part = targetPart
                targetPart.writeBytes(ByteArray(1024) { 1 })
                targetApk.writeBytes(ByteArray(16) { 2 })
                throw DownloadCancelledException()
            }
        }.exceptionOrNull()

        assertTrue(thrown is DownloadCancelledException)
        assertFalse(part!!.exists())
        assertFalse(apk!!.exists())
        assertTrue(dir.listFiles().isNullOrEmpty())
    }

    @Test fun notificationCancelActionRoutesOnlyExplicitValidIntents() {
        DownloadRuntime.registry.resetBatch()
        val token = DownloadRuntime.registry.register("notif-app", null)

        // Wrong action, missing or blank app id never touch a live token.
        assertFalse(handleDownloadCancelAction(null, "notif-app"))
        assertFalse(handleDownloadCancelAction("dev.bikram.obtainnext.action.OTHER", "notif-app"))
        assertFalse(handleDownloadCancelAction(ACTION_CANCEL_DOWNLOAD, null))
        assertFalse(handleDownloadCancelAction(ACTION_CANCEL_DOWNLOAD, " "))
        assertFalse(token.cancelled)
        assertFalse(handleDownloadCancelAction(ACTION_CANCEL_DOWNLOAD, "some-other-app"))

        assertTrue(handleDownloadCancelAction(ACTION_CANCEL_DOWNLOAD, "notif-app"))
        assertTrue(token.cancelled)
        assertTrue(DownloadRuntime.registry.isCancelled("notif-app"))
        // Re-delivering the same broadcast cannot cancel a second time.
        assertFalse(handleDownloadCancelAction(ACTION_CANCEL_DOWNLOAD, "notif-app"))
        DownloadRuntime.registry.finish("notif-app", token)
    }
}
