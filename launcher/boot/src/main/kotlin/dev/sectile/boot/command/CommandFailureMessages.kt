package dev.sectile.boot.command

import dev.sectile.engine.api.command.CommandFailure
import dev.sectile.engine.api.command.CommandSender
import dev.sectile.engine.command.CommandConfig

/**
 * The server's default wording for command failures no command handled.
 *
 * It lives in the launcher, not in the command engine: replacing this one lambda is enough to
 * translate every engine message.
 */
fun defaultCommandConfig(): CommandConfig = CommandConfig(onFailure = ::sendDefaultFailureMessage)

private fun sendDefaultFailureMessage(sender: CommandSender, failure: CommandFailure) {
    when (failure) {
        is CommandFailure.UnknownCommand ->
            sender.receiveMessage("Unknown command '/${failure.label}'. Type /help for a list of commands.")

        is CommandFailure.InvalidSyntax ->
            sender.receiveMessage(failure.detail ?: "Invalid command syntax.")

        is CommandFailure.PermissionDenied ->
            sender.receiveMessage("You do not have permission to execute this command.")

        is CommandFailure.InvalidUsage ->
            sender.receiveMessage(failure.detail ?: "Invalid arguments. Usage: ${failure.usage}")

        is CommandFailure.HelpRequested -> sendHelp(sender, failure)

        is CommandFailure.ExecutionFailed -> {
            val cause = failure.cause
            val detail = cause.message?.takeIf { it.isNotBlank() } ?: cause.javaClass.simpleName
            sender.receiveMessage("An error occurred while executing '${failure.path}': $detail")
        }
    }
}

private fun sendHelp(sender: CommandSender, failure: CommandFailure.HelpRequested) {
    val command = failure.command
    val path = failure.path
    sender.receiveMessage(path + (command.description?.let { " - $it" } ?: ""))

    if (command.hasExecutor) {
        sender.receiveMessage("  Usage: ${failure.usage}")
    }

    var headerSent = false
    for (sub in command.subcommands) {
        if (sub.permission.isNotEmpty() && !sender.hasPermission(sub.permission)) continue
        if (!headerSent) {
            sender.receiveMessage("  Subcommands:")
            headerSent = true
        }
        val subDesc = sub.description?.let { " - $it" } ?: ""
        sender.receiveMessage("    $path ${sub.name}$subDesc")
    }

    if (command.flags.isNotEmpty()) {
        sender.receiveMessage("  Flags:")
        for (flag in command.flags) {
            val flagDesc = flag.description?.let { " - $it" } ?: ""
            sender.receiveMessage("    --${flag.name}$flagDesc")
        }
    }
}
