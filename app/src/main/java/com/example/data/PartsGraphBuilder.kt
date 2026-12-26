package com.example.data

import com.example.model.EvoAddonPart
import com.example.model.PrereqExpr
import com.example.parser.PrerequisiteExpressionParser

data class DependentLink(
  val targetId: String,
  val isStrictlyRequired: Boolean,
)

data class PartsGraphData(
  val partsById: Map<String, EvoAddonPart>,
  val canonicalByLower: Map<String, String>,
  val depthById: Map<String, Int>,
  val columns: List<List<EvoAddonPart>>,
  val dependentsById: Map<String, List<String>>,
  val dependentLinksById: Map<String, List<DependentLink>>,
  val missingPrereqRefs: Set<String>,
) {
  val rootCount: Int
    get() = partsById.values.count { it.prerequisiteExpr == null && it.prerequisites.isEmpty() }

  val gatedCount: Int
    get() = partsById.values.count { it.prerequisiteExpr != null || it.prerequisites.isNotEmpty() }

  fun findPart(code: String): EvoAddonPart? =
    partsById[code] ?: canonicalByLower[code.lowercase()]?.let { partsById[it] }

  fun isInstalled(code: String, installedIds: Set<String>): Boolean =
    installedIds.any { it.equals(code, ignoreCase = true) }

  fun isUnlocked(part: EvoAddonPart, installedIds: Set<String>): Boolean {
    val expr = part.prerequisiteExpr
    if (expr != null) return PrerequisiteExpressionParser.evaluate(expr, installedIds)
    return part.prerequisites.all { isInstalled(it, installedIds) }
  }

  fun activeConflictsFor(part: EvoAddonPart, installedIds: Set<String>): List<String> =
    part.incompatibles.filter { isInstalled(it, installedIds) }

  fun missingPrereqsFor(part: EvoAddonPart, installedIds: Set<String>): List<String> =
    if (isUnlocked(part, installedIds)) {
      emptyList()
    } else {
      part.prerequisites.filterNot { isInstalled(it, installedIds) }
    }

  fun upstreamChain(partId: String): Set<String> {
    val visited = mutableSetOf<String>()
    val stack = ArrayDeque<String>()
    findPart(partId)?.prerequisites?.forEach { stack.add(it) }
    while (stack.isNotEmpty()) {
      val cur = stack.removeFirst()
      val canonical = canonicalByLower[cur.lowercase()] ?: cur
      if (!visited.add(canonical)) continue
      findPart(canonical)?.prerequisites?.forEach { parent ->
        val pCan = canonicalByLower[parent.lowercase()] ?: parent
        if (pCan !in visited) stack.add(pCan)
      }
    }
    return visited
  }

  fun downstreamChain(partId: String): Set<String> {
    val visited = mutableSetOf<String>()
    val stack = ArrayDeque<String>()
    val startKey = canonicalByLower[partId.lowercase()] ?: partId
    dependentsById[startKey]?.forEach { stack.add(it) }
    while (stack.isNotEmpty()) {
      val cur = stack.removeFirst()
      if (!visited.add(cur)) continue
      dependentsById[cur]?.forEach { child ->
        if (child !in visited) stack.add(child)
      }
    }
    return visited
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
    val dependentLinks = mutableMapOf<String, MutableList<DependentLink>>()
    val missingRefs = linkedSetOf<String>()

    parts.forEach { part ->
      part.prerequisites.forEach { rawReq ->
        val resolved = canonicalByLower[rawReq.lowercase()]
        if (resolved != null) {
          dependents.getOrPut(resolved) { mutableListOf() }.add(part.id)
          val strictlyReq = isStrictlyRequiredIn(part.prerequisiteExpr, resolved)
          dependentLinks.getOrPut(resolved) { mutableListOf() }.add(
            DependentLink(targetId = part.id, isStrictlyRequired = strictlyReq),
          )
        } else {
          missingRefs += rawReq
        }
      }
    }

    val depthMemo = mutableMapOf<String, Int>()
    val visiting = mutableSetOf<String>()

    fun computeDepth(id: String): Int {
      depthMemo[id]?.let { return it }
      if (!visiting.add(id)) return 0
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
      canonicalByLower = canonicalByLower,
      depthById = depthMemo,
      columns = columns,
      dependentsById = dependents.mapValues { it.value.distinct() },
      dependentLinksById = dependentLinks.mapValues { it.value.distinctBy { l -> l.targetId } },
      missingPrereqRefs = missingRefs,
    )
  }

  /**
   * Determines whether [code] must be installed (i.e. removing it makes [expr] strictly false),
   * vs being one alternative inside an OR branch.
   */
  private fun isStrictlyRequiredIn(expr: PrereqExpr?, code: String): Boolean {
    if (expr == null) return false
    return when (expr) {
      is PrereqExpr.PartRef -> expr.code.equals(code, ignoreCase = true)
      is PrereqExpr.And -> expr.terms.any { isStrictlyRequiredIn(it, code) }
      is PrereqExpr.Or -> expr.terms.all { isStrictlyRequiredIn(it, code) }
    }
  }
}
