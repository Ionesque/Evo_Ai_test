package com.example.data

import com.example.model.EvoAddonPart

data class PartsGraphData(
  val partsById: Map<String, EvoAddonPart>,
  val depthById: Map<String, Int>,
  val columns: List<List<EvoAddonPart>>,
  val dependentsById: Map<String, List<String>>,
  val missingPrereqRefs: Set<String>,
) {
  val rootCount: Int
    get() = partsById.values.count { it.prerequisites.isEmpty() }

  val gatedCount: Int
    get() = partsById.values.count { it.prerequisites.isNotEmpty() }

  fun upstreamChain(partId: String): Set<String> {
    val visited = mutableSetOf<String>()
    val stack = ArrayDeque<String>()
    partsById[partId]?.prerequisites?.forEach { stack.add(it) }
    while (stack.isNotEmpty()) {
      val cur = stack.removeFirst()
      if (!visited.add(cur)) continue
      partsById[cur]?.prerequisites?.forEach { parent ->
        if (parent !in visited) stack.add(parent)
      }
    }
    return visited
  }

  fun downstreamChain(partId: String): Set<String> {
    val visited = mutableSetOf<String>()
    val stack = ArrayDeque<String>()
    dependentsById[partId]?.forEach { stack.add(it) }
    while (stack.isNotEmpty()) {
      val cur = stack.removeFirst()
      if (!visited.add(cur)) continue
      dependentsById[cur]?.forEach { child ->
        if (child !in visited) stack.add(child)
      }
    }
    return visited
  }

  fun missingPrereqsFor(part: EvoAddonPart, installedIds: Set<String>): List<String> =
    part.prerequisites.filterNot { reqId ->
      installedIds.any { it.equals(reqId, ignoreCase = true) }
    }
}

object PartsGraphBuilder {

  fun build(parts: List<EvoAddonPart>): PartsGraphData {
    val byId = linkedMapOf<String, EvoAddonPart>()
    val canonicalByLower = mutableMapOf<String, String>()
    parts.forEach { p ->
      byId[p.id] = p
      canonicalByLower[p.id.lowercase()] = p.id
    }

    val dependents = mutableMapOf<String, MutableList<String>>()
    val missingRefs = linkedSetOf<String>()

    parts.forEach { part ->
      part.prerequisites.forEach { rawReq ->
        val resolved = canonicalByLower[rawReq.lowercase()]
        if (resolved != null) {
          dependents.getOrPut(resolved) { mutableListOf() }.add(part.id)
        } else {
          missingRefs += rawReq
        }
      }
    }

    // Cycle-safe memoized topological depth
    val depthMemo = mutableMapOf<String, Int>()
    val visiting = mutableSetOf<String>()

    fun computeDepth(id: String): Int {
      depthMemo[id]?.let { return it }
      if (!visiting.add(id)) return 0 // Break cycles safely
      val part = byId[id]
      val depth =
        if (part == null || part.prerequisites.isEmpty()) {
          0
        } else {
          val maxParent =
            part.prerequisites.maxOfOrNull { req ->
              val resolved = canonicalByLower[req.lowercase()]
              if (resolved != null) computeDepth(resolved) + 1 else 1
            } ?: 0
          maxParent.coerceAtMost(8)
        }
      visiting.remove(id)
      depthMemo[id] = depth
      return depth
    }

    parts.forEach { computeDepth(it.id) }

    val maxDepth = depthMemo.values.maxOrNull() ?: 0
    val columns =
      (0..maxDepth).map { tier ->
        parts
          .filter { (depthMemo[it.id] ?: 0) == tier }
          .sortedWith(compareBy<EvoAddonPart>({ it.category }, { it.cost ?: Int.MAX_VALUE }, { it.displayName }))
      }.filter { it.isNotEmpty() }

    return PartsGraphData(
      partsById = byId,
      depthById = depthMemo,
      columns = columns,
      dependentsById = dependents.mapValues { it.value.distinct() },
      missingPrereqRefs = missingRefs,
    )
  }
}
