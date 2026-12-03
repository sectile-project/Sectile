package dev.sectile.microkernel.config

import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.PluginMetadata
import dev.sectile.kernel.plugin.metadata.version.Version
import java.nio.file.Path
import kotlin.time.Duration

class KernelPluginConfig(
    val paths: Paths,
    val selection: Selection,
    val loading: Loading,
    val logging: Logging,
) {
    class Paths(
        val plugins: Path,
        val libraries: Path,
    )

    class Selection(
        val mode: Mode,
        val plugins: Array<PluginFormat>,
    ) {
        enum class Mode {
            ALL,
            BLACKLIST,
            WHITELIST,
        }

        data class PluginFormat(
            val id: PluginId,
            val version: Version?,
        )

        fun accepts(metadata: PluginMetadata): Boolean {
            if (mode == Mode.ALL) return true
            var listed = false
            for ((id, version) in plugins) {
                if (id == metadata.id && (version == null || version == metadata.version)) {
                    listed = true
                    break
                }
            }
            return when (mode) {
                Mode.WHITELIST -> listed
                Mode.BLACKLIST -> !listed
            }
        }
    }

    class Loading(
        val parallel: Boolean,
        val timeOut: Duration,
    )

    class Logging(
        val startupBuffer: Boolean,
        val bufferInitialCapacity: Int,
        val bufferMaxLines: Int,
        val overFlowStrategy: Strategy,
    ) {
        enum class Strategy {
            FLUSH,
            DROP_OLDEST,
            DROP_NEWEST,
        }
    }
}
