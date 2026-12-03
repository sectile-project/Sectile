package dev.sectile.microkernel.plugin.runtime

import dev.sectile.kernel.plugin.lifecycle.PluginState
import dev.sectile.kernel.plugin.lifecycle.failure.PluginFailure
import dev.sectile.kernel.plugin.lifecycle.spi.PluginLifecycle
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.PluginMetadata
import dev.sectile.kernel.plugin.query.PluginSnapshot
import dev.sectile.microkernel.plugin.classloading.PluginClassLoader

/**
 * Mutable runtime record for a discovered plugin in [PluginRuntime].
 *
 * State transitions synchronize on the [PluginEntry] monitor while [state], [failure],
 * [lifecycle], and [classLoader] remain `@Volatile` for lock-free snapshot reads.
 */
internal class PluginEntry(
    @Volatile
    var candidate: PluginCandidate,
    initialState: PluginState,
) {
    val id: PluginId
        get() = candidate.id

    val metadata: PluginMetadata
        get() = candidate.manifest.metadata

    @Volatile
    var state: PluginState = initialState

    @Volatile
    var failure: PluginFailure? = null

    @Volatile
    var lifecycle: PluginLifecycle? = null

    @Volatile
    var classLoader: PluginClassLoader? = null

    val isActive: Boolean
        get() = state == PluginState.ENABLED || state == PluginState.LOADED

    val isLoadable: Boolean
        get() = state == PluginState.WAITING_FOR_DEPENDENCIES ||
            state == PluginState.DISABLED ||
            state == PluginState.FAILED

    fun snapshot(): PluginSnapshot = PluginSnapshot(state, failure, metadata, candidate.manifest.mainClass)

    override fun toString(): String = id.toString()
}
