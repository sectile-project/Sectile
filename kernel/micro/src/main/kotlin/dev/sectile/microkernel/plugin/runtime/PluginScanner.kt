package dev.sectile.microkernel.plugin.runtime

import dev.sectile.kernel.logger.Logger
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.PluginMetadata
import dev.sectile.microkernel.plugin.manifest.PluginManifest
import dev.sectile.microkernel.plugin.manifest.readManifest
import java.io.File

/** Discovered plugin JAR paired with its parsed [PluginManifest]. */
internal class PluginCandidate(
    val jarFile: File,
    val manifest: PluginManifest,
) {
    val id: PluginId get() = manifest.metadata.id
    val metadata: PluginMetadata get() = manifest.metadata
}

/**
 * Scans [directory] for `.jar` plugin candidates matching [filter], reusing a single scratch
 * buffer across all manifest reads to avoid per-file allocations. Invalid JARs are logged as
 * errors and skipped; filtered-out plugins are logged at debug level.
 */
internal fun scanPlugins(
    directory: File,
    logger: Logger,
    filter: (PluginManifest) -> Boolean = { true },
): Array<PluginCandidate> {
    if (!directory.exists() || !directory.isDirectory) {
        return emptyArray()
    }

    val fileNames = directory.list()
    if (fileNames.isNullOrEmpty()) {
        return emptyArray()
    }

    val found = arrayOfNulls<PluginCandidate>(fileNames.size)
    var count = 0
    var buffer: ByteArray? = null

    for (fileName in fileNames) {
        if (!fileName.endsWith(".jar")) {
            continue
        }
        val jarFile = File(directory, fileName)
        if (!jarFile.isFile) {
            continue
        }
        if (buffer == null) {
            buffer = createBuffer()
        }
        try {
            val manifest = readManifest(jarFile, buffer)
            if (!filter(manifest)) {
                logger.debug("Skipping plugin ${manifest.metadata.id} ($fileName) by selection filter.")
                continue
            }
            found[count++] = PluginCandidate(jarFile, manifest)
        } catch (e: Exception) {
            logger.error("Error occurred while processing JAR file: $fileName", e)
        }
    }

    if (count == 0) return emptyArray()
    return Array(count) { found[it]!! }
}

internal fun scanPlugin(file: File, logger: Logger): PluginCandidate? {
    if (!file.isFile) return null
    return try {
        PluginCandidate(file, readManifest(file, createBuffer()))
    } catch (e: Exception) {
        logger.error("Error occurred while processing JAR file: ${file.name}", e)
        null
    }
}

private fun createBuffer(): ByteArray = ByteArray(4096)
