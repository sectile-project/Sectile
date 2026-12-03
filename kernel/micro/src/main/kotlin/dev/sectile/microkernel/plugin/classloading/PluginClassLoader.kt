package dev.sectile.microkernel.plugin.classloading

import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.microkernel.Microkernel
import dev.sectile.microkernel.plugin.scope.KernelPluginScope
import java.net.URL
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Isolated classloader for a single loaded plugin (or its short-lived `@Bootstrap` phase).
 *
 * Class lookup order:
 * 1. Classes already loaded by this classloader (`findLoadedClass`).
 * 2. Shared public API parent (`parentClassLoader` — JDK, Kotlin stdlib, and public API modules).
 * 3. Declared dependency plugins (`dependencyClassLoaders`) with cycle protection.
 * 4. This plugin's own staged JAR and resolved `@Bootstrap` libraries (`findClass`).
 *
 * Owns the plugin's [KernelPluginScope] directly via [scope] and [scopeLock] (kept separate from
 * `getClassLoadingLock` to avoid lock contention with parallel class loading), guaranteeing atomic
 * teardown and preventing scope resurrection once [close] begins.
 */
internal class PluginClassLoader(
    val id: PluginId,
    urls: Array<URL>,
    private val dependencyClassLoaders: Array<ClassLoader>,
    parentClassLoader: ClassLoader,
    private val stagedJarPath: Path? = null,
) : URLClassLoader(id.toString(), urls, parentClassLoader) {
    private val closed = AtomicBoolean(false)
    private val scopeLock = Any()

    @Volatile
    private var scope: KernelPluginScope? = null

    internal val isClosed: Boolean
        get() = closed.get()

    companion object {
        init {
            registerAsParallelCapable()
        }
    }

    internal fun currentScopeOrNull(): KernelPluginScope? = if (isClosed) null else scope

    internal fun getOrCreateScope(factory: () -> KernelPluginScope): KernelPluginScope {
        if (isClosed) {
            throw IllegalStateException("Attempted to acquire a plugin scope from closed plugin classloader: $id")
        }
        scope?.let { existing ->
            if (!isClosed) return existing
        }
        return synchronized(scopeLock) {
            if (isClosed) {
                throw IllegalStateException("Attempted to acquire a plugin scope from closed plugin classloader: $id")
            }
            scope ?: factory().also { scope = it }
        }
    }

    override fun close() {
        val currentScope = synchronized(scopeLock) {
            if (!closed.compareAndSet(false, true)) {
                return
            }
            scope.also { scope = null }
        }
        if (currentScope != null) {
            runCatching {
                currentScope.close()
            }.onFailure {
                Microkernel.instance.rootLogger.error("Failed to close scope for id: $id", it)
            }
        }
        super.close()
        runCatching { stagedJarPath?.let(Files::deleteIfExists) }
            .onFailure { Microkernel.instance.rootLogger.error("Failed to delete staged jar for id: $id", it) }
    }

    internal fun dependsOn(classLoader: ClassLoader): Boolean = classLoader in dependencyClassLoaders

    override fun loadClass(
        name: String,
        resolve: Boolean,
    ): Class<*> {
        synchronized(getClassLoadingLock(name)) {
            val alreadyLoaded = findLoadedClass(name)
            if (alreadyLoaded != null) {
                if (resolve) {
                    resolveClass(alreadyLoaded)
                }
                return alreadyLoaded
            }

            val fromPublicParent =
                try {
                    parent.loadClass(name)
                } catch (_: ClassNotFoundException) {
                    null
                }
            if (fromPublicParent != null) {
                if (resolve) {
                    resolveClass(fromPublicParent)
                }
                return fromPublicParent
            }

            val fromDependency = loadFromDependencies(name, visited = null)
            if (fromDependency != null) {
                if (resolve) {
                    resolveClass(fromDependency)
                }
                return fromDependency
            }

            val fromPlugin = findClass(name)
            if (resolve) {
                resolveClass(fromPlugin)
            }
            return fromPlugin
        }
    }

    private fun loadFromSelfOrDependencies(
        name: String,
        visited: MutableSet<ClassLoader>,
    ): Class<*>? {
        synchronized(getClassLoadingLock(name)) {
            findLoadedClass(name)?.let { return it }

            loadFromDependencies(name, visited)?.let { return it }

            return try {
                findClass(name)
            } catch (_: ClassNotFoundException) {
                null
            }
        }
    }

    private fun loadFromDependencies(
        name: String,
        visited: MutableSet<ClassLoader>?,
    ): Class<*>? {
        if (dependencyClassLoaders.isEmpty()) {
            return null
        }

        var seen = visited
        for (dependencyClassLoader in dependencyClassLoaders) {
            val fromDependency =
                if (dependencyClassLoader is PluginClassLoader) {
                    val currentVisited = seen ?: HashSet<ClassLoader>(4).also {
                        it.add(this)
                        seen = it
                    }
                    if (currentVisited.add(dependencyClassLoader)) {
                        dependencyClassLoader.loadFromSelfOrDependencies(name, currentVisited)
                    } else {
                        null
                    }
                } else {
                    try {
                        dependencyClassLoader.loadClass(name)
                    } catch (_: ClassNotFoundException) {
                        null
                    }
                }

            if (fromDependency != null) {
                return fromDependency
            }
        }

        return null
    }

    override fun toString(): String = "ID: " + id + " - " + super.toString()
}
