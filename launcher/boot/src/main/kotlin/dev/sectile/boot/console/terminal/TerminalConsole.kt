package dev.sectile.boot.console.terminal

import dev.sectile.boot.console.Console
import dev.sectile.boot.terminal.LineReader
import dev.sectile.boot.terminal.config.TerminalConfig
import dev.sectile.boot.terminal.type.Terminal
import dev.sectile.engine.api.Engine
import dev.sectile.engine.api.command.ConsoleCommandSender

class TerminalConsole(
    private val sender: ConsoleCommandSender,
    config: TerminalConfig,
    private val terminal: Terminal = Terminal.system(),
) : Console {
    @Volatile
    private var run = true

    val lineReader: LineReader = LineReader(terminal, CommandLineCompleter(sender), config)

    override fun run() {
        terminal.use {
            while (run) {
                val raw = lineReader.readLine()
                if (raw == null) {
                    stop()
                    break
                }
                val line = raw.trim()
                if (line.isEmpty()) continue
                if (Engine.isInitialized()) {
                    Engine.commands.execute(sender, line)
                } else if (line.equals("stop", ignoreCase = true)) {
                    lineReader.printAbove("Shutting down...\n")
                    stop()
                    break
                }
            }
        }
    }

    override fun stop() {
        run = false
        terminal.close()
        Runtime.getRuntime().exit(0)
    }
}
