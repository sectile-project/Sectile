package dev.sectile.microkernel.plugin.runtime

import dev.sectile.kernel.event.EventBus
import dev.sectile.kernel.logger.Logger
import dev.sectile.kernel.plugin.lifecycle.PluginState
import dev.sectile.kernel.plugin.lifecycle.event.PluginDisabledEvent
import dev.sectile.kernel.plugin.lifecycle.event.PluginEnabledEvent
import dev.sectile.kernel.plugin.lifecycle.event.PluginFailedEvent
import dev.sectile.kernel.plugin.lifecycle.event.PluginLoadedEvent
import dev.sectile.microkernel.logger.plugin.LoggerDependencyProvider

/**
 * Coordinates internal kernel reactions and public [EventBus] notifications for plugin lifecycle
 * transitions without coupling [PluginRuntime] to logging or events.
 */
internal fun handlePluginTransition(
    entry: PluginEntry,
    state: PluginState,
    eventBus: EventBus,
) {
    // Flush and detach startup logger buffer before notifying external listeners.
    if (state == PluginState.ENABLED || state == PluginState.FAILED || state == PluginState.DISABLED) {
        flushPluginStartupLogger(entry)
    }

    val event = when (state) {
        PluginState.LOADED -> PluginLoadedEvent(entry.metadata)
        PluginState.ENABLED -> PluginEnabledEvent(entry.metadata)
        PluginState.DISABLED -> PluginDisabledEvent(entry.metadata)
        PluginState.FAILED -> entry.failure?.let { PluginFailedEvent(entry.metadata, it) }
        else -> null
    } ?: return

    eventBus.publish(event)
}

private fun flushPluginStartupLogger(entry: PluginEntry) {
    val scope = entry.classLoader?.currentScopeOrNull() ?: return
    val provider = scope.getProvider(Logger::class.java) as? LoggerDependencyProvider ?: return
    provider.flushIfBuffered()
}
