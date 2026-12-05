package dev.sectile.engine.api.command

import dev.sectile.engine.api.command.argument.Arguments
import dev.sectile.engine.api.command.argument.CommandArg
import dev.sectile.engine.api.command.argument.CommandFlag

/**
 * A command node: a root command or a subcommand.
 *
 * The engine reads these properties once, when the command is registered, and compiles them into an
 * immutable tree (usage line, argument type ids, permissions). Changing them afterwards has no effect
 * until the command is registered again.
 *
 * [execute] and [onFailure] are called on the thread that dispatched the command line (a network
 * thread for players), with the root command's class loader as context class loader, and never while
 * the engine holds a lock.
 */
interface Command {
    /** Case-insensitive; unique among siblings. */
    val name: String

    /** Case-insensitive alternative names; blank entries are ignored. */
    val aliases: Array<String>
    val description: String?

    /** Required to run or see this node; empty means everyone. */
    val permission: String
    val args: List<CommandArg>
    val flags: List<CommandFlag>
    val subcommands: List<Command>

    /** False for pure parents: running one without a subcommand reports [CommandFailure.HelpRequested]. */
    val hasExecutor: Boolean
        get() = true

    fun findSubcommand(nameOrAlias: String): Command?

    fun findFlag(nameOrAlias: String): CommandFlag?

    /**
     * Runs the command. Throw [IllegalArgumentException] for bad input: it is reported as
     * [CommandFailure.InvalidUsage] with the exception message as detail. Any other exception is
     * logged and reported as [CommandFailure.ExecutionFailed].
     */
    fun execute(sender: CommandSender, args: Arguments)

    /**
     * Reacts to a [failure] of this command or of one of its subcommands that did not handle it.
     *
     * @return `true` if handled; `false` lets the parent command, then the server-wide handler, react.
     */
    fun onFailure(sender: CommandSender, failure: CommandFailure.OfCommand): Boolean = false
}
