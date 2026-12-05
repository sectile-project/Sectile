package dev.sectile.engine.command.boot

import dev.sectile.engine.api.command.CommandDispatcher
import dev.sectile.engine.api.command.CommandRegistry
import dev.sectile.engine.command.CommandConfig
import dev.sectile.engine.command.DefaultCommandRegistry
import dev.sectile.engine.command.readOnlyCommandDispatcher
import dev.sectile.engine.command.scope.ScopedCommandRegistryProvider
import dev.sectile.kernel.Kernel
import dev.sectile.kernel.logger.Logger
import dev.sectile.kernel.plugin.scope.provider.DependencyProvider
import dev.sectile.kernel.plugin.scope.provider.ProtectedLazyProvider
import dev.sectile.network.api.packet.handler.PacketHandlerRegistry
import dev.sectile.network.api.player.stage.StageHookRegistry
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the command engine of one server and hands out the three views of it:
 *
 * ```
 * registry        ── root registry, launcher only (built-in commands)
 * dispatcher      ── read-only view for Engine.commands (no registration possible)
 * scopeProvider() ── scope.commands(): the only way plugins register, unregistered on scope close
 * ```
 *
 * Boot order: construct before plugins load (so the scope provider exists), then [initNetwork] once
 * the network is up. Tree syncs and arg-cache invalidations go through [NetworkCommandSync].
 */
class CommandBoot(
    private val config: CommandConfig = CommandConfig(),
    logger: Logger = Kernel.globalLogger,
) {
    private val networkInitialized = AtomicBoolean(false)

    val registry: CommandRegistry
        field = DefaultCommandRegistry(config, logger, NetworkCommandSync())

    val dispatcher: CommandDispatcher = readOnlyCommandDispatcher(registry)

    /** A fresh provider per plugin scope; closing the scope unregisters everything it registered. */
    fun scopeProvider(): DependencyProvider<CommandRegistry> = ProtectedLazyProvider(CommandRegistry::class.java)
        { ScopedCommandRegistryProvider(registry) }

    /** Registers the command packet handlers. Idempotent. */
    fun initNetwork(
        logger: Logger,
        packetHandlers: PacketHandlerRegistry,
        stageHooks: StageHookRegistry,
    ) {
        if (!networkInitialized.compareAndSet(false, true)) return

        registerCommandPacketHandlers(registry, config, packetHandlers, stageHooks)
        logger.debug("Registered command packet handlers.")
    }
}
