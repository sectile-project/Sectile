package dev.sectile.microkernel.plugin.manifest

import java.util.zip.ZipFile

fun interface PluginManifestReader {
    fun read(zipFile: ZipFile, buffer: ByteArray): PluginManifest
}
