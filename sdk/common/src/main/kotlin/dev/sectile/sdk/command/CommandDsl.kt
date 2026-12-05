package dev.sectile.sdk.command

import dev.sectile.engine.api.Engine
import dev.sectile.engine.api.command.BaseCommand
import dev.sectile.engine.api.command.Command
import dev.sectile.engine.api.command.CommandFailure
import dev.sectile.engine.api.command.CommandRegistration
import dev.sectile.engine.api.command.CommandRegistry
import dev.sectile.engine.api.command.CommandSender
import dev.sectile.engine.api.command.argument.Arguments
import dev.sectile.engine.api.command.argument.CommandArg
import dev.sectile.engine.api.player.Player
import java.util.Locale

@DslMarker
annotation class CommandDslMarker

@CommandDslMarker
class CommandBuilder(
    name: String,
    description: String? = null,
) : BaseCommand(name, description) {

    private var executor: ((CommandSender, Arguments) -> Unit)? = null
    private var failureHandler: ((CommandSender, CommandFailure.OfCommand) -> Boolean)? = null

    override val hasExecutor: Boolean
        get() = executor != null

    fun executes(block: (CommandSender, Arguments) -> Unit) {
        executor = block
    }

    override fun execute(sender: CommandSender, args: Arguments) {
        executor?.invoke(sender, args)
    }

    override fun onFailure(sender: CommandSender, failure: CommandFailure.OfCommand): Boolean = failureHandler?.invoke(sender, failure) ?: false

    /**
     * Handles every failure of this command and of subcommands that did not handle it.
     * Return `false` to let the parent command / server-wide handler react.
     */
    fun onFailure(block: (CommandSender, CommandFailure.OfCommand) -> Boolean) {
        failureHandler = block
    }

    /** Reacts when the sender lacks the permission of this command or of a subcommand. */
    fun noPermission(block: (CommandSender) -> Unit) = on<CommandFailure.PermissionDenied> { sender, _ -> block(sender) }

    /** Reacts to bad arguments; the failure carries the typed path and an optional developer-facing detail. */
    fun invalidUsage(block: (CommandSender, CommandFailure.InvalidUsage) -> Unit) = on(block)

    /** Reacts to `--help` or to running a parent command without a subcommand. */
    fun help(block: (CommandSender, CommandFailure.HelpRequested) -> Unit) = on(block)

    /** Handles failures of type [F] only; other failure types keep their previous handler. */
    inline fun <reified F : CommandFailure.OfCommand> on(noinline block: (CommandSender, F) -> Unit) {
        chainFailureHandler(F::class.java, block)
    }

    @PublishedApi
    internal fun <F : CommandFailure.OfCommand> chainFailureHandler(
        type: Class<F>,
        block: (CommandSender, F) -> Unit,
    ) {
        val previous = failureHandler
        failureHandler = { sender, failure ->
            if (type.isInstance(failure)) {
                block(sender, type.cast(failure))
                true
            } else {
                previous?.invoke(sender, failure) ?: false
            }
        }
    }

    /** Runs [block] only for players; any other sender goes to [reject]. */
    fun executesPlayer(
        reject: (CommandSender) -> Unit = {},
        block: (Player, Arguments) -> Unit,
    ) {
        executes { sender, args ->
            val player = sender as? Player
            if (player == null) {
                reject(sender)
            } else {
                block(player, args)
            }
        }
    }

    /** Runs [block] only for non-player senders (console); players go to [reject]. */
    fun executesConsole(
        reject: (CommandSender) -> Unit = {},
        block: (CommandSender, Arguments) -> Unit,
    ) {
        executes { sender, args ->
            if (sender is Player) {
                reject(sender)
            } else {
                block(sender, args)
            }
        }
    }
}

fun command(
    name: String,
    description: String? = null,
    block: CommandBuilder.() -> Unit,
): Command = CommandBuilder(name, description).apply(block)

fun CommandRegistry.register(
    name: String,
    description: String? = null,
    block: CommandBuilder.() -> Unit,
): CommandRegistration = register(command(name, description, block))

fun CommandSender.asPlayerOrNull(): Player? = this as? Player

fun BaseCommand.arg(
    name: String,
    choices: Iterable<String>,
    description: String? = null,
): CommandArg {
    val list = choices.toList()
    return arg(name, description) { list }
}

fun BaseCommand.argChoices(
    name: String,
    vararg choices: String,
    description: String? = null,
): CommandArg = arg(name, choices.asList(), description)

fun BaseCommand.args(vararg names: String) {
    names.forEach { arg(it) }
}

fun BaseCommand.argPlayer(name: String = "player", description: String? = null): CommandArg = arg(name, description, typeId = "player") { Engine.players.all().map { it.username } }

fun BaseCommand.argWorld(name: String = "world", description: String? = null): CommandArg = arg(name, description, typeId = "world") { Engine.worlds.all().map { it.id } }

private val BOOLEAN_CHOICES = listOf("true", "false")

fun BaseCommand.argBoolean(name: String = "value", description: String? = null): CommandArg = arg(name, description, typeId = "boolean") { BOOLEAN_CHOICES }

fun <E : Enum<E>> BaseCommand.argEnum(
    name: String,
    enumClass: Class<E>,
    description: String? = null,
): CommandArg {
    val names = enumClass.enumConstants?.map { it.name.lowercase(Locale.ROOT) } ?: emptyList()
    return arg(name, description) { names }
}

inline fun <reified E : Enum<E>> BaseCommand.argEnum(
    name: String = E::class.java.simpleName.lowercase(Locale.ROOT),
    description: String? = null,
): CommandArg = argEnum(name, E::class.java, description)

fun BaseCommand.flags(vararg names: String) {
    names.forEach { flag(it) }
}

fun BaseCommand.subcommand(
    name: String,
    description: String? = null,
    block: CommandBuilder.() -> Unit,
): Command = command(name, description, block).also(::subcommand)
