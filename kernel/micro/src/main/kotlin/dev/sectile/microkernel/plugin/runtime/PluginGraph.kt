package dev.sectile.microkernel.plugin.runtime

import dev.sectile.kernel.plugin.exception.PluginDependencyException
import dev.sectile.kernel.plugin.metadata.PluginDependency
import dev.sectile.kernel.plugin.metadata.PluginId
import java.util.Arrays

/**
 * Immutable dependency resolution plan computed from an array of plugin candidates.
 *
 * Every plugin is represented by its dense integer index `0 until candidates.size` so all
 * topological sorting, connected-component grouping, and cascade traversal run on primitive
 * `IntArray`s without allocating hash maps of sets.
 *
 * Example:
 * Given plugins `[A, B, C, D]` where `B` requires `A`, `C` requires `B` (and optionally `A`),
 * and `D` has no dependencies:
 * - Directed load edges (`dependency -> dependent`): `A -> B`, `B -> C`, `A -> C`
 * - [order]: indices for `[A, D, B, C]` (every dependency appears before its dependents)
 * - [components]: `[[A, B, C], [D]]` (independent groups that can boot in parallel)
 * - [dependents]: `dependents[idx(A)] = [idx(B), idx(C)]`, `dependents[idx(B)] = [idx(C)]`
 */
internal class PluginPlan(
    val candidates: Array<PluginCandidate>,
    val order: IntArray,
    val components: Array<IntArray>,
    val dependents: Array<IntArray>,
    val indexById: Map<PluginId, Int>,
)

/**
 * Validates duplicate IDs, dependency versions, and cycles across [candidates], then computes:
 * 1. Exact-size directed adjacency arrays ([PluginPlan.dependents]) from `requiredDependencies`
 *    and present `optionalDependencies`.
 * 2. Topological load order ([PluginPlan.order]) via Kahn's algorithm on a primitive `IntArray` queue.
 * 3. Independent connected components ([PluginPlan.components]) for parallel startup on virtual
 *    threads, preserving valid topological order inside each component.
 *
 * @throws PluginDependencyException if duplicate IDs, missing required dependencies, incompatible
 *   dependency versions, self-dependencies, or dependency cycles are found.
 */
internal fun buildPluginPlan(candidates: Array<PluginCandidate>): PluginPlan {
    val n = candidates.size
    if (n == 0) {
        return PluginPlan(candidates, IntArray(0), emptyArray(), emptyArray(), emptyMap())
    }

    val indexById = HashMap<PluginId, Int>(n * 2)
    for (i in 0 until n) {
        val id = candidates[i].id
        if (indexById.put(id, i) != null) {
            throw PluginDependencyException("Duplicate plugin id: $id.")
        }
    }

    val inDegree = IntArray(n)
    val outCount = IntArray(n)
    // Reusable per-owner stamp avoids HashSet allocations when deduplicating edges
    // (e.g., if a plugin declares the same dependency in both required and optional lists).
    val edgeStamp = IntArray(n)
    Arrays.fill(edgeStamp, -1)
    var errors: ArrayList<String>? = null

    fun recordError(message: String) {
        val list = errors ?: ArrayList<String>(4).also { errors = it }
        list.add(message)
    }

    fun validateDependencyEdge(
        ownerIdx: Int,
        dep: PluginDependency,
        required: Boolean,
    ) {
        val ownerMeta = candidates[ownerIdx].metadata
        val depIdx = indexById[dep.id]
        if (depIdx == null) {
            if (required) {
                recordError("${ownerMeta.id} requires missing dependency ${dep.id} >= ${dep.version}")
            }
            return
        }

        if (depIdx == ownerIdx) {
            recordError("${ownerMeta.id} cannot depend on itself")
            return
        }

        val depVersion = candidates[depIdx].metadata.version
        if (depVersion < dep.version) {
            val kindLabel = if (required) "REQUIRED" else "OPTIONAL"
            recordError(
                "${ownerMeta.id} requires $kindLabel dependency ${dep.id} >= ${dep.version}, " +
                    "but found $depVersion",
            )
            return
        }

        if (edgeStamp[depIdx] != ownerIdx) {
            edgeStamp[depIdx] = ownerIdx
            outCount[depIdx]++
            inDegree[ownerIdx]++
        }
    }

    for (ownerIdx in 0 until n) {
        val ownerMeta = candidates[ownerIdx].metadata
        for (dep in ownerMeta.requiredDependencies) {
            validateDependencyEdge(ownerIdx, dep, required = true)
        }
        for (dep in ownerMeta.optionalDependencies) {
            validateDependencyEdge(ownerIdx, dep, required = false)
        }
    }

    errors?.let { errorList ->
        throw PluginDependencyException(
            buildString {
                appendLine("Plugin dependency validation failed:")
                for (err in errorList) {
                    append("- ").appendLine(err)
                }
            },
        )
    }

    // Build exact-size outgoing (dependents) and undirected adjacency arrays in a second pass.
    val dependents = Array(n) { IntArray(outCount[it]) }
    val outPos = IntArray(n)
    val undirected = Array(n) { IntArray(outCount[it] + inDegree[it]) }
    val undirectedPos = IntArray(n)

    fun linkEdge(ownerIdx: Int, dep: PluginDependency) {
        val depIdx = indexById[dep.id] ?: return
        if (edgeStamp[depIdx] != ownerIdx) {
            edgeStamp[depIdx] = ownerIdx
            dependents[depIdx][outPos[depIdx]++] = ownerIdx
            undirected[depIdx][undirectedPos[depIdx]++] = ownerIdx
            undirected[ownerIdx][undirectedPos[ownerIdx]++] = depIdx
        }
    }

    Arrays.fill(edgeStamp, -1)
    for (ownerIdx in 0 until n) {
        val ownerMeta = candidates[ownerIdx].metadata
        for (dep in ownerMeta.requiredDependencies) {
            linkEdge(ownerIdx, dep)
        }
        for (dep in ownerMeta.optionalDependencies) {
            linkEdge(ownerIdx, dep)
        }
    }

    // Kahn's topological sort using a primitive IntArray queue (`head` .. `tail`).
    val inDegCopy = inDegree.copyOf()
    val queue = IntArray(n)
    var head = 0
    var tail = 0
    for (i in 0 until n) {
        if (inDegCopy[i] == 0) {
            queue[tail++] = i
        }
    }

    val order = IntArray(n)
    var written = 0
    while (head < tail) {
        val u = queue[head++]
        order[written++] = u
        val adj = dependents[u]
        for (j in adj.indices) {
            val v = adj[j]
            if (--inDegCopy[v] == 0) {
                queue[tail++] = v
            }
        }
    }

    if (written < n) {
        val cycleIds = buildString {
            for (i in 0 until n) {
                if (inDegCopy[i] > 0) {
                    if (isNotEmpty()) append(", ")
                    append(candidates[i].id)
                }
            }
        }
        throw PluginDependencyException("Cyclic plugin dependency detected involving: $cycleIds.")
    }

    // Find connected components via BFS on the undirected graph, then scatter topological
    // indices into each component's exact-size IntArray so every component stays ordered.
    val compId = IntArray(n)
    val visited = BooleanArray(n)
    val bfsQueue = IntArray(n)
    val compSizes = IntArray(n)
    var compCount = 0

    for (start in 0 until n) {
        if (visited[start]) continue
        val currentComp = compCount++
        var bfsHead = 0
        var bfsTail = 0
        visited[start] = true
        compId[start] = currentComp
        bfsQueue[bfsTail++] = start

        while (bfsHead < bfsTail) {
            val u = bfsQueue[bfsHead++]
            compSizes[currentComp]++
            val neighbors = undirected[u]
            for (j in neighbors.indices) {
                val v = neighbors[j]
                if (!visited[v]) {
                    visited[v] = true
                    compId[v] = currentComp
                    bfsQueue[bfsTail++] = v
                }
            }
        }
    }

    val components = Array(compCount) { IntArray(compSizes[it]) }
    val compWrite = IntArray(compCount)
    for (i in 0 until n) {
        val node = order[i]
        val c = compId[node]
        components[c][compWrite[c]++] = node
    }

    return PluginPlan(candidates, order, components, dependents, indexById)
}

/**
 * Returns [startIndex] and all transitive dependents in reverse-dependency order
 * (outermost dependents first, [startIndex] last) via post-order DFS.
 *
 * Example:
 * If `A <- B <- C` (and `A <- C`), calling `collectCascadeOrder(idx(A), dependents)` returns
 * `[idx(C), idx(B), idx(A)]`, ensuring `C` disables before `B`, and `B` before `A`.
 * Iterating that array in reverse during `reload` re-enables `A`, then `B`, then `C`.
 */
internal fun collectCascadeOrder(startIndex: Int, dependents: Array<IntArray>): IntArray {
    val n = dependents.size
    val visited = BooleanArray(n)
    val result = IntArray(n)
    var pos = 0

    fun dfs(u: Int) {
        visited[u] = true
        val adj = dependents[u]
        for (i in adj.indices) {
            val v = adj[i]
            if (!visited[v]) {
                dfs(v)
            }
        }
        result[pos++] = u
    }

    dfs(startIndex)
    return if (pos == n) result else result.copyOf(pos)
}
