package dev.sectile.boot.plugin

import dev.sectile.kernel.config.ConfigSection
import dev.sectile.kernel.config.ConfigService
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.version.Version
import dev.sectile.microkernel.config.KernelPluginConfig
import dev.sectile.microkernel.config.KernelPluginConfig.Selection.PluginFormat
import dev.sectile.sdk.config.getDuration
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

fun loadPluginConfig(configService: ConfigService): KernelPluginConfig {
    val config = configService.createIfAbsentAndLoad("plugins")

    val pathsSection = config.getSection("paths")
    val selectionSection = config.getSection("selection")
    val loadingSection = config.getSection("loading")
    val loggingSection = config.getSection("logging")
    val startupBufferSection = loggingSection.getSection("startup-buffer")

    val paths = loadPaths(pathsSection)
    val selection = loadSelection(selectionSection)
    val loading = loadLoadingSection(loadingSection)
    val logging = loadLogging(startupBufferSection)

    val kernelPluginConfig = KernelPluginConfig(
        paths,
        selection,
        loading,
        logging,
    )
    return kernelPluginConfig
}

private fun loadPaths(section: ConfigSection) = KernelPluginConfig.Paths(
    Path.of(section.getString("plugins", "/plugins")),
    Path.of(section.getString("libraries", "/cache/libs")),
)

private fun loadLoadingSection(section: ConfigSection) = KernelPluginConfig.Loading(
    section.getBoolean("parallel", true),
    section.getDuration("timeout", 5.seconds),
)

private fun loadSelection(section: ConfigSection): KernelPluginConfig.Selection {
    val candidates = section.getStringList("plugins")

    if (candidates.isEmpty()) return KernelPluginConfig.Selection(KernelPluginConfig.Selection.Mode.ALL, emptyArray())

    val plugins = ArrayList<PluginFormat>()
    for (candidate in candidates) {
        val candidate = candidate.replace(" ", "")
        if (candidate.isEmpty()) continue
        plugins.add(parsePluginFormat(candidate))
    }

    return KernelPluginConfig.Selection(
        section.getEnum("mode", KernelPluginConfig.Selection.Mode.ALL),
        plugins.toTypedArray(),
    )
}

private fun loadLogging(startupBufferSection: ConfigSection) = KernelPluginConfig.Logging(
    startupBufferSection.getBoolean("enabled", true),
    startupBufferSection
        .getInt("initial-capacity", 64)
        .coerceAtLeast(1),
    startupBufferSection
        .getInt("max-lines", 1000)
        .coerceAtLeast(1),
    startupBufferSection.getEnum(
        "overflow-strategy",
        KernelPluginConfig.Logging.Strategy.DROP_NEWEST,
    ),
)

private fun parsePluginFormat(plugin: String): PluginFormat {
    if (plugin.isBlank()) {
        throw IllegalArgumentException("Invalid plugin selection entry: plugin cannot be blank.")
    }

    val separatorIndex = plugin.indexOf(':')

    if (separatorIndex < 0) {
        return PluginFormat(
            id = PluginId(plugin),
            version = null,
        )
    }

    val id = PluginId(plugin.substring(0, separatorIndex))
    val versionRaw = plugin.substring(separatorIndex + 1)

    require(versionRaw.isNotEmpty()) {
        "Invalid plugin selection entry '$plugin': version cannot be blank after ':'."
    }

    return PluginFormat(id, Version.parse(versionRaw))
}
