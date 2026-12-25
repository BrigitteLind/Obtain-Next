package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.ApkFiles
import dev.bikram.obtainnext.data.InstallBatch
import dev.bikram.obtainnext.data.InstallBus
import dev.bikram.obtainnext.data.InstallEvent
import dev.bikram.obtainnext.data.InstallPermission
import dev.bikram.obtainnext.data.InstallQueue
import dev.bikram.obtainnext.data.SourceType
import dev.bikram.obtainnext.data.TrackedApp
import dev.bikram.obtainnext.data.matches
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class InstallQueueTest {
    @get:Rule val tmp = TemporaryFolder()

    private val busy = MutableStateFlow<Set<String>>(emptySet())
    private val queue = InstallQueue(busy)

    @Test fun waitsForFinalResultAndPreventsDuplicates() = runBlocking {
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            queue.run("a") { checkNotNull(InstallBus.awaitResult(17, 2_000) {}) }
        }
        var secondStarted = false
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            queue.run("b") {
                secondStarted = true
                InstallEvent.Success("b", "2", viaRoot = true)
            }
        }
        assertEquals(setOf("a", "b"), busy.value)
        assertNull(queue.run("a") { error("duplicate active app") })
        assertNull(queue.run("b") { error("duplicate queued app") })
        InstallBus.complete(16, InstallEvent.Success("a", "1"))
        assertFalse(first.isCompleted)
        assertFalse(secondStarted)
        val aborted = InstallEvent.Failed("a", "cancelled")
        InstallBus.complete(17, aborted)
        assertEquals(aborted, first.await())
        assertEquals(InstallEvent.Success("b", "2", viaRoot = true), second.await())
        assertTrue(busy.value.isEmpty())
        assertFalse(InstallBus.active(17))
    }

    @Test fun releasesReservationsOnCancellationAndTimeout() = runBlocking {
        val active = async(start = CoroutineStart.UNDISPATCHED) { queue.run("a") { awaitCancellation() } }
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { queue.run("b") { error("cancelled") } }
        waiting.cancelAndJoin()
        assertEquals(setOf("a"), busy.value)
        active.cancelAndJoin()
        assertTrue(busy.value.isEmpty())
        assertNull(InstallBus.awaitResult(18, timeoutMs = 1) {})
        assertFalse(InstallBus.active(18))
        val expected = InstallEvent.Success("a", "2")
        val actual = InstallBus.awaitResult(19) {
            InstallBus.complete(18, InstallEvent.Failed("a", "late"))
            InstallBus.complete(19, expected)
        }
        assertEquals(expected, actual)
    }

    @Test fun authorizationIsScopedAndRecheckedOnReturn() = runBlocking {
        val gate = InstallPermission()
        val batch = InstallBatch()
        var oldId = ""
        val denied = gate.request(batch, { id ->
            oldId = id
            gate.returned(id)
        }) { false }
        assertEquals(false, denied)
        assertTrue(batch.permissionDeclined)
        assertEquals(1L, gate.denials)
        assertFalse(gate.isPending(oldId))
        val granted = gate.request(InstallBatch(), { id ->
            gate.returned(oldId)
            assertTrue(gate.isPending(id))
            gate.returned(id)
        }) { true }
        assertEquals(true, granted)
        assertEquals(1L, gate.denials)
    }

    @Test fun failedCommitReleasesSessionAndQueue() = runBlocking {
        val failure = runCatching {
            queue.run("a") {
                checkNotNull(InstallBus.awaitResult(20) { throw IOException("commit failed") })
            }
        }.exceptionOrNull()
        assertTrue(failure is IOException)
        assertFalse(InstallBus.active(20))
        assertTrue(busy.value.isEmpty())
        val expected = InstallEvent.Success("a", "3")
        assertEquals(expected, queue.run("a") { expected })
    }

    @Test fun cancellationDuringPermissionWaitReleasesFileAndRequest() = runBlocking {
        val dir = tmp.newFolder()
        val gate = InstallPermission()
        var id = ""
        val task = async(start = CoroutineStart.UNDISPATCHED) {
            ApkFiles.use(dir) { apk, _ ->
                apk.writeText("waiting")
                gate.request(InstallBatch(), { id = it }) { error("cancelled") }
            }
        }
        assertTrue(gate.isPending(id))
        assertEquals(1, dir.listFiles()!!.size)
        task.cancelAndJoin()
        assertFalse(gate.isPending(id))
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun abandonedPermissionRequestExpires() = runBlocking {
        val gate = InstallPermission(timeoutMs = 1)
        val batch = InstallBatch()
        var requestId = ""
        assertNull(gate.request(batch, { requestId = it }) { error("no result") })
        assertTrue(batch.permissionDeclined)
        assertFalse(gate.isPending(requestId))
        gate.returned(requestId)
        assertEquals(1L, gate.denials)
    }

    @Test fun onlyPendingApkAndUnrelatedOrRecentFilesSurviveCleanup() = runBlocking {
        val dir = tmp.newFolder()
        val now = System.currentTimeMillis()
        fun old(name: String) = File(dir, name).apply {
            writeText("cached")
            check(setLastModified(now - 86_400_001L))
        }
        val oldApk = old("previous.apk")
        val oldPart = old("failed.apk.part")
        val unrelated = old("notes.txt")
        val recent = File(dir, "recent.apk").apply { writeText("recent") }
        val error = runCatching {
            ApkFiles.use(dir) { apk, part ->
                old(apk.name)
                old(part.name)
                ApkFiles.cleanup(dir, now)
                assertTrue(apk.exists())
                assertTrue(part.exists())
                assertFalse(oldApk.exists())
                assertFalse(oldPart.exists())
                throw IOException("download failed")
            }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(setOf(unrelated, recent), dir.listFiles()!!.toSet())
    }

    @Test fun detectsChangesToInstallTarget() {
        val app = TrackedApp("id", "https://example.org", SourceType.HTML, "Sample", latestVersion = "3")
        assertTrue(app.matches(app.copy(name = "Renamed", pinned = true)))
        assertFalse(app.matches(null))
        assertFalse(app.matches(app.copy(skipVersion = "3")))
        assertFalse(app.matches(app.copy(latestVersion = "4")))
        assertFalse(app.matches(app.copy(latestApkUrl = "https://example.org/other.apk")))
        assertFalse(app.matches(app.copy(apkFilterRegex = "arm64")))
    }
}
