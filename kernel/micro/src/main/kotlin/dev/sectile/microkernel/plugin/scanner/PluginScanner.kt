package dev.sectile.microkernel.plugin.scanner

import dev.sectile.kernel.logger.Logger
import dev.sectile.microkernel.plugin.manifest.PluginManifestReader
import java.io.File
import java.util.zip.ZipFile

private const val MAX_MANIFEST_SIZE = 1024

internal class PluginScanner(
    private val manifestReader: PluginManifestReader,
    private val logger: Logger,
) {
    fun scan(directory: File): List<PluginCandidate> {
        if (!directory.exists() || !directory.isDirectory) {
            return emptyList()
        }

        val listFiles = directory.listFiles() ?: return emptyList()
        val candidates = mutableListOf<PluginCandidate>()
        var buffer: ByteArray? = null

        for (file in listFiles) {
            if (!file.path.endsWith(".jar") || !file.isFile) {
                continue
            }

            if (buffer == null) {
                buffer = ByteArray(MAX_MANIFEST_SIZE)
            }

            try {
                candidates.add(scanFile(file, buffer))
            } catch (e: Exception) {
                logger.error("Error scanning the file ${file.name}", e)
            }
        }

        return candidates
    }

    fun scanFile(file: File, buffer: ByteArray? = null): PluginCandidate = ZipFile(file).use { zipFile ->
        PluginCandidate(file, manifestReader.read(zipFile, buffer ?: ByteArray(MAX_MANIFEST_SIZE)))
    }
}
