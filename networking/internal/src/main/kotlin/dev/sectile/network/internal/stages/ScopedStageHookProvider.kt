package dev.sectile.network.internal.stages

import dev.sectile.kernel.plugin.scope.provider.CloseableDependencyProvider
import dev.sectile.kernel.plugin.scope.provider.ProtectedDependencyProvider
import dev.sectile.network.api.player.stage.StageHook
import dev.sectile.network.api.player.stage.StageHookRegistration
import dev.sectile.network.api.player.stage.StageHookRegistry
import dev.sectile.network.api.player.stage.StepContext
import dev.sectile.network.api.player.stage.StepDecision
import dev.sectile.network.api.player.stage.StepPoint

class ScopedStageHookProvider(
    private val delegate: StageHookRegistry = StageHooks,
    override val type: Class<StageHookRegistry> = StageHookRegistry::class.java,
) : StageHookRegistry,
    CloseableDependencyProvider<StageHookRegistry>,
    ProtectedDependencyProvider {

    private val registrations = linkedSetOf<StageHookRegistration>()

    @Volatile
    private var closed = false

    override fun before(point: StepPoint, hook: StageHook): StageHookRegistration {
        check(!closed) { "StageHookRegistry scope is already closed" }
        return track(delegate.before(point, wrap(hook)))
    }

    override fun after(point: StepPoint, hook: StageHook): StageHookRegistration {
        check(!closed) { "StageHookRegistry scope is already closed" }
        return track(delegate.after(point, wrap(hook)))
    }

    override fun beforeEveryStep(hook: StageHook): StageHookRegistration {
        check(!closed) { "StageHookRegistry scope is already closed" }
        return track(delegate.beforeEveryStep(wrap(hook)))
    }

    override fun afterEveryStep(hook: StageHook): StageHookRegistration {
        check(!closed) { "StageHookRegistry scope is already closed" }
        return track(delegate.afterEveryStep(wrap(hook)))
    }

    override fun provide(): StageHookRegistry = this

    override fun close() {
        val snapshot = synchronized(registrations) {
            if (closed) return
            closed = true
            registrations.toList().also { registrations.clear() }
        }
        for (registration in snapshot) {
            registration.unregister()
        }
    }

    private fun wrap(hook: StageHook): StageHook = ScopedStageHook(
        delegate = hook,
        classLoader = hook.javaClass.classLoader ?: Thread.currentThread().contextClassLoader,
    )

    private fun track(raw: StageHookRegistration): StageHookRegistration {
        lateinit var handle: StageHookRegistration
        handle = object : StageHookRegistration {
            override fun unregister() {
                val removed = synchronized(registrations) {
                    registrations.remove(handle)
                }
                if (removed) {
                    raw.unregister()
                }
            }
        }
        val shouldUnregister = synchronized(registrations) {
            if (closed) {
                true
            } else {
                registrations.add(handle)
                false
            }
        }
        if (shouldUnregister) {
            raw.unregister()
            throw IllegalStateException("StageHookRegistry scope is already closed")
        }
        return handle
    }

    private class ScopedStageHook(
        private val delegate: StageHook,
        private val classLoader: ClassLoader?,
    ) : StageHook {

        override fun onStep(context: StepContext): StepDecision {
            val loader = classLoader
            if (loader == null) {
                return delegate.onStep(context)
            }
            val thread = Thread.currentThread()
            val previous = thread.contextClassLoader
            thread.contextClassLoader = loader
            try {
                return delegate.onStep(context)
            } finally {
                thread.contextClassLoader = previous
            }
        }
    }
}
