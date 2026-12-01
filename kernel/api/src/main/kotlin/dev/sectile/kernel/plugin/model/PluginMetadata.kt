package dev.sectile.kernel.plugin.model

import dev.sectile.kernel.plugin.model.dependency.DependencyKind
import dev.sectile.kernel.plugin.model.dependency.PluginDependency
import dev.sectile.kernel.plugin.model.version.Version

data class PluginMetadata(
    val id: PluginId,
    val version: Version,
    val description: String? = null,
    val authors: Collection<String>,
    val dependencies: Collection<PluginDependency>,
) {
    val requiredDependencies: Set<PluginDependency>
        get() = dependencies.filterTo(linkedSetOf()) { it.kind == DependencyKind.REQUIRED }

    val optionalDependencies: Set<PluginDependency>
        get() = dependencies.filterTo(linkedSetOf()) { it.kind == DependencyKind.OPTIONAL }
}
