package dev.sectile.microkernel.plugin.runtime

import dev.sectile.kernel.logger.Logger
import dev.sectile.kernel.plugin.exception.PluginLoadException
import dev.sectile.kernel.plugin.metadata.library.LibrariesRequest
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.lifecycle.spi.PluginBoostrap
import dev.sectile.kernel.plugin.lifecycle.spi.PluginLifecycle
import dev.sectile.microkernel.plugin.classloading.PluginClassLoader
import dev.sectile.microkernel.plugin.library.PluginLibraryResolver
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Result of instantiating a plugin's runtime [PluginClassLoader] and [PluginLifecycle]. */
internal data class LoadedPlugin(
    val classLoader: PluginClassLoader,
    val lifecycle: PluginLifecycle,
)

/**
 * Executes [block] with [classLoader] bound as the current thread's context classloader (`TCCL`),
 * always restoring the previous `TCCL` in `finally` so shared threads never retain plugin loaders.
 */
internal inline fun <T> withPluginClassLoader(
    classLoader: ClassLoader,
    block: () -> T,
): T {
    val thread = Thread.currentThread()
    val previous = thread.contextClassLoader
    thread.contextClassLoader = classLoader
    return try {
        block()
    } finally {
        thread.contextClassLoader = previous
    }
}

/**
 * Copies [jarFile] into a temporary staged JAR so the original file in `/plugins/` remains unlocked
 * on Windows and can be overwritten before `/plugins reload`.
 */
internal fun stageJar(jarFile: File, id: PluginId): Path {
    val staged = Files.createTempFile("sectile-plugin-${id.value}-", ".jar")
    Files.copy(jarFile.toPath(), staged, StandardCopyOption.REPLACE_EXISTING)
    return staged
}

/**
 * Instantiates [entry]'s runtime [PluginClassLoader] and [PluginLifecycle]:
 * 1. If `bootstrapClass` is declared, runs `@Bootstrap` inside a short-lived temporary classloader
 *    and resolves Maven libraries via [libraryResolver] before closing that bootstrap loader.
 * 2. Stages the plugin JAR, mounts resolved library URLs and [dependencyLoaders], and constructs
 *    the main [PluginLifecycle] instance with its classloader bound as `TCCL`.
 */
internal fun instantiatePlugin(
    entry: PluginEntry,
    dependencyLoaders: Array<ClassLoader>,
    parentClassLoader: ClassLoader,
    libraryResolver: PluginLibraryResolver,
    logger: Logger,
): LoadedPlugin {
    val manifest = entry.candidate.manifest
    val libraryUrls: List<URL> =
        if (manifest.bootstrapClass == null) {
            emptyList()
        } else {
            val librariesRequest = LibrariesRequest()
            runBootstrap(entry, manifest.bootstrapClass, dependencyLoaders, parentClassLoader, librariesRequest, logger)
            try {
                libraryResolver.resolve(librariesRequest)
            } catch (error: Throwable) {
                throw PluginLoadException("Could not resolve libraries for plugin ${entry.id}.", error)
            }
        }

    val stagedJar = stageJar(entry.candidate.jarFile, entry.id)
    val runtimeClassLoader =
        try {
            val pluginUrl = stagedJar.toUri().toURL()
            val urls = if (libraryUrls.isEmpty()) {
                arrayOf(pluginUrl)
            } else {
                Array(libraryUrls.size + 1) { index ->
                    if (index == 0) pluginUrl else libraryUrls[index - 1]
                }
            }

            PluginClassLoader(
                id = entry.id,
                urls = urls,
                dependencyClassLoaders = dependencyLoaders,
                parentClassLoader = parentClassLoader,
                stagedJarPath = stagedJar,
            )
        } catch (error: Throwable) {
            runCatching { Files.deleteIfExists(stagedJar) }
            throw PluginLoadException("Could not prepare classloader for plugin ${entry.id}.", error)
        }

    return try {
        val lifecycle = withPluginClassLoader(runtimeClassLoader) {
            instantiateType(runtimeClassLoader, manifest.mainClass, PluginLifecycle::class.java)
        }
        LoadedPlugin(runtimeClassLoader, lifecycle)
    } catch (error: Throwable) {
        runCatching { runtimeClassLoader.close() }
            .onFailure { logger.error("Could not close runtime classloader for plugin ${entry.id}.", it) }
        throw PluginLoadException("Could not create lifecycle for plugin ${entry.id}.", error)
    }
}

/**
 * Detaches and closes [entry]'s [PluginClassLoader] (which atomically closes its `PluginScope`,
 * releases URL handles, and deletes its staged JAR).
 */
internal fun releasePlugin(entry: PluginEntry, logger: Logger) {
    val classLoader = synchronized(entry) {
        val loader = entry.classLoader
        entry.lifecycle = null
        entry.classLoader = null
        loader
    } ?: return

    runCatching {
        classLoader.close()
    }.onFailure { error ->
        logger.error("Could not close classloader for plugin ${entry.id}.", error)
    }
}

private fun runBootstrap(
    entry: PluginEntry,
    bootstrapClassName: String,
    dependencyLoaders: Array<ClassLoader>,
    parentClassLoader: ClassLoader,
    librariesRequest: LibrariesRequest,
    logger: Logger,
) {
    val stagedJar = stageJar(entry.candidate.jarFile, entry.id)
    val bootstrapClassLoader =
        try {
            PluginClassLoader(
                id = entry.id,
                urls = arrayOf(stagedJar.toUri().toURL()),
                dependencyClassLoaders = dependencyLoaders,
                parentClassLoader = parentClassLoader,
                stagedJarPath = stagedJar,
            )
        } catch (error: Throwable) {
            runCatching { Files.deleteIfExists(stagedJar) }
            throw PluginLoadException("Could not prepare bootstrap classloader for plugin ${entry.id}.", error)
        }

    try {
        withPluginClassLoader(bootstrapClassLoader) {
            val bootstrap = instantiateType(bootstrapClassLoader, bootstrapClassName, PluginBoostrap::class.java)
            bootstrap.boot(librariesRequest)
        }
    } catch (error: Throwable) {
        throw PluginLoadException("Could not run bootstrap for plugin ${entry.id}.", error)
    } finally {
        runCatching { bootstrapClassLoader.close() }
            .onFailure { logger.error("Could not close bootstrap classloader for plugin ${entry.id}.", it) }
    }
}

private fun <T : Any> instantiateType(
    classLoader: ClassLoader,
    className: String,
    expectedType: Class<T>,
): T {
    val clazz = Class.forName(className, true, classLoader).asSubclass(expectedType)
    val constructor = clazz.getDeclaredConstructor()
    constructor.isAccessible = true
    return constructor.newInstance()
}
