package dev.sectile.microkernel.plugin.scope

import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.scope.PluginScope
import dev.sectile.kernel.plugin.scope.PluginScopeFactory
import dev.sectile.kernel.plugin.scope.provider.DependencyProvider
import dev.sectile.microkernel.plugin.classloading.PluginClassLoader
import java.util.Arrays
import java.util.concurrent.CopyOnWriteArrayList

object KernelPluginScopeFactory : PluginScopeFactory {
    private val defaultDependencyProviders = CopyOnWriteArrayList<() -> DependencyProvider<*>>()

    fun registerDefaultProvider(factory: () -> DependencyProvider<*>) {
        defaultDependencyProviders.add(factory)
    }

    fun registerDefaultProviders(vararg providers: () -> DependencyProvider<*>) {
        defaultDependencyProviders.addAll(Arrays.asList(*providers))
    }

    override fun acquire(): PluginScope {
        val classLoader = Thread.currentThread().contextClassLoader
        if (classLoader !is PluginClassLoader) {
            throw IllegalStateException("Attempted to acquire a plugin scope from a non-plugin thread/context")
        }
        return acquire(classLoader)
    }

    override fun acquire(owner: Any): PluginScope {
        return acquireOrNull(owner) ?: acquire()
    }

    override fun acquireOrNull(owner: Any): PluginScope? {
        val ownerLoader = owner.javaClass.classLoader
        if (ownerLoader is PluginClassLoader) {
            return getScopeFrom(ownerLoader)
        }

        val classLoader = Thread.currentThread().contextClassLoader
        if (classLoader is PluginClassLoader) {
            return getScopeFrom(classLoader)
        }
        return null
    }

    override fun acquire(classLoader: ClassLoader): PluginScope {
        if (classLoader !is PluginClassLoader) {
            throw IllegalStateException("Attempted to acquire a plugin scope from non-plugin classloader: $classLoader")
        }
        return getScopeFrom(classLoader)
    }

    private fun getScopeFrom(classLoader: PluginClassLoader): KernelPluginScope =
        classLoader.getOrCreateScope { create(classLoader.id) }

    private fun create(pluginId: PluginId? = null): KernelPluginScope {
        val scope = KernelPluginScope(pluginId)
        defaultDependencyProviders.forEach { factory -> scope.put(factory()) }
        return scope
    }
}
