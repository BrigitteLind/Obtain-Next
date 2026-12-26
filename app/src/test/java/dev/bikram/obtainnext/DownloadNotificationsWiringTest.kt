package dev.bikram.obtainnext

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Source/manifest wiring guard for the ongoing download notification, its Cancel action and the
 * three user-facing cancel entries. The project has no Robolectric, so the Android pieces are
 * asserted structurally; the routing decision itself is covered in DownloadCancellationTest.
 */
class DownloadNotificationsWiringTest {
    private fun repoRoot(): File =
        generateSequence(File(".").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt").isFile }
            ?: error("Cannot locate Obtain-Next checkout from working directory ${File(".").absoluteFile}")

    private fun source(relativePath: String): String = File(repoRoot(), relativePath).readText()

    @Test
    fun manifestRegistersNonExportedCancelReceiver() {
        val manifest = source("app/src/main/AndroidManifest.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(repoRoot(), "app/src/main/AndroidManifest.xml"))
        val receivers = document.getElementsByTagName("receiver")
        var found = false
        for (i in 0 until receivers.length) {
            val receiver = receivers.item(i) as org.w3c.dom.Element
            if (receiver.getAttribute("android:name") == ".data.DownloadCancelReceiver") {
                found = true
                assertTrue("cancel receiver must not be exported", receiver.getAttribute("android:exported") == "false")
            }
        }
        assertTrue("DownloadCancelReceiver must be declared in AndroidManifest.xml", found)
        assertTrue(manifest.contains(".data.DownloadCancelReceiver"))
    }

    @Test
    fun notificationBuildsExplicitImmutableCancelAction() {
        val notifications = source("app/src/main/java/dev/bikram/obtainnext/data/DownloadNotifications.kt")
        assertTrue(notifications.contains("const val ACTION_CANCEL_DOWNLOAD = \"dev.bikram.obtainnext.action.CANCEL_DOWNLOAD\""))
        assertTrue(notifications.contains("Intent(appContext, DownloadCancelReceiver::class.java)"))
        assertTrue(notifications.contains(".putExtra(EXTRA_APP_ID, app.id)"))
        assertTrue("PendingIntent identity must be unique per app even on hashCode collisions",
            notifications.contains(".setData(Uri.parse(\"obtainnext://cancel-download/\${Uri.encode(app.id)}\"))"))
        assertTrue(notifications.contains("PendingIntent.getBroadcast("))
        assertTrue(notifications.contains("PendingIntent.FLAG_IMMUTABLE"))
        assertTrue(notifications.contains("NotificationManager.IMPORTANCE_LOW"))
        assertTrue(notifications.contains(".addAction(0, AppStrings.get(R.string.common_cancel), cancel)"))
        assertTrue("progress notification must be ongoing", notifications.contains(".setOngoing(true)"))
        assertTrue("progress must be updated in place", notifications.contains("setProgress(100, percent, false)"))
        assertTrue(notifications.contains("DownloadRuntime.registry.cancel(appId)"))
        assertTrue(notifications.contains("handleDownloadCancelAction(intent.action, appId)"))
        assertTrue(notifications.contains("action != ACTION_CANCEL_DOWNLOAD || appId.isNullOrBlank()"))
    }

    @Test
    fun installerPublishesProgressAndCleansUpOnEveryExit() {
        val installer = source("app/src/main/java/dev/bikram/obtainnext/data/Installer.kt")
        assertTrue(installer.contains("registry.attachCall(app.id, call)"))
        assertTrue(installer.contains("notifications.startOrUpdate(app, 0f, 0L, -1L)"))
        assertTrue(installer.contains("notifications.startOrUpdate(app, p, done, total)"))
        assertTrue(installer.contains("notifications.finish(app.id)"))
        assertTrue("verification must remain cancellable until coordinator commits",
            !installer.contains("registry.finish(app.id"))
        assertTrue("a cancelled OkHttp read must not surface as a failed download",
            installer.contains("if (downloadToken.cancelled) throw DownloadCancelledException() else throw e"))
        assertTrue(installer.contains("data class Cancelled(val appId: String) : InstallEvent"))
    }

    @Test
    fun queueAndViewModelHandleCancelledWithoutReportingFailure() {
        val coordinator = source("app/src/main/java/dev/bikram/obtainnext/data/InstallCoordinator.kt")
        assertTrue(coordinator.contains("registry.register(appId, currentCoroutineContext().job)"))
        assertTrue("each install must run in its own child scope so one cancel cannot abort the batch",
            coordinator.contains("coroutineScope {"))
        assertTrue(coordinator.contains("registry.finish(appId, current)"))
        assertTrue(coordinator.contains("if (e is DownloadCancelledException || current.cancelled)"))
        assertTrue(coordinator.contains("token.throwIfCancelled()"))
        assertTrue("cancel must be released before the installer is launched",
            coordinator.contains("registry.finishDownload(app.id, token)"))
        assertTrue(coordinator.contains("if (token?.cancelled == true) InstallEvent.Cancelled(appId) else throw e"))

        val vm = source("app/src/main/java/dev/bikram/obtainnext/ObtainXViewModel.kt")
        assertTrue(vm.contains("fun cancelDownload(appId: String)"))
        assertTrue(vm.contains("DownloadRuntime.registry.cancel(appId)"))
        assertTrue(vm.contains("fun cancelAllDownloads()"))
        assertTrue(vm.contains("DownloadRuntime.registry.cancelAll()"))
        assertTrue(vm.contains("is InstallEvent.Cancelled ->"))
        assertTrue(vm.contains("DownloadRuntime.registry.isBatchStopped()"))
        assertTrue(vm.contains("InstallBatch(isBatch = true)"))
        assertTrue(vm.contains("val activeDownloads: StateFlow<Set<String>> = DownloadRuntime.registry.active"))
    }

    @Test
    fun listDetailAndQueueExposeCancelEntries() {
        val list = source("app/src/main/java/dev/bikram/obtainnext/ui/AppListScreen.kt")
        assertTrue(list.contains("onCancelDownload = { vm.cancelDownload(state.app.id) }"))
        assertTrue(list.contains("onClick = { vm.cancelAllDownloads() }"))
        assertTrue(list.contains("contentDescription = stringResource(R.string.cancel_download_queue)"))
        assertTrue(list.contains("text = stringResource(R.string.common_cancel)"))
        assertTrue("a queued card item must show the queued label", list.contains("text = stringResource(R.string.download_queued)"))
        assertTrue("busyInstalling includes queued items, so queued must not be filtered out by it",
            !list.contains("!busyInstalling.contains(state.app.id)"))

        val detail = source("app/src/main/java/dev/bikram/obtainnext/ui/AppDetailScreen.kt")
        assertTrue(detail.contains("onClick = { vm.cancelDownload(app.id) }"))
        assertTrue(detail.contains("text = stringResource(R.string.common_cancel)"))
        assertTrue("a queued detail page must expose cancel even though it is busyInstalling",
            detail.contains("val queued = activeDownloads.contains(app.id) && !downloading"))
        assertTrue(detail.contains("text = stringResource(R.string.cancel_download_queue)"))
        assertTrue(detail.contains("onClick = { vm.cancelAllDownloads() }"))
    }

    @Test
    fun downloadStringsExistInBothLocales() {
        val en = source("app/src/main/res/values/downloads.xml")
        val zh = source("app/src/main/res/values-zh-rCN/downloads.xml")
        val keys = listOf(
            "cancel_download", "cancel_download_queue", "msg_download_cancelled",
            "download_queued", "channel_downloads_name", "channel_downloads_description",
            "notif_downloading_title",
        )
        for (key in keys) {
            assertTrue("missing English string $key", en.contains("name=\"$key\""))
            assertTrue("missing Chinese string $key", zh.contains("name=\"$key\""))
        }
        // Common strings stay in the main files so we never redefine (and clash with) them.
        val mainEn = source("app/src/main/res/values/strings.xml")
        val mainZh = source("app/src/main/res/values-zh-rCN/strings.xml")
        assertTrue(mainEn.contains("name=\"common_cancel\""))
        assertTrue(mainZh.contains("name=\"common_cancel\""))
        assertTrue(!en.contains("name=\"common_cancel\"") && !zh.contains("name=\"common_cancel\""))
    }
}
