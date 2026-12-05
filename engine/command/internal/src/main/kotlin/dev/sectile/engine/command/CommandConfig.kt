package dev.sectile.engine.command

import dev.sectile.engine.api.command.CommandFailure
import dev.sectile.engine.api.command.CommandSender

/**
 * Server-wide settings of the command engine, chosen by whoever boots it (the launcher), never by plugins.
 *
 * The engine holds no user-facing text: [onFailure] is the last stop for every [CommandFailure] that no
 * command handled (see [dev.sectile.engine.api.command.Command.onFailure]) and for the failures that
 * have no command at all ([CommandFailure.UnknownCommand], [CommandFailure.InvalidSyntax]).
 * The default stays silent.
 */
class CommandConfig(
    val onFailure: (sender: CommandSender, failure: CommandFailure) -> Unit = { _, _ -> },
)
