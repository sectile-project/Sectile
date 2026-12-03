package dev.sectile.kernel.plugin.query

import dev.sectile.kernel.plugin.metadata.PluginMetadata
import dev.sectile.kernel.plugin.lifecycle.failure.PluginFailure
import dev.sectile.kernel.plugin.lifecycle.PluginState

data class PluginSnapshot(
    val state: PluginState,
    val failure: PluginFailure? = null,
    val metadata: PluginMetadata,
    val mainClass: String,
)
