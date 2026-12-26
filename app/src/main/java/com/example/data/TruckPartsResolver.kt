package com.example.data

import com.example.model.EvoAddonPart
import com.example.model.EvoPartsCatalog
import com.example.model.EvoSubMesh
import com.example.model.EvoTruckSpec

import com.example.model.isFogLightPartName

data class UnavailableTruckPart(
  val part: EvoAddonPart,
  val reason: String,
)

data class TruckPartsResolution(
  val hasPartsCatalog: Boolean,
  val bodySubMeshNames: List<String>,
  val autoEnabledSubMeshNames: List<String>,
  val controlledSubMeshNames: List<String>,
  val availableParts: List<EvoAddonPart>,
  val availableModelParts: List<EvoAddonPart>,
  val availableTireParts: List<EvoAddonPart>,
  val availableLightingParts: List<EvoAddonPart> = emptyList(),
  val unavailableParts: List<UnavailableTruckPart>,
  val equippedPartIds: Set<String>,
  val activeTireModelOverride: String?,
  val enabledSubMeshIndices: Set<Int>,
) {
  fun isPartEquipped(partId: String): Boolean =
    equippedPartIds.any { it.equals(partId, ignoreCase = true) }
}

/**
 * Resolves which `parts.txt` addon parts are available for a loaded truck based on the
 * part names present inside its `.SMF`/`.BIN` body model:
 * - A non-tire part with assigned `Models` (e.g. `MudFlaps -> MUDFLPS`, `Bushguard -> BUSHBAR`)
 *   is available only if at least one of its `Models` exists as a part in the loaded truck model.
 * - Any submesh in the truck model whose name is NOT referenced by `parts.txt` is automatically enabled.
 * - Tire parts are the exception: they do not require a submesh inside the body SMF; when equipped,
 *   their `Models` prefix (e.g. `31x10_`) completely replaces the tire model specified in the `.TRK`.
 */
object TruckPartsResolver {

  fun isTirePart(part: EvoAddonPart): Boolean =
    part.category.equals("Tires", ignoreCase = true) ||
      part.models.any { it.endsWith("_") }

  fun isLightingUpgradePart(part: EvoAddonPart): Boolean =
    !isTirePart(part) &&
      part.models.isEmpty() &&
      (part.category.equals("Lights", ignoreCase = true) || part.id.contains("light", ignoreCase = true))

  fun resolve(
    spec: EvoTruckSpec,
    truckFileName: String,
    bodySubMeshes: List<EvoSubMesh>,
    partsCatalog: EvoPartsCatalog?,
    equippedOverrideIds: Set<String>?,
  ): TruckPartsResolution {
    val subMeshNames = bodySubMeshes.map { it.name.trim() }
    val subMeshNamesLower = subMeshNames.map { it.lowercase() }.toSet()

    if (partsCatalog == null || partsCatalog.parts.isEmpty()) {
      return TruckPartsResolution(
        hasPartsCatalog = false,
        bodySubMeshNames = subMeshNames,
        autoEnabledSubMeshNames = subMeshNames.distinct(),
        controlledSubMeshNames = emptyList(),
        availableParts = emptyList(),
        availableModelParts = emptyList(),
        availableTireParts = emptyList(),
        availableLightingParts = emptyList(),
        unavailableParts = emptyList(),
        equippedPartIds = (equippedOverrideIds ?: spec.stockParts.toSet()),
        activeTireModelOverride = null,
        enabledSubMeshIndices = bodySubMeshes.indices.toSet(),
      )
    }

    val truckIdentifiers =
      setOfNotNull(
        truckFileName.substringBeforeLast('.').trim().takeIf { it.isNotEmpty() },
        spec.name.trim().takeIf { it.isNotEmpty() },
        spec.modelRef?.trim()?.takeIf { it.isNotEmpty() },
      ).map { it.lowercase() }.toSet()

    // Non-tire model tokens mentioned anywhere in parts.txt (e.g. MUDFLPS, BUSHBAR, FOGB1, SKID, ...)
    val partsByModelTokenLower = mutableMapOf<String, MutableList<EvoAddonPart>>()
    for (part in partsCatalog.parts) {
      if (!isTirePart(part)) {
        for (modelToken in part.models) {
          partsByModelTokenLower.getOrPut(modelToken.trim().lowercase()) { mutableListOf() }.add(part)
        }
      }
    }

    val available = mutableListOf<EvoAddonPart>()
    val unavailable = mutableListOf<UnavailableTruckPart>()

    for (part in partsCatalog.parts) {
      val incompatMatch =
        part.incompatibleTrucks.firstOrNull { ex ->
          ex.lowercase() in truckIdentifiers
        }
      if (incompatMatch != null) {
        unavailable += UnavailableTruckPart(part, "Excluded for truck $incompatMatch")
        continue
      }

      if (isTirePart(part)) {
        available += part
      } else if (part.models.isNotEmpty()) {
        val matchedModel =
          part.models.any { token -> token.trim().lowercase() in subMeshNamesLower } ||
            (part.id.equals("FogLights", ignoreCase = true) && subMeshNames.any { isFogLightPartName(it) })
        if (matchedModel) {
          available += part
        } else {
          unavailable +=
            UnavailableTruckPart(
              part = part,
              reason = "Model missing ${part.models.joinToString("/")}",
            )
        }
      } else {
        available += part
      }
    }

    val availableByLower = available.associateBy { it.id.lowercase() }

    // Default equipped set starts from the truck's `.TRK` stockParts that are available on this model
    val rawEquipped = equippedOverrideIds ?: spec.stockParts.toSet()
    val canonicalEquipped =
      rawEquipped
        .mapNotNull { id -> availableByLower[id.lowercase()]?.id }
        .toCollection(linkedSetOf())
    val equippedLower = canonicalEquipped.map { it.lowercase() }.toSet()

    // Auto-enabled vs parts.txt-controlled SMF submeshes
    val autoEnabledNames = mutableListOf<String>()
    val controlledNames = mutableListOf<String>()
    val enabledIndices = mutableSetOf<Int>()

    bodySubMeshes.forEachIndexed { idx, mesh ->
      val key = mesh.name.trim().lowercase()
      val controllingParts = partsByModelTokenLower[key]
      if (controllingParts.isNullOrEmpty()) {
        // Submesh is not mentioned in parts.txt -> automatically enabled
        autoEnabledNames += mesh.name
        enabledIndices += idx
      } else {
        controlledNames += mesh.name
        val isPartActive = controllingParts.any { p -> p.id.lowercase() in equippedLower }
        if (isPartActive) {
          enabledIndices += idx
        }
      }
    }

    val availableModelParts = available.filter { !isTirePart(it) && it.models.isNotEmpty() }
    val availableTireParts = available.filter { isTirePart(it) && it.models.isNotEmpty() }
    val availableLightingParts = available.filter { isLightingUpgradePart(it) }

    // Equipped tire part completely replaces spec.tireModelRef with its model prefix (e.g. 31x10_)
    val equippedTireOverride =
      availableTireParts
        .lastOrNull { it.id.lowercase() in equippedLower }
        ?.models
        ?.firstOrNull()

    return TruckPartsResolution(
      hasPartsCatalog = true,
      bodySubMeshNames = subMeshNames,
      autoEnabledSubMeshNames = autoEnabledNames.distinct(),
      controlledSubMeshNames = controlledNames.distinct(),
      availableParts = available,
      availableModelParts = availableModelParts,
      availableTireParts = availableTireParts,
      availableLightingParts = availableLightingParts,
      unavailableParts = unavailable,
      equippedPartIds = canonicalEquipped,
      activeTireModelOverride = equippedTireOverride,
      enabledSubMeshIndices = enabledIndices,
    )
  }
}
