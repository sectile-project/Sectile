package dev.sectile.kernel.plugin.lifecycle.spi

interface PluginLifecycle {
    fun onLoad()

    fun onEnable()

    fun onDisable()
}
