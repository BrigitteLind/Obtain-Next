package dev.bikram.obtainnext

import dev.bikram.obtainnext.data.RootCommand
import dev.bikram.obtainnext.data.RootResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootInstallerTest {

    @Test
    fun shellQuoteEscapesSingleQuotes() {
        assertEquals("'/data/app/base.apk'", RootCommand.shellQuote("/data/app/base.apk"))
        assertEquals("'it'\\''s'", RootCommand.shellQuote("it's"))
        assertEquals("''", RootCommand.shellQuote(""))
        assertEquals("'a; rm -rf /'", RootCommand.shellQuote("a; rm -rf /"))
    }

    @Test
    fun installAndUninstallCommands() {
        assertEquals("pm install -r -d '/tmp/app.apk'", RootCommand.installCommand("/tmp/app.apk"))
        assertEquals("pm uninstall 'dev.bikram.obtainnext'", RootCommand.uninstallCommand("dev.bikram.obtainnext"))
        assertEquals("pm uninstall 'a'\\''b'", RootCommand.uninstallCommand("a'b"))
    }

    @Test
    fun rootIdDetection() {
        assertTrue(
            RootCommand.isRootIdOutput(
                "uid=0(root) gid=0(root) groups=0(root) context=u:r:su:s0",
            ),
        )
        assertTrue(RootCommand.isRootIdOutput("uid=0"))
        assertFalse(RootCommand.isRootIdOutput("uid=2000(shell) gid=2000(shell) groups=2000(shell)"))
        assertFalse(RootCommand.isRootIdOutput(""))
    }

    @Test
    fun suFailureDetection() {
        assertTrue(RootCommand.isSuFailure("su: permission denied"))
        assertTrue(RootCommand.isSuFailure("/system/bin/sh: su: not found"))
        assertTrue(RootCommand.isSuFailure("Access denied"))
        assertFalse(RootCommand.isSuFailure("Failure [INSTALL_FAILED_VERSION_DOWNGRADE]"))
    }

    @Test
    fun parseResult() {
        assertEquals(RootResult.Success, RootCommand.parseResult("Success\n", 0))
        assertEquals(RootResult.Success, RootCommand.parseResult("Success", 0))
        assertEquals(RootResult.Unavailable, RootCommand.parseResult("su: permission denied", 1))
        assertEquals(
            RootResult.Failed("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]"),
            RootCommand.parseResult("\nFailure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]\n", 1),
        )
        assertEquals(RootResult.Failed("exit code 1"), RootCommand.parseResult("", 1))
        assertEquals(
            RootResult.Failed("Exception occurred while executing 'install':"),
            RootCommand.parseResult(
                "Exception occurred while executing 'install':\njava.lang.SecurityException",
                255,
            ),
        )
    }
}
