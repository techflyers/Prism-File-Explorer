package com.techflyers.compose.file.explorer.screen.main.tab.files.misc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserlandPathResolverTest {

    private val sandbox = "/data/user/0/com.techflyers.compose.file.explorer/local/sandbox"

    @Test
    fun resolvesAbsoluteSymlinkInsideSandboxAgainstSandboxRoot() {
        val resolved = UserlandPathResolver.resolveSymlinkTarget(
            linkPath = "$sandbox/etc/localtime",
            rawTarget = "/usr/share/zoneinfo/UTC",
            sandboxRoot = sandbox
        )
        assertEquals("$sandbox/usr/share/zoneinfo/UTC", resolved)
    }

    @Test
    fun leavesHostAbsoluteSymlinkUntouchedOutsideSandbox() {
        val resolved = UserlandPathResolver.resolveSymlinkTarget(
            linkPath = "/data/local/tmp/link",
            rawTarget = "/etc/hosts",
            sandboxRoot = sandbox
        )
        assertEquals("/etc/hosts", resolved)
    }

    @Test
    fun resolvesRelativeSymlinkAgainstParentDirectory() {
        val resolved = UserlandPathResolver.resolveSymlinkTarget(
            linkPath = "$sandbox/usr/bin/python",
            rawTarget = "../bin/python3",
            sandboxRoot = sandbox
        )
        assertEquals("$sandbox/usr/bin/python3", resolved)
    }

    @Test
    fun detectsBothLink2SymlinkPrefixes() {
        assertTrue(UserlandPathResolver.isLink2SymlinkArtifact(".l2s.foo0001.0002"))
        assertTrue(UserlandPathResolver.isLink2SymlinkArtifact(".proot.l2s.foo0001"))
        assertFalse(UserlandPathResolver.isLink2SymlinkArtifact("normal.txt"))
        assertTrue(UserlandPathResolver.pointsToLink2SymlinkBacking("/home/.l2s.bar0001.0002"))
        assertFalse(UserlandPathResolver.pointsToLink2SymlinkBacking("/usr/bin/bash"))
    }
}
