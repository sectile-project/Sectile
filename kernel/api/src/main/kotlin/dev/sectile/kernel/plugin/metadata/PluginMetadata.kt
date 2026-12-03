package dev.sectile.kernel.plugin.metadata

import dev.sectile.kernel.plugin.metadata.version.Version

class PluginMetadata(
    val id: PluginId,
    val version: Version,
    val description: String? = null,
    val authors: Collection<String>,
    val requiredDependencies: Collection<PluginDependency>,
    val optionalDependencies: Collection<PluginDependency>,
)

class PluginDependency(
    val id: PluginId,
    val version: Version,
)
