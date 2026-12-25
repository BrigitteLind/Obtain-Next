package dev.bikram.obtainnext

import android.content.Intent
import dev.bikram.obtainnext.data.AppStore
import dev.bikram.obtainnext.data.BackupCodec
import dev.bikram.obtainnext.data.InstallEvent
import dev.bikram.obtainnext.data.InstallMethod
import dev.bikram.obtainnext.data.RootResult
import dev.bikram.obtainnext.data.Settings
import dev.bikram.obtainnext.data.ShizukuShell
import dev.bikram.obtainnext.data.ShizukuStatus
import dev.bikram.obtainnext.data.ThirdPartyInstall
import dev.bikram.obtainnext.data.ThirdPartyInstaller
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class InstallMethodsTest {

    @Test
    fun legacyRootSwitchMigratesToRootBackend() {
        val legacy = JSONObject().put("themeMode", 2).put("rootInstall", true)
        val settings = AppStore.settingsFromJson(legacy)
        assertEquals(InstallMethod.ROOT.id, settings.installMethod)
        assertTrue(settings.rootInstall)
    }

    @Test
    fun legacyWithoutRootStaysSystem() {
        val settings = AppStore.settingsFromJson(JSONObject().put("themeMode", 1))
        assertEquals(InstallMethod.SYSTEM.id, settings.installMethod)
        assertFalse(settings.rootInstall)
    }

    @Test
    fun explicitInstallMethodWinsOverLegacyRootFlag() {
        val json = JSONObject().put("rootInstall", true).put("installMethod", "shizuku")
        val settings = AppStore.settingsFromJson(json)
        assertEquals(InstallMethod.SHIZUKU.id, settings.installMethod)
        assertFalse(settings.rootInstall)
    }

    @Test
    fun unknownInstallMethodFallsBackToSystem() {
        val json = JSONObject().put("installMethod", "bogus").put("rootInstall", true)
        val settings = AppStore.settingsFromJson(json)
        assertEquals(InstallMethod.SYSTEM.id, settings.installMethod)
        assertFalse(settings.rootInstall)
    }

    @Test
    fun roundTripPreservesInstallPreferences() {
        val settings = Settings(
            installMethod = InstallMethod.THIRD_PARTY.id,
            thirdPartyInstallerPackage = "com.example.installer",
        )
        val restored = AppStore.settingsFromJson(AppStore.settingsToJson(settings))
        assertEquals(InstallMethod.THIRD_PARTY.id, restored.installMethod)
        assertEquals("com.example.installer", restored.thirdPartyInstallerPackage)
        assertFalse(restored.rootInstall)
    }

    @Test
    fun blankThirdPartyPackageBecomesNull() {
        val json = JSONObject().put("installMethod", "third_party").put("thirdPartyInstallerPackage", "  ")
        assertNull(AppStore.settingsFromJson(json).thirdPartyInstallerPackage)
    }

    @Test
    fun backupExcludesDeviceInstallPreferences() {
        val settings = Settings(
            installMethod = InstallMethod.THIRD_PARTY.id,
            thirdPartyInstallerPackage = "com.example.installer",
        )
        val root = JSONObject(BackupCodec.encode(emptyList(), settings))
        val portable = root.getJSONObject("settings")
        assertFalse(portable.has("rootInstall"))
        assertFalse(portable.has("installMethod"))
        assertFalse(portable.has("thirdPartyInstallerPackage"))
        val decoded = BackupCodec.decode(root.toString(), emptyList()).settings!!
        assertEquals(InstallMethod.SYSTEM.id, decoded.installMethod)
        assertNull(decoded.thirdPartyInstallerPackage)
        assertFalse(decoded.rootInstall)
    }

    @Test
    fun backupWithInstallPreferencesDecodesToDeviceDefaults() {
        val backup = """{
            "apps":[],
            "settings":{"themeMode":2,"installMethod":"third_party",
                "thirdPartyInstallerPackage":"com.example.installer","rootInstall":true}
        }"""
        val decoded = BackupCodec.decode(backup, emptyList()).settings!!
        assertEquals(InstallMethod.SYSTEM.id, decoded.installMethod)
        assertNull(decoded.thirdPartyInstallerPackage)
        assertFalse(decoded.rootInstall)
    }

    @Test
    fun shizukuShellBuildsStreamingInstallCommandWithoutPrivatePath() {
        val command = ShizukuShell.installCommand(123456L)
        assertEquals(
            "pm install -S 123456 -r -d",
            command,
        )
        assertFalse(command.contains("/"))
        assertFalse(command.contains("files/apks"))
        assertArrayEquals(
            arrayOf("sh", "-c", command),
            ShizukuShell.shellArgs(command),
        )
        assertEquals(RootResult.Success, ShizukuShell.parseResult("Success\n", 0))
        assertTrue(ShizukuShell.parseResult("Failure [INSTALL_FAILED_INVALID_APK]", 1) is RootResult.Failed)
    }

    @Test
    fun shizukuTimeoutPolicyBoundsProcessExecution() {
        assertEquals(
            ShizukuShell.INSTALL_TIMEOUT_MS,
            ShizukuShell.timeoutFor(ShizukuShell.installCommand(123456L)),
        )
        assertEquals(ShizukuShell.UNINSTALL_TIMEOUT_MS, ShizukuShell.timeoutFor("pm uninstall 'com.example.app'"))
        assertEquals(ShizukuShell.DEFAULT_TIMEOUT_MS, ShizukuShell.timeoutFor("pm list packages"))
        assertEquals(120_000L, ShizukuShell.INSTALL_TIMEOUT_MS)
        assertEquals(60_000L, ShizukuShell.UNINSTALL_TIMEOUT_MS)
        assertEquals("Shizuku command timed out after 120s", ShizukuShell.timeoutMessage(ShizukuShell.INSTALL_TIMEOUT_MS))
    }

    @Test
    fun thirdPartyActionPrefersInstallPackageThenFallsBackToView() {
        assertEquals(Intent.ACTION_INSTALL_PACKAGE, ThirdPartyInstall.actionFor(true, true))
        assertEquals(Intent.ACTION_INSTALL_PACKAGE, ThirdPartyInstall.actionFor(true, false))
        assertEquals(Intent.ACTION_VIEW, ThirdPartyInstall.actionFor(false, true))
        assertNull(ThirdPartyInstall.actionFor(false, false))
    }

    @Test
    fun thirdPartyFilterExcludesOwnAndSystemInstallers() {
        assertFalse(ThirdPartyInstaller.isThirdPartyCandidate("dev.bikram.obtainnext", "dev.bikram.obtainnext", false))
        assertFalse(ThirdPartyInstaller.isThirdPartyCandidate("com.android.packageinstaller", "dev.bikram.obtainnext", false))
        assertFalse(ThirdPartyInstaller.isThirdPartyCandidate("com.miui.packageinstaller", "dev.bikram.obtainnext", false))
        assertFalse(ThirdPartyInstaller.isThirdPartyCandidate("com.google.android.permissioncontroller", "dev.bikram.obtainnext", false))
        assertFalse(ThirdPartyInstaller.isThirdPartyCandidate("com.example.system", "dev.bikram.obtainnext", true))
        assertTrue(ThirdPartyInstaller.isThirdPartyCandidate("com.example.sai", "dev.bikram.obtainnext", false))
    }

    @Test
    fun thirdPartyRetainCopiesApkAndKeepsSource() {
        val dir = Files.createTempDirectory("obtainx-third-party").toFile()
        try {
            val source = File(dir, "app.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val target = ThirdPartyInstall.retain(source, File(dir, "retained"))
            assertTrue(target.exists())
            assertArrayEquals(byteArrayOf(1, 2, 3), target.readBytes())
            assertTrue(source.delete())
            assertTrue(target.exists())
            assertArrayEquals(byteArrayOf(1, 2, 3), target.readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun thirdPartyCleanupRemovesOnlyExpiredRetainedApks() {
        val dir = Files.createTempDirectory("obtainx-third-party-cleanup").toFile()
        try {
            val old = File(dir, "old.apk").apply { writeBytes(byteArrayOf(1)) }
            val recent = File(dir, "recent.apk").apply { writeBytes(byteArrayOf(2)) }
            val now = 10_000_000_000L
            old.setLastModified(now - ThirdPartyInstall.MAX_AGE_MS - 1_000)
            recent.setLastModified(now - 1_000)
            assertEquals(1, ThirdPartyInstall.cleanup(dir, now = now))
            assertFalse(old.exists())
            assertTrue(recent.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun thirdPartyCleanupKeepsCopyAtExactlyTwentyFourHours() {
        val dir = Files.createTempDirectory("obtainx-third-party-cleanup-boundary").toFile()
        try {
            val boundary = File(dir, "boundary.apk").apply { writeBytes(byteArrayOf(1)) }
            val expired = File(dir, "expired.apk").apply { writeBytes(byteArrayOf(2)) }
            val now = 10_000_000_000L
            boundary.setLastModified(now - ThirdPartyInstall.MAX_AGE_MS)
            expired.setLastModified(now - ThirdPartyInstall.MAX_AGE_MS - 1_000)
            assertEquals(1, ThirdPartyInstall.cleanup(dir, now = now))
            assertTrue(boundary.exists())
            assertFalse(expired.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun handedOffIsDistinctFromSuccess() {
        assertNotEquals(InstallEvent.Success("a", "1.2"), InstallEvent.HandedOff("a", "1.2"))
    }

    @Test
    fun shizukuAvailabilityRequiresRunningServiceAndGrant() {
        // Sui can serve the binder without the Shizuku manager app being installed.
        assertTrue(ShizukuStatus(installed = false, running = true, granted = true).available)
        assertFalse(ShizukuStatus(installed = true, running = false, granted = true).available)
        assertFalse(ShizukuStatus(installed = true, running = true, granted = false).available)
    }
}
