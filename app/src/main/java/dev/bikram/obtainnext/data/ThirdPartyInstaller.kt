package dev.bikram.obtainnext.data

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.FileProvider
import dev.bikram.obtainnext.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A user-installed app that can install APKs through `INSTALL_PACKAGE` or `VIEW`. */
data class InstallerOption(val packageName: String, val label: String)

/** A resolved installer package and the install actions its activities advertise. */
internal data class InstallerTarget(
    val option: InstallerOption,
    val supportsInstallPackage: Boolean,
    val supportsView: Boolean,
)

/** Pure helpers for retaining APKs long enough for an asynchronous external installer. */
internal object ThirdPartyInstall {
    const val DIR_NAME = "third_party_install"
    const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    const val MIME_TYPE = "application/vnd.android.package-archive"

    /** Picks the action advertised by a candidate; INSTALL_PACKAGE wins when both are supported. */
    fun actionFor(supportsInstallPackage: Boolean, supportsView: Boolean): String? = when {
        supportsInstallPackage -> Intent.ACTION_INSTALL_PACKAGE
        supportsView -> Intent.ACTION_VIEW
        else -> null
    }

    /**
     * Copies [source] into [directory] and returns the retained copy. The source may be deleted
     * afterwards; the copy stays until [cleanup] sees it is older than [MAX_AGE_MS].
     */
    fun retain(source: File, directory: File): File {
        if (!directory.exists() && !directory.mkdirs()) {
            throw java.io.IOException("Cannot create ${directory.absolutePath}")
        }
        val target = File(directory, "install-${System.currentTimeMillis()}-${source.name}")
        return try {
            source.copyTo(target, overwrite = true)
            target
        } catch (e: Exception) {
            target.delete()
            throw e
        }
    }

    /** Deletes retained APKs older than [maxAgeMs]; returns the number removed. */
    fun cleanup(directory: File, now: Long = System.currentTimeMillis(), maxAgeMs: Long = MAX_AGE_MS): Int {
        val files = directory.listFiles() ?: return 0
        var removed = 0
        for (file in files) {
            if (file.isFile && now - file.lastModified() > maxAgeMs && file.delete()) removed++
        }
        return removed
    }
}

/**
 * Hands an APK to a third-party installer app. Third-party installers are asynchronous and do not
 * report into [InstallResultReceiver], so the coordinator treats a successful launch as "handed
 * off" and re-checks installed versions when the app returns to the foreground.
 */
class ThirdPartyInstaller(private val context: Context) {

    /**
     * Lists user-installed apps that can receive an APK install request, covering both
     * `ACTION_INSTALL_PACKAGE` handlers and installers that only advertise
     * `ACTION_VIEW` for `application/vnd.android.package-archive`. System/OEM installers and
     * Obtain-Next itself are excluded.
     */
    fun availableInstallers(): List<InstallerOption> = candidates(probeUri()).map { it.option }

    /** Removes retained APK copies older than 24h; called when the app starts. */
    fun cleanupStale(now: Long = System.currentTimeMillis()): Int =
        ThirdPartyInstall.cleanup(File(context.filesDir, ThirdPartyInstall.DIR_NAME), now = now)

    /**
     * Resolves candidates for [uri] from all four query shapes. The MIME-only queries catch
     * installers whose filters do not require a content scheme, while the URI queries match the
     * exact content:// request that will be sent. Packages are de-duplicated and filtered before
     * any UI or grant happens.
     */
    internal fun candidates(uri: Uri): List<InstallerTarget> {
        val pm = context.packageManager
        val byPackage = LinkedHashMap<String, CandidateBuilder>()
        fun collect(intent: Intent, supportsInstallPackage: Boolean, supportsView: Boolean) {
            for (info in queryHandlers(intent)) {
                val activity = info.activityInfo ?: continue
                val pkg = activity.packageName ?: continue
                val appInfo = activity.applicationInfo ?: continue
                if (!isThirdPartyCandidate(pkg, context.packageName, isSystemApp(appInfo))) continue
                val builder = byPackage.getOrPut(pkg) {
                    val label = runCatching { info.loadLabel(pm).toString().trim() }
                        .getOrDefault("")
                        .ifBlank { pkg }
                    CandidateBuilder(InstallerOption(pkg, label))
                }
                if (supportsInstallPackage) builder.supportsInstallPackage = true
                if (supportsView) builder.supportsView = true
            }
        }
        collect(baseIntent(uri), supportsInstallPackage = true, supportsView = false)
        collect(baseTypeIntent(), supportsInstallPackage = true, supportsView = false)
        collect(viewIntent(uri), supportsInstallPackage = false, supportsView = true)
        collect(viewTypeIntent(), supportsInstallPackage = false, supportsView = true)
        return byPackage.values
            .map { InstallerTarget(it.option, it.supportsInstallPackage, it.supportsView) }
            .sortedBy { it.option.label.lowercase() }
    }

    private class CandidateBuilder(val option: InstallerOption) {
        var supportsInstallPackage = false
        var supportsView = false
    }

    /**
     * Launches [apk] through the preferred package when it is installed and advertised as a
     * candidate; otherwise opens Obtain-Next's own installer picker. Returns true when the target
     * installer or the picker was started.
     */
    fun launch(apk: File, preferredPackage: String?): Boolean {
        val uri = try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        } catch (e: Exception) {
            return false
        }
        val candidates = candidates(uri)
        if (preferredPackage != null) {
            val target = candidates.firstOrNull { it.option.packageName == preferredPackage }
            if (target != null) return startTarget(target, uri)
        }
        if (candidates.isEmpty()) return false
        return try {
            context.startActivity(
                Intent(context, ThirdPartyChooserActivity::class.java)
                    .putExtra(ThirdPartyChooserActivity.EXTRA_APK_PATH, apk.absolutePath)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /**
     * Grants read access to [uri] only to the package that will receive the install request and
     * starts an explicit intent for it. Other candidates never receive a grant.
     */
    internal fun startTarget(target: InstallerTarget, uri: Uri): Boolean {
        val pkg = target.option.packageName
        val action = ThirdPartyInstall.actionFor(target.supportsInstallPackage, target.supportsView) ?: return false
        val intent = Intent(action).setDataAndType(uri, ThirdPartyInstall.MIME_TYPE).apply {
            setPackage(pkg)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            revokeGrant(uri)
            false
        } catch (e: SecurityException) {
            revokeGrant(uri)
            false
        } catch (e: Exception) {
            revokeGrant(uri)
            false
        }
    }

    private fun revokeGrant(uri: Uri) {
        try {
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            // The grant may already have been revoked or never applied.
        }
    }

    private fun probeUri(): Uri =
        Uri.parse("content://${context.packageName}.fileprovider/probe.apk")

    private fun baseIntent(uri: Uri): Intent =
        Intent(Intent.ACTION_INSTALL_PACKAGE).setDataAndType(uri, ThirdPartyInstall.MIME_TYPE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun baseTypeIntent(): Intent =
        Intent(Intent.ACTION_INSTALL_PACKAGE).setType(ThirdPartyInstall.MIME_TYPE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun viewIntent(uri: Uri): Intent =
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, ThirdPartyInstall.MIME_TYPE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun viewTypeIntent(): Intent =
        Intent(Intent.ACTION_VIEW).setType(ThirdPartyInstall.MIME_TYPE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun queryHandlers(intent: Intent): List<android.content.pm.ResolveInfo> = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }.getOrDefault(emptyList())

    companion object {
        /** Known system/OEM package-installer packages, excluded even if flagged non-system on a ROM. */
        private val SYSTEM_INSTALLERS = setOf(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.xiaomi.packageinstaller",
            "com.coloros.packageinstaller",
            "com.oplus.appdetail",
        )

        /** Pure predicate used to filter install-handler queries to third-party apps. */
        fun isThirdPartyCandidate(packageName: String, ownPackage: String, isSystemApp: Boolean): Boolean =
            packageName != ownPackage && !isSystemApp && packageName !in SYSTEM_INSTALLERS

        private fun isSystemApp(info: ApplicationInfo): Boolean =
            (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
    }
}

/**
 * Obtain-Next's own chooser for "ask every time" handoffs. It lists both `INSTALL_PACKAGE` and
 * VIEW-only third-party installers, then grants the content URI to the single package the user
 * selects. This avoids granting read access to every handler before the user chooses.
 */
class ThirdPartyChooserActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val apkPath = intent.getStringExtra(EXTRA_APK_PATH)
        if (apkPath.isNullOrBlank()) {
            finish()
            return
        }
        val installer = ThirdPartyInstaller(this)
        val uri = runCatching {
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", File(apkPath))
        }.getOrNull()
        val targets = uri?.let { installer.candidates(it) }.orEmpty()
        if (uri == null || targets.isEmpty()) {
            Toast.makeText(this, R.string.install_no_third_party_app, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.install_method_third_party)
            .setItems(targets.map { it.option.label }.toTypedArray()) { _, which ->
                val started = installer.startTarget(targets[which], uri)
                if (!started) {
                    Toast.makeText(this, R.string.install_no_third_party_app, Toast.LENGTH_SHORT).show()
                }
                finish()
            }
            .setOnCancelListener { finish() }
            .show()
    }

    companion object {
        const val EXTRA_APK_PATH = "dev.bikram.obtainnext.extra.APK_PATH"
    }
}

/** Copies an APK into the retained directory off the main thread. */
internal suspend fun retainApkForThirdParty(source: File, directory: File): File = withContext(Dispatchers.IO) {
    ThirdPartyInstall.cleanup(directory)
    ThirdPartyInstall.retain(source, directory)
}

/** Deletes a retained APK off the main thread. */
internal suspend fun deleteRetainedApk(file: File) = withContext(Dispatchers.IO) {
    runCatching { file.delete() }
}
