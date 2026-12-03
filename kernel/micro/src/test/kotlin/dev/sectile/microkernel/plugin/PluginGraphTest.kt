package dev.sectile.microkernel.plugin

import dev.sectile.kernel.plugin.exception.PluginDependencyException
import dev.sectile.kernel.plugin.metadata.PluginDependency
import dev.sectile.kernel.plugin.metadata.PluginId
import dev.sectile.kernel.plugin.metadata.PluginMetadata
import dev.sectile.kernel.plugin.metadata.version.Version
import dev.sectile.microkernel.plugin.manifest.PluginManifest
import dev.sectile.microkernel.plugin.runtime.PluginCandidate
import dev.sectile.microkernel.plugin.runtime.buildPluginPlan
import dev.sectile.microkernel.plugin.runtime.collectCascadeOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class PluginGraphTest {

    @Test
    fun `computes topological order and independent components`() {
        val a = candidate("a", "1.0.0")
        val b = candidate("b", "1.0.0", required = listOf(dep("a", "1.0.0")))
        val c = candidate("c", "1.0.0", required = listOf(dep("b", "1.0.0")), optional = listOf(dep("a", "1.0.0")))
        val d = candidate("d", "1.0.0")

        val plan = buildPluginPlan(arrayOf(c, b, d, a))

        assertEquals(2, plan.components.size)
        val orderedIds = plan.order.map { plan.candidates[it].id.value }
        assertTrue(orderedIds.indexOf("a") < orderedIds.indexOf("b"))
        assertTrue(orderedIds.indexOf("b") < orderedIds.indexOf("c"))

        val cascade = collectCascadeOrder(plan.indexById.getValue(PluginId("a")), plan.dependents)
            .map { plan.candidates[it].id.value }
        assertEquals(listOf("c", "b", "a"), cascade)
    }

    @Test
    fun `rejects missing required dependency`() {
        val a = candidate("a", "1.0.0", required = listOf(dep("missing", "1.0.0")))

        assertThrows(PluginDependencyException::class.java) {
            buildPluginPlan(arrayOf(a))
        }
    }

    @Test
    fun `allows missing optional dependency but rejects incompatible optional version`() {
        val a = candidate("a", "1.0.0", optional = listOf(dep("missing", "1.0.0")))
        val okPlan = buildPluginPlan(arrayOf(a))
        assertEquals(1, okPlan.order.size)

        val core = candidate("core", "1.0.0")
        val optConsumer = candidate("app", "1.0.0", optional = listOf(dep("core", "2.0.0")))
        assertThrows(PluginDependencyException::class.java) {
            buildPluginPlan(arrayOf(core, optConsumer))
        }
    }

    @Test
    fun `rejects incompatible dependency version`() {
        val core = candidate("core", "1.0.0")
        val app = candidate("app", "1.0.0", required = listOf(dep("core", "2.0.0")))

        assertThrows(PluginDependencyException::class.java) {
            buildPluginPlan(arrayOf(core, app))
        }
    }

    @Test
    fun `rejects cyclic dependencies`() {
        val a = candidate("a", "1.0.0", required = listOf(dep("b", "1.0.0")))
        val b = candidate("b", "1.0.0", required = listOf(dep("a", "1.0.0")))

        assertThrows(PluginDependencyException::class.java) {
            buildPluginPlan(arrayOf(a, b))
        }
    }

    private fun candidate(
        id: String,
        version: String,
        required: Collection<PluginDependency> = emptyList(),
        optional: Collection<PluginDependency> = emptyList(),
    ): PluginCandidate = PluginCandidate(
        File("$id.jar"),
        PluginManifest(
            PluginMetadata(
                PluginId(id),
                Version.parse(version),
                null,
                emptyList(),
                required,
                optional,
            ),
            "com.example.$id",
            null,
        ),
    )

    private fun dep(id: String, version: String) = PluginDependency(PluginId(id), Version.parse(version))
}
