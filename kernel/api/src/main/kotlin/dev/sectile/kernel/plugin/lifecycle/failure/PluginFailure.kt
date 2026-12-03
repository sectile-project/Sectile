package dev.sectile.kernel.plugin.lifecycle.failure

import dev.sectile.kernel.plugin.lifecycle.PluginState
import java.time.Instant

data class PluginFailure(
    val state: PluginState,
    val exception: PluginExceptionDetails? = null,
    val timestamp: Instant = Instant.now(),
)
