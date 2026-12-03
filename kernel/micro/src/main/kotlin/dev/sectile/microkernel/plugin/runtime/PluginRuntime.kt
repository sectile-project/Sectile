package dev.sectile.microkernel.plugin.runtime

import dev.sectile.kernel.logger.Logger
import dev.sectile.kernel.plugin.lifecycle.PluginLifecycleControl
import dev.sectile.kernel.plugin.exception.PluginDependencyException
import dev.sectile.kernel.plugin.exception.PluginDescriptorException
import dev.sectile.kernel.plugin.exception.PluginLifecycleExecutionException
import dev.sectile.kernel.plugin.exception.PluginLoadException
import dev.sectile.kernel.plugin.exception.PluginNotFoundException
import dev.sectile.kernel.plugin.exception.PluginOperationInProgressException
import dev.sectile.kernel.plugin.exception.PluginTransitionNotAllowedException
import dev.sectile.kernel.plugin.metadata.PluginDependency
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.lifecycle.failure.PluginExceptionDetails
import dev.sectile.kernel.plugin.lifecycle.failure.PluginFailure
import dev.sectile.kernel.plugin.lifecycle.PluginState
import dev.sectile.kernel.plugin.lifecycle.spi.PluginLifecycle
import dev.sectile.microkernel.config.KernelPluginConfig
import dev.sectile.microkernel.plugin.classloading.PluginClassLoader
import dev.sectile.microkernel.plugin.library.PluginLibraryResolver
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Responsibilities:
 * - [install] & [startAll]: discovers JARs, applies whitelist/blacklist selection, validates the
 *   dependency graph via [buildPluginPlan], and boots independent components either sequentially
 *   or in parallel on virtual threads.
 * - [load] / [enable] / [disable] / [reload] / [reloadAll] / [shutdown]: enforces lifecycle state
 *   transitions (`WAITING_FOR_DEPENDENCIES -> LOADING -> LOADED -> ENABLING -> ENABLED ->
 *   DISABLING -> DISABLED`) and cascading disable/reload using [collectCascadeOrder].
 *
 * Locking discipline: [reloadLock] serializes coarse-grained `reload`, `reloadAll`, and `shutdown`
 * operations, while individual state changes synchronize per [PluginEntry].
 */
internal class PluginRuntime(
    private val config: KernelPluginConfig,
    private val libraryResolver: PluginLibraryResolver,
    private val parentClassLoader: ClassLoader,
    private val logger: Logger,
    private val entries: ConcurrentHashMap<PluginId, PluginEntry>,
    private val onTransition: (PluginEntry, PluginState) -> Unit = { _, _ -> },
) : PluginLifecycleControl {

    private val reloadLock = Any()

    fun install(directory: File): PluginPlan {
        val plan = scanAndPlan(directory)
        if (plan.candidates.isEmpty()) {
            logger.info("No plugin jars found in ${directory.absolutePath}.")
            return plan
        }

        registerEntries(plan.candidates)
        return plan
    }

    fun startAll(plan: PluginPlan) {
        if (plan.order.isEmpty()) return

        if (!config.loading.parallel || plan.components.size <= 1) {
            startOrder(plan.candidates, plan.order)
            return
        }

        // Run parallel plugin groups asynchronously on virtual threads without blocking server boot.
        Thread.ofVirtual().name("sectile-plugin-starter").start {
            val executor = Executors.newVirtualThreadPerTaskExecutor()
            val timeoutMs = config.loading.timeOut.inWholeMilliseconds
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)

            try {
                val futures = Array<Future<*>>(plan.components.size) { compIdx ->
                    val component = plan.components[compIdx]
                    executor.submit { startOrder(plan.candidates, component) }
                }

                for (future in futures) {
                    val remaining = deadline - System.nanoTime()
                    if (remaining <= 0L) {
                        logger.warn("Plugin startup exceeded ${timeoutMs}ms timeout.")
                        break
                    }
                    try {
                        future.get(remaining, TimeUnit.NANOSECONDS)
                    } catch (_: TimeoutException) {
                        logger.warn("Plugin startup group exceeded ${timeoutMs}ms timeout.")
                    } catch (error: ExecutionException) {
                        logger.error("Plugin startup group failed.", error.cause ?: error)
                    } catch (error: Exception) {
                        logger.error("Plugin startup group failed.", error)
                    }
                }
            } finally {
                executor.shutdown()
            }
        }
    }

    private fun startOrder(candidates: Array<PluginCandidate>, indices: IntArray) {
        for (i in indices.indices) {
            val id = candidates[indices[i]].id
            try {
                load(id)
                enable(id)
            } catch (error: Throwable) {
                logger.error("Plugin $id could not be started.", error)
            }
        }
    }

    override fun load(id: PluginId) {
        loadWithDependencies(id, HashSet(4))
    }

    override fun enable(id: PluginId) {
        if (requireEntry(id).isLoadable) {
            load(id)
        }
        enableWithDependencies(id, HashSet(4))
    }

    override fun disable(id: PluginId) {
        val target = requireEntry(id)
        for (entry in resolveCascadeEntries(target)) {
            if (entry.isActive) {
                disableSingle(entry)
            }
        }
    }

    override fun reload(id: PluginId) {
        synchronized(reloadLock) {
            val entry = requireEntry(id)
            val refreshed = scanPlugin(entry.candidate.jarFile, logger)
                ?: throw PluginDescriptorException("Failed to reload manifest for $id.")

            val cascade = resolveCascadeEntries(entry)
            val priorStates = Array(cascade.size) { cascade[it].state }

            for (target in cascade) {
                if (target.isActive) {
                    disableSingle(target)
                }
            }

            synchronized(entry) {
                entry.candidate = refreshed
            }

            // Re-validate active graph with the updated manifest before loading.
            buildPluginPlan(allCandidates())

            // Re-enable in reverse cascade order (`id` first, dependents after).
            val targetPrior = priorStates[priorStates.lastIndex]
            if (targetPrior == PluginState.ENABLED || targetPrior == PluginState.DISABLED || targetPrior == PluginState.FAILED) {
                load(id)
                enable(id)
            } else {
                load(id)
            }

            for (i in (cascade.size - 2) downTo 0) {
                val depEntry = cascade[i]
                when (priorStates[i]) {
                    PluginState.ENABLED -> {
                        load(depEntry.id)
                        enable(depEntry.id)
                    }

                    PluginState.LOADED -> load(depEntry.id)

                    else -> Unit
                }
            }
        }
    }

    override fun reloadAll() {
        synchronized(reloadLock) {
            // Scan and validate the new graph before shutting down active plugins.
            val plan = scanAndPlan(config.paths.plugins.toFile())
            shutdown()
            entries.clear()
            registerEntries(plan.candidates)
            startOrder(plan.candidates, plan.order)
        }
    }

    fun shutdown() {
        synchronized(reloadLock) {
            val active = allCandidates()
            val shutdownOrder = runCatching {
                val plan = buildPluginPlan(active)
                Array(plan.order.size) { idx ->
                    val candidate = plan.candidates[plan.order[plan.order.lastIndex - idx]]
                    entries[candidate.id]
                }
            }.getOrElse {
                entries.values.toTypedArray()
            }

            for (entry in shutdownOrder) {
                if (entry != null && entry.isActive) {
                    runCatching { disableSingle(entry) }
                        .onFailure { logger.error("Failed to shutdown plugin ${entry.id}.", it) }
                }
            }
        }
    }

    private fun loadWithDependencies(id: PluginId, visiting: MutableSet<PluginId>) {
        val entry = requireEntry(id)
        if (!visiting.add(id)) {
            throw PluginDependencyException("Cyclic plugin dependency detected at $id.")
        }
        try {
            if (entry.isActive) {
                return
            }

            for (dep in entry.metadata.requiredDependencies) {
                loadDependency(id, dep, required = true, visiting)
            }
            for (dep in entry.metadata.optionalDependencies) {
                loadDependency(id, dep, required = false, visiting)
            }

            loadSingle(entry)
        } finally {
            visiting.remove(id)
        }
    }

    private fun loadDependency(
        ownerId: PluginId,
        dep: PluginDependency,
        required: Boolean,
        visiting: MutableSet<PluginId>,
    ) {
        val depEntry = entries[dep.id]
        if (depEntry == null) {
            if (required) {
                throw PluginDependencyException("Plugin $ownerId requires missing dependency ${dep.id}.")
            }
            return
        }
        if (depEntry.metadata.version < dep.version) {
            throw PluginDependencyException(
                "Plugin $ownerId requires ${dep.id} >= ${dep.version}, but found ${depEntry.metadata.version}.",
            )
        }
        if (depEntry.isLoadable) {
            loadWithDependencies(dep.id, visiting)
        }
    }

    private fun enableWithDependencies(id: PluginId, visiting: MutableSet<PluginId>) {
        val entry = requireEntry(id)
        if (!visiting.add(id)) {
            throw PluginDependencyException("Cyclic plugin dependency detected at $id.")
        }
        try {
            if (entry.state == PluginState.ENABLED) {
                return
            }

            for (dep in entry.metadata.requiredDependencies) {
                enableDependency(id, dep, required = true, visiting)
            }
            for (dep in entry.metadata.optionalDependencies) {
                enableDependency(id, dep, required = false, visiting)
            }

            enableSingle(entry)
        } finally {
            visiting.remove(id)
        }
    }

    private fun enableDependency(
        ownerId: PluginId,
        dep: PluginDependency,
        required: Boolean,
        visiting: MutableSet<PluginId>,
    ) {
        val depEntry = entries[dep.id]
        if (depEntry == null) {
            if (required) {
                throw PluginDependencyException("Plugin $ownerId requires missing dependency ${dep.id}.")
            }
            return
        }
        if (depEntry.state == PluginState.LOADED) {
            enableWithDependencies(dep.id, visiting)
        } else if (depEntry.state != PluginState.ENABLED && required) {
            throw PluginDependencyException(
                "Plugin $ownerId cannot enable because required dependency ${dep.id} is in state ${depEntry.state}.",
            )
        }
    }

    private fun loadSingle(entry: PluginEntry) {
        synchronized(entry) {
            when (entry.state) {
                PluginState.LOADED, PluginState.ENABLED -> return
                PluginState.LOADING, PluginState.ENABLING, PluginState.DISABLING ->
                    throw PluginOperationInProgressException(entry.id, entry.state, PluginState.LOADING)
                PluginState.WAITING_FOR_DEPENDENCIES, PluginState.DISABLED, PluginState.FAILED -> {
                    entry.state = PluginState.LOADING
                    entry.failure = null
                }
                else -> throw PluginTransitionNotAllowedException(entry.state, PluginState.LOADING, "Plugin ${entry.id}")
            }
        }

        val startedAt = System.nanoTime()
        try {
            val depLoaders = collectDependencyLoaders(entry)
            val loaded = instantiatePlugin(entry, depLoaders, parentClassLoader, libraryResolver, logger)

            synchronized(entry) {
                entry.classLoader = loaded.classLoader
                entry.lifecycle = loaded.lifecycle
            }

            withPluginClassLoader(loaded.classLoader) {
                loaded.lifecycle.onLoad()
            }

            synchronized(entry) {
                entry.state = PluginState.LOADED
                entry.failure = null
            }

            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            logger.info("Loaded ${entry.id} v${entry.metadata.version} in ${elapsedMs}ms.")
            onTransition(entry, PluginState.LOADED)
        } catch (error: Throwable) {
            failEntry(entry, PluginState.LOADING, error)
        }
    }

    private fun enableSingle(entry: PluginEntry) {
        val (lifecycle, classLoader) = synchronized(entry) {
            when (entry.state) {
                PluginState.ENABLED -> return
                PluginState.LOADING, PluginState.ENABLING, PluginState.DISABLING ->
                    throw PluginOperationInProgressException(entry.id, entry.state, PluginState.ENABLING)
                PluginState.LOADED -> {
                    entry.state = PluginState.ENABLING
                    entry.failure = null
                    val lc = entry.lifecycle ?: throw PluginLoadException("Plugin ${entry.id} has no lifecycle instance.")
                    val cl = entry.classLoader ?: throw PluginLoadException("Plugin ${entry.id} has no classloader.")
                    lc to cl
                }
                else -> throw PluginTransitionNotAllowedException(entry.state, PluginState.ENABLING, "Plugin ${entry.id}")
            }
        }

        val startedAt = System.nanoTime()
        try {
            withPluginClassLoader(classLoader) {
                lifecycle.onEnable()
            }

            synchronized(entry) {
                entry.state = PluginState.ENABLED
                entry.failure = null
            }

            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            logger.info("Enabled ${entry.id} v${entry.metadata.version} in ${elapsedMs}ms.")
            onTransition(entry, PluginState.ENABLED)
        } catch (error: Throwable) {
            failEntry(entry, PluginState.ENABLING, error)
        }
    }

    private fun failEntry(entry: PluginEntry, phase: PluginState, error: Throwable): Nothing {
        synchronized(entry) {
            entry.state = PluginState.FAILED
            entry.failure = PluginFailure(phase, PluginExceptionDetails.from(error, includeStackTrace = true))
        }
        onTransition(entry, PluginState.FAILED)
        releasePlugin(entry, logger)
        throw PluginLifecycleExecutionException(entry.id, phase, error)
    }

    private fun disableSingle(entry: PluginEntry) {
        var wasEnabled = false
        var lifecycle: PluginLifecycle? = null
        var classLoader: PluginClassLoader? = null

        synchronized(entry) {
            when (entry.state) {
                PluginState.DISABLED, PluginState.WAITING_FOR_DEPENDENCIES, PluginState.SKIPPED -> return
                PluginState.LOADING, PluginState.ENABLING, PluginState.DISABLING ->
                    throw PluginOperationInProgressException(entry.id, entry.state, PluginState.DISABLING)
                PluginState.ENABLED -> {
                    wasEnabled = true
                    lifecycle = entry.lifecycle
                    classLoader = entry.classLoader
                    entry.state = PluginState.DISABLING
                }
                PluginState.LOADED, PluginState.FAILED, PluginState.CANCELLED -> {
                    entry.state = PluginState.DISABLING
                }
            }
        }

        try {
            val lc = lifecycle
            val cl = classLoader
            if (wasEnabled && lc != null && cl != null) {
                runCatching {
                    withPluginClassLoader(cl) { lc.onDisable() }
                }.onFailure { error ->
                    logger.error("Error disabling plugin ${entry.id}.", error)
                }
            }
        } finally {
            releasePlugin(entry, logger)
            synchronized(entry) {
                entry.state = PluginState.DISABLED
            }
            if (wasEnabled) {
                logger.info("Disabled ${entry.id}.")
            }
            onTransition(entry, PluginState.DISABLED)
        }
    }

    private fun scanAndPlan(directory: File): PluginPlan {
        val candidates = scanPlugins(directory, logger) { config.selection.accepts(it.metadata) }
        if (candidates.isEmpty()) {
            return buildPluginPlan(emptyArray())
        }
        ensureNoDuplicateIds(candidates)
        return buildPluginPlan(candidates)
    }

    private fun registerEntries(candidates: Array<PluginCandidate>) {
        for (candidate in candidates) {
            val entry = PluginEntry(candidate, PluginState.WAITING_FOR_DEPENDENCIES)
            if (entries.putIfAbsent(candidate.id, entry) != null) {
                throw PluginDependencyException("Plugin '${candidate.id}' is already registered.")
            }
        }
    }

    private fun requireEntry(id: PluginId): PluginEntry = entries[id] ?: throw PluginNotFoundException(id)

    private fun ensureNoDuplicateIds(candidates: Array<PluginCandidate>) {
        val seen = HashSet<PluginId>(candidates.size * 2)
        for (c in candidates) {
            if (!seen.add(c.id)) {
                throw PluginDependencyException("Duplicate plugin id in plugin directory: ${c.id}.")
            }
        }
    }

    private fun allCandidates(): Array<PluginCandidate> {
        val values = entries.values
        val list = ArrayList<PluginCandidate>(values.size)
        for (entry in values) {
            list.add(entry.candidate)
        }
        return list.toTypedArray()
    }

    private fun resolveCascadeEntries(target: PluginEntry): Array<PluginEntry> {
        val plan = runCatching { buildPluginPlan(allCandidates()) }.getOrNull()
        val targetIdx = plan?.indexById?.get(target.id)
        if (plan == null || targetIdx == null) {
            return arrayOf(target)
        }
        val cascadeIndices = collectCascadeOrder(targetIdx, plan.dependents)
        return Array(cascadeIndices.size) { idx ->
            val candidate = plan.candidates[cascadeIndices[idx]]
            entries[candidate.id] ?: target
        }
    }

    private fun collectDependencyLoaders(entry: PluginEntry): Array<ClassLoader> {
        val required = entry.metadata.requiredDependencies
        val optional = entry.metadata.optionalDependencies
        val total = required.size + optional.size
        if (total == 0) return emptyArray()

        val loaders = arrayOfNulls<ClassLoader>(total)
        var count = 0

        fun addFrom(deps: Collection<PluginDependency>) {
            for (dep in deps) {
                val loader = entries[dep.id]?.classLoader ?: continue
                var duplicate = false
                for (i in 0 until count) {
                    if (loaders[i] === loader) {
                        duplicate = true
                        break
                    }
                }
                if (!duplicate) {
                    loaders[count++] = loader
                }
            }
        }

        addFrom(required)
        addFrom(optional)

        if (count == 0) return emptyArray()
        return Array(count) { loaders[it]!! }
    }
}
