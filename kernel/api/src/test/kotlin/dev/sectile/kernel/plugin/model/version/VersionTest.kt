package dev.sectile.kernel.plugin.model.version

import dev.sectile.kernel.plugin.metadata.version.ReleaseChannel
import dev.sectile.kernel.plugin.metadata.version.Version
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails

class VersionTest {

    @Test
    fun testParseValid() {
        val v = Version.parse("1.2.3")
        assertEquals(1, v.major)
        assertEquals(2, v.minor)
        assertEquals(3, v.patch)
        assertEquals(ReleaseChannel.STABLE, v.releaseChannel)
    }

    @Test
    fun testParseWithChannel() {
        val v = Version.parse("1.0.0-ALPHA")
        assertEquals(1, v.major)
        assertEquals(0, v.minor)
        assertEquals(0, v.patch)
        assertEquals(ReleaseChannel.ALPHA, v.releaseChannel)
    }

    @Test
    fun testParseWithDifferentChannels() {
        assertEquals(ReleaseChannel.BETA, Version.parse("2.1.0-BETA").releaseChannel)
        assertEquals(ReleaseChannel.RC, Version.parse("0.5.1-RC").releaseChannel)
        assertEquals(ReleaseChannel.PRE_RELEASE, Version.parse("3.0.0-PRE_RELEASE").releaseChannel)
    }

    @Test
    fun testParseInvalid() {
        assertFails { Version.parse("invalid") }
        assertFails { Version.parse("1.2") }
        assertFails { Version.parse("1.2.3.4") }
        assertFails { Version.parse("a.b.c") }
        assertFails { Version.parse("") }
    }

    @Test
    fun testInitValidation() {
        assertFails { Version(-1, 0, 0) }
        assertFails { Version(0, -1, 0) }
        assertFails { Version(0, 0, -1) }
    }

    @Test
    fun testToString() {
        assertEquals("1.0.0", Version(1, 0, 0).toString())
        assertEquals("1.0.0-ALPHA", Version(1, 0, 0, ReleaseChannel.ALPHA).toString())
        assertEquals("2.3.4-BETA", Version(2, 3, 4, ReleaseChannel.BETA).toString())
        assertEquals("0.1.0-RC", Version(0, 1, 0, ReleaseChannel.RC).toString())
        assertEquals("1.2.3-PRE_RELEASE", Version(1, 2, 3, ReleaseChannel.PRE_RELEASE).toString())
    }
}
