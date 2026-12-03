package dev.sectile.microkernel.plugin.manifest

import dev.sectile.kernel.plugin.exception.PluginDescriptorException
import dev.sectile.kernel.plugin.metadata.PluginDependency
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.PluginMetadata
import dev.sectile.kernel.plugin.metadata.version.Version
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

private const val MANIFEST_FILE = "manifest.properties"

class PluginManifest(
    val metadata: PluginMetadata,
    val mainClass: String,
    val bootstrapClass: String?,
)

fun readManifest(file: File, buffer: ByteArray): PluginManifest {
    ZipFile(file).use { zipFile ->
        val entry = zipFile.getEntry(MANIFEST_FILE)
            ?: throw PluginDescriptorException("Missing $MANIFEST_FILE in plugin jar '${zipFile.name}'.")

        return readManifest(zipFile.getInputStream(entry), buffer, zipFile.name)
    }
}

fun readManifest(inputStream: InputStream, buffer: ByteArray, sourceName: String): PluginManifest {
    inputStream.use { input ->
        val properties = parseProperties(input, buffer)
        return buildManifest(properties, sourceName)
    }
}

private fun buildManifest(properties: Map<String, String>, sourceName: String): PluginManifest {
    val id = requiredNoSpaces(properties, "id", sourceName)
    val version = requiredNoSpaces(properties, "version", sourceName)
    val mainClass = requiredNoSpaces(properties, "main", sourceName)

    val metadata = PluginMetadata(
        PluginId(id),
        Version.parse(version),
        properties["description"],
        parseAuthors(properties["authors"]),
        parseDependencies(properties["dependencies"], "required"),
        parseDependencies(properties["softDependencies"], "optional")
    )

    return PluginManifest(metadata, mainClass, properties["bootstrap"])
}

private fun requiredNoSpaces(properties: Map<String, String>, key: String, sourceName: String): String {
    val value = properties[key]
    if (value.isNullOrBlank()) {
        throw PluginDescriptorException("Missing required property '$key' in '$sourceName'.")
    }
    return value.replace(" ", "")
}

private fun parseAuthors(line: String?): Collection<String> {
    if (line.isNullOrBlank()) return emptyList()

    val authors = mutableListOf<String>()
    for (line in line.split(",")) {
        val name = line.trim()
        if (name.isBlank()) continue
        authors.add(name)
    }

    return authors
}

private fun parseDependencies(line: String?, kind: String): Collection<PluginDependency> {
    if (line.isNullOrBlank()) return emptyList()

    val cleanLine = line.replace(" ", "")
    val list = ArrayList<PluginDependency>(8)

    for (dependency in cleanLine.split(",")) {
        if (dependency.isEmpty()) continue

        val parts = dependency.split(':')
        if (parts.size != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
            throw PluginDescriptorException(
                "Invalid dependency '$dependency' in '$kind'. Expected PluginId:Version.",
            )
        }

        list.add(PluginDependency(PluginId(parts[0]), Version.parse(parts[1])))
    }

    return list
}
