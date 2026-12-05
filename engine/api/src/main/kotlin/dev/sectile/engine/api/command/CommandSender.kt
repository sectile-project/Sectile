package dev.sectile.engine.api.command

import dev.sectile.engine.api.MessageReceiver
import java.util.UUID

/** Who runs a command: a player or the console. Being a [MessageReceiver], it can be sent any message. */
interface CommandSender : MessageReceiver {
    val name: String
    val uuid: UUID

    /** Checked for [Command.permission] of every node walked; may be called from any thread. */
    fun hasPermission(permission: String): Boolean = true
}

interface ConsoleCommandSender : CommandSender
