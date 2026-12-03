package dev.sectile.kernel.plugin.lifecycle

import dev.sectile.kernel.plugin.exception.PluginDependencyException
import dev.sectile.kernel.plugin.exception.PluginDescriptorException
import dev.sectile.kernel.plugin.exception.PluginLifecycleExecutionException
import dev.sectile.kernel.plugin.exception.PluginNotFoundException
import dev.sectile.kernel.plugin.exception.PluginOperationInProgressException
import dev.sectile.kernel.plugin.exception.PluginTransitionNotAllowedException
import dev.sectile.kernel.plugin.metadata.PluginId

/**
 * Runtime controller for transitioning plugins through their lifecycle states.
 */
interface PluginLifecycleControl {

    /**
     * Instantiates and loads the plugin identified by [id], loading any required or present
     * optional dependencies first.
     */
    @Throws(
        PluginNotFoundException::class,
        PluginDependencyException::class,
        PluginTransitionNotAllowedException::class,
        PluginOperationInProgressException::class,
        PluginLifecycleExecutionException::class,
    )
    fun load(id: PluginId)

    /**
     * Enables the plugin identified by [id], loading it and enabling its dependencies first
     * if necessary.
     */
    @Throws(
        PluginNotFoundException::class,
        PluginDependencyException::class,
        PluginTransitionNotAllowedException::class,
        PluginOperationInProgressException::class,
        PluginLifecycleExecutionException::class,
    )
    fun enable(id: PluginId)

    /**
     * Disables the plugin identified by [id] together with any active dependents in
     * reverse-dependency order, tearing down each plugin's scope and classloader.
     */
    @Throws(
        PluginNotFoundException::class,
        PluginOperationInProgressException::class,
    )
    fun disable(id: PluginId)

    /**
     * Hot-reloads the plugin identified by [id] from disk, cascading disable/re-enable across
     * any dependents that were active beforehand.
     */
    @Throws(
        PluginNotFoundException::class,
        PluginDescriptorException::class,
        PluginDependencyException::class,
        PluginTransitionNotAllowedException::class,
        PluginOperationInProgressException::class,
        PluginLifecycleExecutionException::class,
    )
    fun reload(id: PluginId)

    /**
     * Re-scans the plugins directory, disables existing plugins in reverse topological order,
     * reconciles additions/removals, and restarts selected plugins.
     */
    @Throws(
        PluginDependencyException::class,
        PluginOperationInProgressException::class,
    )
    fun reloadAll()
}
