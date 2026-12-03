package dev.sectile.boot.logger

import dev.sectile.boot.console.Console
import dev.sectile.boot.console.ConsoleSender
import dev.sectile.boot.console.loadConsoleConfig
import dev.sectile.boot.console.minimal.MinimalConsole
import dev.sectile.boot.console.terminal.TerminalConsole
import dev.sectile.boot.logger.console.ConsoleAppender
import dev.sectile.boot.logger.file.FileAppender
import dev.sectile.boot.logger.file.LogCompressor
import dev.sectile.boot.logger.type.BoostrapLogger
import dev.sectile.boot.logger.type.NoOpLogger
import dev.sectile.boot.terminal.config.TerminalConfig
import dev.sectile.kernel.Kernel
import dev.sectile.kernel.config.ConfigService
import dev.sectile.kernel.logger.JavaLoggerFormatter
import dev.sectile.kernel.logger.LogLevel
import dev.sectile.kernel.logger.Logger
import java.io.File
import java.io.IOException
import java.io.PrintWriter
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

class LoggersLoader {

    var console: Console? = null
    val consoleSender: ConsoleSender = ConsoleSender()

    fun load(configService: ConfigService): Logger {
        val consoleConfig = loadConsoleConfig(configService)
        val section = configService.createIfAbsentAndLoad("logger")

        if (!section.getBoolean("enable", true)) {
            createConsole(consoleConfig)
            return NoOpLogger()
        }

        val config = LoggerConfig(section)

        createConsole(consoleConfig)

        val ringBuffer = LogRingBuffer()
        val consoleAppender = loadConsoleLogger(config.console)
        (console as? TerminalConsole)?.let { terminalConsole ->
            consoleAppender?.attachTerminal(terminalConsole.lineReader::printAbove)
        }

        val fileAppender = loadFileLogger(config.logs)
        val autoFlush = config.logs.autoFlush

        val prefix = config.prefix
        val loggerFormatter = LogFormatter()
        val processor = LogProcessorThread(
            ringBuffer,
            autoFlush.interval.inWholeNanoseconds,
            consoleAppender,
            fileAppender,
            loggerFormatter,
        )

        processor.start()
        Kernel.addStopTask {
            processor.shutdown()
            try {
                processor.join(5000)
            } catch (_: InterruptedException) {}
        }

        val enabledLevels = computeEnabledLevels(
            if (consoleAppender != null) config.console.levels else null,
            if (fileAppender != null) config.logs.levels else null,
        )
        val logger = BoostrapLogger(
            JavaLoggerFormatter,
            ringBuffer,
            prefix.debug,
            prefix.log,
            prefix.info,
            prefix.warn,
            prefix.error,
            enabledLevels,
        )
        consoleSender.attachLogger(logger)

        return logger
    }

    fun resolveConsole(): Console? = console

    private fun createConsole(config: TerminalConfig?) {
        console = if (config != null) {
            TerminalConsole(consoleSender, config)
        } else {
            MinimalConsole(consoleSender)
        }
    }

    private fun loadConsoleLogger(console: ConsoleConfig): ConsoleAppender? {
        if (!console.enable) {
            return null
        }
        val styles = console.styles
        return ConsoleAppender(
            PrintWriter(System.out),
            console.levels,
            styles.debug,
            styles.log,
            styles.info,
            styles.warn,
            styles.error,
        )
    }

    private fun loadFileLogger(logs: FileLogsConfig): FileAppender? {
        if (!logs.enable) {
            return null
        }

        val file = File("${logs.logsFolder}/latest.log")

        compressOldLog(file, logs.compression)
        val channel = createLogChannel(file.toPath()) ?: return null

        return FileAppender(logs.maxFileSize, logs.bufferSize, logs.levels, channel)
    }

    private fun compressOldLog(path: File, compression: Boolean) {
        try {
            if (path.exists() && path.length() > 0) {
                LogCompressor.compress(path, compression)
            }
        } catch (e: IOException) {
            System.err.println("Can't compress old log file")
            e.printStackTrace(System.err)
        }
    }

    private fun computeEnabledLevels(vararg levelsList: LoggerLevels?): Int {
        var mask = 0
        for (levels in levelsList) {
            if (levels == null) continue
            if (levels.debug) mask = mask or (1 shl LogLevel.DEBUG.ordinal)
            if (levels.log) mask = mask or (1 shl LogLevel.LOG.ordinal)
            if (levels.info) mask = mask or (1 shl LogLevel.INFO.ordinal)
            if (levels.warn) mask = mask or (1 shl LogLevel.WARN.ordinal)
            if (levels.error) mask = mask or (1 shl LogLevel.ERROR.ordinal)
        }
        return mask
    }

    private fun createLogChannel(path: Path): FileChannel? = try {
        path.parent?.let { Files.createDirectories(it) }
        FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    } catch (e: IOException) {
        System.err.println("Can't start file logger")
        e.printStackTrace(System.err)
        null
    }
}
