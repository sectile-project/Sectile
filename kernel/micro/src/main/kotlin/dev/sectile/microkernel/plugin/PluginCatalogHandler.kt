package dev.sectile.microkernel.plugin

import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.query.PluginCatalog
import dev.sectile.kernel.plugin.query.PluginSnapshot
import dev.sectile.microkernel.plugin.classloading.PluginClassLoader
import dev.sectile.microkernel.plugin.runtime.PluginEntry
import java.util.concurrent.ConcurrentHashMap

internal class PluginCatalogHandler : PluginCatalog {
    val entries = ConcurrentHashMap<PluginId, PluginEntry>()

    override operator fun get(id: PluginId): PluginSnapshot? = entries[id]?.snapshot()

    override fun getFromCurrentScope(): PluginSnapshot? {
        val loader = Thread.currentThread().contextClassLoader
        return if (loader is PluginClassLoader) entries[loader.id]?.snapshot() else null
    }

    override fun findAll(): Collection<PluginSnapshot> {
        val values = entries.values
        val result = ArrayList<PluginSnapshot>(values.size)
        for (entry in values) {
            result.add(entry.snapshot())
        }
        return result
    }

    override fun contains(id: PluginId): Boolean = entries.containsKey(id)

}
