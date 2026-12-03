package dev.sectile.microkernel

import dev.sectile.kernel.Kernel
import dev.sectile.kernel.event.EventBus
import dev.sectile.kernel.logger.Logger
import dev.sectile.kernel.plugin.scope.provider.ProtectedLazyProvider
import dev.sectile.kernel.scheduler.Scheduler
import dev.sectile.kernel.scheduler.SchedulerProvider
import dev.sectile.microkernel.config.KernelPluginConfig
import dev.sectile.microkernel.event.bus.DefaultEventBus
import dev.sectile.microkernel.logger.MicrokernelLoggerFactory
import dev.sectile.microkernel.plugin.PluginCatalogHandler
import dev.sectile.microkernel.plugin.runtime.PluginRuntime
import dev.sectile.microkernel.plugin.runtime.handlePluginTransition
import dev.sectile.microkernel.plugin.library.LibraryPathResolver
import dev.sectile.microkernel.plugin.library.PluginLibraryResolver
import dev.sectile.microkernel.plugin.scope.KernelPluginScopeFactory
import dev.sectile.microkernel.plugin.scope.provider.ScopedEventBusProvider
import dev.sectile.microkernel.plugin.scope.provider.ScopedExecutorProvider
import dev.sectile.microkernel.plugin.scope.provider.ScopedLoggerSpy
import dev.sectile.microkernel.plugin.scope.provider.ScopedServiceRegistryProvider
import dev.sectile.microkernel.scheduler.KernelSchedulerProvider
import dev.sectile.microkernel.service.DefaultServiceRegistry

class Microkernel private constructor(
    val pluginConfig: KernelPluginConfig,
    val rootLogger: Logger,
) {
    companion object {
        @Volatile
        private var ref: Microkernel? = null

        val instance: Microkernel
            get() = ref ?: error("Microkernel not initialized.")

        fun init(
            logger: Logger,
            kernelPluginConfig: KernelPluginConfig,
            parentClassLoader: ClassLoader = Kernel::class.java.classLoader,
            eventBus: EventBus = DefaultEventBus(logger),
            schedulerProvider: SchedulerProvider = KernelSchedulerProvider(),
        ): Runnable {
            check(ref == null) { "Microkernel already initialized." }

            val serviceRegistry = DefaultServiceRegistry()
            val libraryResolver = PluginLibraryResolver(LibraryPathResolver(kernelPluginConfig.paths.libraries))

            val catalog = PluginCatalogHandler()
            val runtime = PluginRuntime(
                kernelPluginConfig,
                libraryResolver,
                parentClassLoader,
                logger,
                catalog.entries,
            ) { entry, state ->
                handlePluginTransition(entry, state, eventBus, logger)
            }

            KernelPluginScopeFactory.registerDefaultProviders(
                { ScopedEventBusProvider(eventBus) },
                { ScopedServiceRegistryProvider(serviceRegistry) },
                { ProtectedLazyProvider(Scheduler::class.java) {
                    if (schedulerProvider is KernelSchedulerProvider) {
                        schedulerProvider.createRealtime(bindToScope = false)
                    } else {
                        schedulerProvider.createRealtime()
                    }
                }},
                { ScopedExecutorProvider {
                    if (schedulerProvider is KernelSchedulerProvider) {
                        schedulerProvider.createVirtualExecutor(bindToScope = false)
                    } else {
                        schedulerProvider.createVirtualExecutor()
                    }
                }}
            )

            Kernel.init(
                eventBus,
                logger,
                MicrokernelLoggerFactory(logger),
                ScopedLoggerSpy,
                schedulerProvider,
                catalog,
                runtime,
                KernelPluginScopeFactory,
                serviceRegistry,
                kernelPluginConfig.paths.plugins,
                kernelPluginConfig.paths.libraries,
            )

            ref = Microkernel(kernelPluginConfig, logger)

            Kernel.addStopTask {
                runtime.shutdown()
            }

            val plan = runtime.install(kernelPluginConfig.paths.plugins.toFile())
            return Runnable { runtime.startAll(plan) }
        }
    }
}
