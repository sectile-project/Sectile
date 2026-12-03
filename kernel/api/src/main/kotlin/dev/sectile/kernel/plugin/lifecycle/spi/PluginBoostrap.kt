package dev.sectile.kernel.plugin.lifecycle.spi

import dev.sectile.kernel.plugin.metadata.library.LibrariesRequest

interface PluginBoostrap {
    fun boot(libraries: LibrariesRequest)
}
