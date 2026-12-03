package dev.sectile.microkernel.plugin.manifest

import dev.sectile.kernel.plugin.exception.PluginDescriptorException
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.version.Version
import org.junit.jupiter.api.Assertions.assertThrows
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals

class ManifestParserTest {

    @Test
    fun `read manifest`() {
        val properties =
            """
            main=dev.sectile.plugin.debug.DebugPlugin
            id=sectile-debug
            version=1.0.0-ALPHA
            bootstrap=dev.sectile.plugin.debug.DebugPluginBootstrap
            authors=First Name, Last name
            dependencies=core:1.0.0, db:2.1.0-BETA
            softDependencies=metrics:0.5.0
            """

        val manifest = readManifest(properties.byteInputStream(), ByteArray(properties.length), "example")

        assertEquals("dev.sectile.plugin.debug.DebugPlugin", manifest.mainClass)
        assertEquals(PluginId("sectile-debug"), manifest.metadata.id)
        assertEquals(Version.parse("1.0.0-ALPHA"), manifest.metadata.version)
        assertEquals("dev.sectile.plugin.debug.DebugPluginBootstrap", manifest.bootstrapClass)
        assertEquals(listOf("First Name", "Last name"), manifest.metadata.authors)
        assertEquals(2, manifest.metadata.requiredDependencies.size)
        assertEquals(1, manifest.metadata.optionalDependencies.size)
        val soft = manifest.metadata.optionalDependencies.first()
        assertEquals(PluginId("metrics"), soft.id)
    }

    @Test
    fun `rejects malformed dependency format`() {
        val properties =
            """
            main=com.example.Main
            id=test
            version=1.0.0
            dependencies=broken:1.0.0:extra
            """
        assertThrows(PluginDescriptorException::class.java) {
            readManifest(properties.byteInputStream(), ByteArray(properties.length), "bad-dep")
        }
    }

    @Test
    fun `crlf line endings comments and blanks are handled`() {
        val manifest = "# comment\r\n\r\n  id = my-plugin  \r\n! another comment\r\nversion=1.0.0\r\n"

        val properties = parseProperties(ByteArrayInputStream(manifest.toByteArray()), ByteArray(manifest.length))

        assertEquals(2, properties.size)
        assertEquals("my-plugin", properties["id"])
        assertEquals("1.0.0", properties["version"])
    }

    @Test
    fun `a line without a separator is rejected`() {
        val manifest = "id=my-plugin\nbroken-line\n"

        assertThrows(IllegalArgumentException::class.java) {
            parseProperties(manifest.byteInputStream(), ByteArray(manifest.length))
        }
    }
}
