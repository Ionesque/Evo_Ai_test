package com.example.data

import com.example.model.EvoTrackData
import com.example.model.WeatherType

/**
 * Port of Terminal Reality's 1999 `GROUND.CPP` surface type enum, depth encoding,
 * and `CGround::getTypeActions` flag rules.
 */
object GroundTypes {
  const val GROUND_DEFAULT = 0
  const val GROUND_CEMENT = 1
  const val GROUND_DIRT = 2
  const val GROUND_WATER = 3
  const val GROUND_MUD = 4
  const val GROUND_SAND = 5
  const val GROUND_GRASS = 6
  const val GROUND_GRAVEL = 7
  const val GROUND_ICE = 8
  const val GROUND_SNOW = 9
  const val GROUND_METAL = 10
  const val GROUND_WOOD = 11
  const val GROUND_ROCK = 12
  const val GROUND_WATER2 = 13
  const val GROUND_TRAIN_TRACK = 14

  const val CAN_THROW_DIRT = 1
  const val CAN_LEAVE_SKID = 2
  const val CAN_LEAVE_TRACKS = 4
  const val CAN_CAUSE_SMOKE = 8

  /** Encoded marker in `.SDW` indicating full shadow (`0xFFFF`). */
  const val FULL_GROUND_SHADOW = 0xFFFF
  /** `GROUND.CPP` scalar applied to vertices flagged with `FULL_GROUND_SHADOW` (`0.35 * 0.75`). */
  const val FULL_SHADOW_SCALAR = 0.35f * 0.75f
  /** `GROUND.CPP` max depth (ft) for underwater darkening ramp. */
  const val MAX_UNDERWATER_DARKEN_DEPTH_FT = 50.0f

  // GROUND.H fixed-point height, wrapping, and scrub constants
  const val MAX_ALT = 2047
  const val ALT_SCALE = 32
  const val ALT_SCALE_WATER = 128
  const val GROUND_WRAP_SHIFT = 11
  const val SCRUB_NONE = 0
  const val SCRUB_SPARSE = 1
  const val SCRUB_MEDIUM = 2
  const val SCRUB_DENSE = 3

  data class GroundSurfaceInfo(
    val groundType: Int,
    val depth: Int,
    val actionFlags: Int,
    val gripScale: Float,
    val rollingDragScale: Float,
  ) {
    val canThrowDirt: Boolean get() = (actionFlags and CAN_THROW_DIRT) != 0
    val canLeaveSkid: Boolean get() = (actionFlags and CAN_LEAVE_SKID) != 0
    val canLeaveTracks: Boolean get() = (actionFlags and CAN_LEAVE_TRACKS) != 0
    val canCauseSmoke: Boolean get() = (actionFlags and CAN_CAUSE_SMOKE) != 0
  }

  /** Tire tread cut types from `SIM.C::groundTireCF`. */
  enum class TireCutType {
    SHALLOW_CUT,
    MEDIUM_CUT,
    DEEP_CUT,
    STUD_CUT,
  }

  /** Exact `SIM.C::sim()` weather friction scalar (`weatherCF`). */
  fun weatherCf(weather: WeatherType): Float =
    when (weather) {
      WeatherType.RAIN -> 0.8f
      WeatherType.SNOW -> 0.6f
      else -> 1.0f
    }

  /** Exact `SIM.C::groundTireCF` lookup table by ground type and tire tread cut. */
  fun groundTireCf(groundType: Int, cutType: TireCutType = TireCutType.MEDIUM_CUT): Float =
    when (groundType) {
      GROUND_CEMENT ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 1.0f
          TireCutType.MEDIUM_CUT -> 0.9f
          TireCutType.DEEP_CUT -> 0.8f
          TireCutType.STUD_CUT -> 0.7f
        }
      GROUND_DIRT ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.9f
          TireCutType.MEDIUM_CUT -> 1.0f
          TireCutType.DEEP_CUT -> 0.9f
          TireCutType.STUD_CUT -> 0.8f
        }
      GROUND_WATER, GROUND_WATER2 ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.7f
          TireCutType.MEDIUM_CUT -> 0.9f
          TireCutType.DEEP_CUT -> 1.0f
          TireCutType.STUD_CUT -> 0.8f
        }
      GROUND_MUD, GROUND_SAND, GROUND_GRAVEL ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.8f
          TireCutType.MEDIUM_CUT -> 0.9f
          TireCutType.DEEP_CUT -> 1.0f
          TireCutType.STUD_CUT -> 0.9f
        }
      GROUND_GRASS ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.9f
          TireCutType.MEDIUM_CUT -> 1.0f
          TireCutType.DEEP_CUT -> 0.9f
          TireCutType.STUD_CUT -> 0.9f
        }
      GROUND_ICE ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.6f
          TireCutType.MEDIUM_CUT -> 0.8f
          TireCutType.DEEP_CUT -> 0.8f
          TireCutType.STUD_CUT -> 1.0f
        }
      GROUND_SNOW ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.6f
          TireCutType.MEDIUM_CUT -> 0.8f
          TireCutType.DEEP_CUT -> 0.9f
          TireCutType.STUD_CUT -> 1.0f
        }
      GROUND_METAL ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.9f
          TireCutType.MEDIUM_CUT -> 1.0f
          TireCutType.DEEP_CUT -> 0.9f
          TireCutType.STUD_CUT -> 0.6f
        }
      GROUND_WOOD ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.9f
          TireCutType.MEDIUM_CUT -> 1.0f
          TireCutType.DEEP_CUT -> 0.9f
          TireCutType.STUD_CUT -> 0.8f
        }
      GROUND_ROCK ->
        when (cutType) {
          TireCutType.SHALLOW_CUT -> 0.8f
          TireCutType.MEDIUM_CUT -> 0.9f
          TireCutType.DEEP_CUT -> 1.0f
          TireCutType.STUD_CUT -> 0.7f
        }
      else -> 1.0f
    }

  /**
   * Decodes raw `.TEX`/`.CLR` ground type (where `type % 100` stores depth in original MTM/Evo)
   * and returns the packed 1999 `getTypeActions` integer plus exact `SIM.C::groundTypeCF` multipliers.
   */
  fun resolveActions(
    rawGroundType: Int,
    weather: WeatherType = WeatherType.CLEAR,
    isOnFrozenWater: Boolean = false,
  ): GroundSurfaceInfo {
    val safeRaw = if (rawGroundType < 0) GROUND_DEFAULT else rawGroundType
    var depth = safeRaw - ((safeRaw / 100) * 100)
    var baseType = safeRaw - depth

    // Handle direct unscaled enum values (0..14) as well as 100-stepped values (e.g. 200 = dirt)
    val effectiveType =
      when {
        isOnFrozenWater -> GROUND_ICE
        baseType >= 100 -> baseType / 100
        else -> {
          depth = 0
          safeRaw
        }
      }

    var flags =
      when (effectiveType) {
        GROUND_CEMENT -> CAN_LEAVE_SKID or CAN_CAUSE_SMOKE
        GROUND_DIRT -> CAN_THROW_DIRT or CAN_LEAVE_TRACKS or CAN_CAUSE_SMOKE
        GROUND_WATER, GROUND_WATER2 -> CAN_THROW_DIRT
        GROUND_MUD -> CAN_THROW_DIRT or CAN_LEAVE_TRACKS
        GROUND_SAND -> CAN_THROW_DIRT or CAN_CAUSE_SMOKE
        GROUND_GRASS -> CAN_THROW_DIRT or CAN_LEAVE_TRACKS
        GROUND_GRAVEL -> CAN_THROW_DIRT or CAN_LEAVE_TRACKS
        GROUND_SNOW -> CAN_THROW_DIRT or CAN_LEAVE_TRACKS
        GROUND_ICE, GROUND_METAL, GROUND_WOOD, GROUND_ROCK -> 0
        else -> CAN_LEAVE_TRACKS
      }

    if (weather == WeatherType.SNOW) {
      // GROUND.CPP line 6358: Always leave tire tracks on snow
      flags = flags or CAN_LEAVE_TRACKS
    }

    // GROUND.CPP line 6366: Divide depth by 2 for 4x4 Evo tire sizes
    val evoDepth = depth / 2

    // Exact SIM.C::groundTypeCF() values (lines 714–790)
    val (cfScale, drag) =
      when (effectiveType) {
        GROUND_CEMENT -> 1.0f to 0.90f
        GROUND_DIRT -> 0.9f to 1.00f
        GROUND_WATER, GROUND_WATER2 -> 0.5f to 1.48f
        GROUND_MUD -> 0.5f to 1.65f
        GROUND_SAND -> 0.7f to 1.38f
        GROUND_GRASS -> 0.7f to 1.12f
        GROUND_GRAVEL -> 0.6f to 1.08f
        GROUND_ICE -> 0.3f to 0.75f
        GROUND_SNOW -> 0.5f to 1.25f
        GROUND_METAL -> 0.8f to 0.88f
        GROUND_WOOD -> 0.8f to 0.95f
        GROUND_ROCK -> 0.6f to 1.00f
        else -> 1.0f to 1.00f
      }

    return GroundSurfaceInfo(
      groundType = effectiveType,
      depth = evoDepth,
      actionFlags = flags,
      gripScale = cfScale * weatherCf(weather),
      rollingDragScale = drag,
    )
  }

  /** Packs `(groundType, depth, actionFlags)` in the exact bit layout returned by `CGround::getTypeActions`. */
  fun packTypeActions(info: GroundSurfaceInfo): Int =
    (info.actionFlags and 0xFF) or ((info.depth and 0xFF) shl 8) or (info.groundType shl 16)

  /** Best-effort lookup of tile surface type from texture filename/flags when a track uses `.TEX`. */
  fun inferGroundTypeForTile(
    track: EvoTrackData,
    tileX: Int,
    tileZ: Int,
    terrainHeightFt: Float,
    weather: WeatherType,
  ): GroundSurfaceInfo {
    val waterH = track.waterHeightFt
    val hasWater = track.hasActiveWaterPlane && waterH != null
    val isFrozenWater = weather == WeatherType.SNOW && hasWater && terrainHeightFt <= (waterH + 0.08f)
    if (isFrozenWater) {
      return resolveActions(GROUND_ICE, weather = weather, isOnFrozenWater = true)
    }
    if (hasWater && terrainHeightFt < waterH - 0.35f) {
      return resolveActions(GROUND_WATER, weather = weather, isOnFrozenWater = false)
    }

    val terrain = track.terrainData ?: return resolveActions(GROUND_DIRT, weather)
    val clrIdx = terrain.clrIndexAt(tileX, tileZ)
    val entry = terrain.texEntries.getOrNull(clrIdx)
    val inferredType =
      if (entry != null) {
        val name = entry.fileName.lowercase()
        when {
          name.contains("ice") -> GROUND_ICE
          name.contains("snow") -> GROUND_SNOW
          name.contains("mud") || name.contains("swamp") -> GROUND_MUD
          name.contains("sand") || name.contains("dune") || name.contains("beach") -> GROUND_SAND
          name.contains("gravel") || name.contains("pebble") -> GROUND_GRAVEL
          name.contains("asph") || name.contains("road") || name.contains("cem") || name.contains("conc") || name.contains("pave") -> GROUND_CEMENT
          name.contains("grass") || name.contains("field") || name.contains("meadow") || name.contains("moss") -> GROUND_GRASS
          name.contains("rock") || name.contains("stone") || name.contains("cliff") -> GROUND_ROCK
          name.contains("wood") || name.contains("plank") || name.contains("bridge") -> GROUND_WOOD
          name.contains("metal") || name.contains("steel") || name.contains("grate") -> GROUND_METAL
          name.contains("water") || name.contains("river") || name.contains("pond") -> GROUND_WATER
          name.contains("track") || name.contains("rail") -> GROUND_TRAIN_TRACK
          else -> GROUND_DIRT
        }
      } else {
        GROUND_DIRT
      }

    return resolveActions(inferredType, weather = weather, isOnFrozenWater = false)
  }

  /**
   * Computes vertex darkening scalar for underwater vertices matching `GROUND.CPP::normalize`:
   * linear fade over 50 ft below water surface.
   */
  fun underwaterTintScalar(heightFt: Float, waterHeightFt: Float?): Float {
    if (waterHeightFt == null || heightFt >= waterHeightFt) return 1.0f
    val depth = (waterHeightFt - heightFt).coerceIn(0f, MAX_UNDERWATER_DARKEN_DEPTH_FT)
    val t = 1.0f - (depth / MAX_UNDERWATER_DARKEN_DEPTH_FT)
    return 0.35f + 0.65f * t
  }
}
