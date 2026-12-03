package dev.sectile.kernel.plugin.lifecycle.event

import dev.sectile.kernel.plugin.lifecycle.PluginState
import dev.sectile.kernel.plugin.lifecycle.failure.PluginFailure
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.PluginMetadata

/**
 * Base event published on the [dev.sectile.kernel.event.EventBus] when a plugin reaches a
 * lifecycle state.
 */
sealed interface PluginLifecycleEvent {
    val id: PluginId
    val metadata: PluginMetadata
    val state: PluginState
}

/** Published after a plugin's classloader is instantiated and `onLoad()` succeeds. */
data class PluginLoadedEvent(
    override val metadata: PluginMetadata,
) : PluginLifecycleEvent {
    override val id: PluginId get() = metadata.id
    override val state: PluginState get() = PluginState.LOADED
}

/** Published after a plugin's `onEnable()` succeeds. */
data class PluginEnabledEvent(
    override val metadata: PluginMetadata,
) : PluginLifecycleEvent {
    override val id: PluginId get() = metadata.id
    override val state: PluginState get() = PluginState.ENABLED
}

/** Published after a plugin is disabled and its resources are released. */
data class PluginDisabledEvent(
    override val metadata: PluginMetadata,
) : PluginLifecycleEvent {
    override val id: PluginId get() = metadata.id
    override val state: PluginState get() = PluginState.DISABLED
}

/** Published when a plugin fails during loading or enabling. */
data class PluginFailedEvent(
    override val metadata: PluginMetadata,
    val failure: PluginFailure,
) : PluginLifecycleEvent {
    override val id: PluginId get() = metadata.id
    override val state: PluginState get() = PluginState.FAILED
}
