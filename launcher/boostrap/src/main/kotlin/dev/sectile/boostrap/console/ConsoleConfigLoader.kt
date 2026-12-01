package dev.sectile.boostrap.console

import dev.sectile.boostrap.terminal.config.TerminalColors
import dev.sectile.boostrap.terminal.config.TerminalConfig
import dev.sectile.engine.chat.color.ColorConverter
import dev.sectile.kernel.config.ConfigService

fun loadConsoleConfig(configService: ConfigService): TerminalConfig? {
    val section = configService.createIfAbsentAndLoad("console")
    if (!section.getBoolean("interactive", true)) {
        return null
    }

    val defaults = TerminalConfig()
    val defaultColors = TerminalColors()

    val autocomplete = section.getSection("autocomplete")
    val menu = section.getSection("menu")
    val colorsSection = section.getSection("colors")

    return TerminalConfig().apply {
        defaultPrompt = section.getString("prompt", defaults.defaultPrompt)
        autoCompleteWhileTyping = autocomplete.getBoolean("while-typing", defaults.autoCompleteWhileTyping)
        tabCompletion = autocomplete.getBoolean("tab-completion", defaults.tabCompletion)
        inlineGhostSuggestion = autocomplete.getBoolean("inline-ghost", defaults.inlineGhostSuggestion)
        acceptWithRightArrow = autocomplete.getBoolean("accept-with-right-arrow", defaults.acceptWithRightArrow)
        appendSpaceOnAccept = autocomplete.getBoolean("append-space-on-accept", defaults.appendSpaceOnAccept)
        multiColumnMenu = menu.getBoolean("multi-column", defaults.multiColumnMenu)
        maxMenuRows = menu.getInt("max-rows", defaults.maxMenuRows).coerceAtLeast(1)
        colors = TerminalColors().apply {
            prompt = parseTerminalColor(colorsSection.getString("prompt"), defaultColors.prompt)
            ghostText = parseTerminalColor(colorsSection.getString("ghost-text"), defaultColors.ghostText)
            menuItem = parseTerminalColor(colorsSection.getString("menu-item"), defaultColors.menuItem)
            selectedItem = parseTerminalColor(colorsSection.getString("selected-item"), defaultColors.selectedItem)
            scrollHint = parseTerminalColor(colorsSection.getString("scroll-hint"), defaultColors.scrollHint)
            boldSelectedItem = colorsSection.getBoolean("bold-selected-item", defaultColors.boldSelectedItem)
        }
    }
}

private fun parseTerminalColor(color: String?, defaultRgb: Int): Int {
    return if (color.isNullOrEmpty() || color.equals("none", ignoreCase = true))
        defaultRgb
    else ColorConverter.hexToRgbInt(color, defaultRgb)
}
