package com.example.data

import com.example.model.Vec3
import kotlin.math.max
import kotlin.math.min

/**
 * Retail Build 47 truck model conventions, light offsets, default light specs,
 * stock part visibility list, and dimension helpers ported from `TRUCK.H` and `TRUCK.C`.
 *
 * Note: `.TRK` file parsing lived in `VEHICLE.CPP::loadStaticFileStream()` rather than `TRUCK.C`.
 */
object SimTruckSpecs {
  // TRUCK.H detail-level constants
  const val MAX_TRUCK_DETAIL_LEVELS = 3
  const val MAX_TIRE_DETAIL_LEVELS = 3

  const val DETAIL_LOW = 0
  const val DETAIL_MEDIUM = 1
  const val DETAIL_HIGH = 2

  // TRUCK.H body style defines
  const val BODY_FORD = 0
  const val BODY_CHEVY = 1
  const val BODY_DODGE = 2

  // TRUCK.C light type codes (matches TruckLightDef.defaultTintForType)
  const val TRUCK_LIGHT_HEAD = 0
  const val TRUCK_LIGHT_BRAKE = 1
  const val TRUCK_LIGHT_PARKING = 2
  const val TRUCK_LIGHT_FOG = 3
  const val TRUCK_LIGHT_OTHER = 4
  const val TRUCK_LIGHT_REVERSE = 5

  // TRUCK.C::addTruckHeadLight() & defaultTruckLights() defaults
  const val HEADLIGHT_CONE_LENGTH_FT = 75.0f
  const val HEADLIGHT_MODEL_CONE_BASE_RADIUS_FT = 0.65f
  const val HEADLIGHT_DEFAULT_CONE_BASE_RADIUS_FT = 0.70f
  const val HEADLIGHT_CONE_RIM_RADIUS_FT = 11.0f
  const val HEADLIGHT_PITCH_DEG = -10.0f
  const val HEADLIGHT_DEFAULT_SOURCE_RADIUS_FT = 1.25f
  const val HEADLIGHT_CONE_TEXTURE = "lgtcnew1.raw"
  const val HEADLIGHT_SOURCE_TEXTURE = "lgtsrcw1.raw"

  const val BRAKELIGHT_DEFAULT_RADIUS_FT = 0.8f
  const val BRAKELIGHT_LEFT_HEADING_DEG = 195.0f
  const val BRAKELIGHT_RIGHT_HEADING_DEG = 165.0f
  const val BRAKELIGHT_CONE_TEXTURE = "lgtcner1.raw"
  const val BRAKELIGHT_SOURCE_TEXTURE = "lgtsrcr1.raw"

  // TRUCK.C::addTruckFogLight() constants
  const val FOG_LIGHT_Z_BIAS_FT = 0.01f
  const val FOG_LIGHT_RADIUS_SCALE = 1.5f
  const val FOG_SQUARE_ASPECT_THRESHOLD = 4.0f / 3.0f
  const val FOG_TEXTURE_SQUARE = "FogS.raw"
  const val FOG_TEXTURE_ROUND = "FogR.raw"

  /** Exact 21 stock part names enabled by `TRUCK.C::resetTruckModelParts()`. */
  val STOCK_BODY_PARTS: List<String> =
    listOf(
      "BEDCOVR",
      "BODY",
      "BUMPERF",
      "BUMPERR",
      "CLADFR",
      "CLADLT",
      "CLADRR",
      "CLADRT",
      "GLASSE",
      "MIRRORL",
      "MIRRORR",
      "UNDBODY",
      "WIPERLT",
      "WIPERRR",
      "WIPERRT",
      "XHAUST",
      "RFRACK",
      "SPARE",
      "SPARE2",
      "STEPS",
      "SUPPORT",
    )

  /** Additional interior parts enabled only on [DETAIL_HIGH]. */
  val HIGH_DETAIL_INTERIOR_PARTS: Set<String> = setOf("COCKPIT", "GLASSI")

  /**
   * Anti-z-fighting translation offsets from `TRUCK.C::setupTruckModelLightParts()`.
   * Returns `Vec3(0f, 0f, 0f)` for unrecognized part names.
   */
  fun lightPartOffset(partName: String): Vec3 =
    when (partName.trim().uppercase()) {
      "LIGHTBC" -> Vec3(0.0f, 0.0f, -0.04f)
      "LIGHTBL" -> Vec3(-0.02f, 0.0f, -0.04f)
      "LIGHTBR" -> Vec3(0.02f, 0.0f, -0.04f)
      "LIGHTFL", "LIGHTFR" -> Vec3(0.0f, 0.0f, 0.02f)
      "LIGHTHL" -> Vec3(-0.02f, 0.0f, 0.04f)
      "LIGHTHR" -> Vec3(0.02f, 0.0f, 0.04f)
      "LIGHTRL" -> Vec3(-0.02f, 0.0f, -0.04f)
      "LIGHTRR" -> Vec3(0.02f, 0.0f, -0.04f)
      else -> Vec3(0.0f, 0.0f, 0.0f)
    }

  /** Selects fog-light sprite texture from bezel aspect ratio (`TRUCK.C::addTruckFogLight`). */
  fun fogLightTextureForAspect(xyRatio: Float): String =
    if (xyRatio >= FOG_SQUARE_ASPECT_THRESHOLD) FOG_TEXTURE_SQUARE else FOG_TEXTURE_ROUND

  /** Fog-light sprite radius scaled from half-width (`TRUCK.C::addTruckFogLight`). */
  fun fogLightRadiusFt(halfWidthFt: Float): Float = halfWidthFt * FOG_LIGHT_RADIUS_SCALE

  /**
   * Returns true if a truck body part name should be enabled on a stock truck at [detailLevel],
   * matching `TRUCK.C::resetTruckModelParts()`.
   */
  fun isStockPartVisible(partName: String, detailLevel: Int): Boolean {
    val upper = partName.trim().uppercase()
    if (detailLevel == DETAIL_HIGH && upper in HIGH_DETAIL_INTERIOR_PARTS) return true
    val suffix = if (detailLevel == DETAIL_LOW) "L" else ""
    return STOCK_BODY_PARTS.any { upper == "$it$suffix" }
  }

  /** `TRUCK.C::getTruckTotalLength()` — combined body + tire bounds in feet. */
  fun totalLengthFt(
    bodyMinZ: Float,
    bodyMaxZ: Float,
    frontRightStaticZ: Float,
    rearRightStaticZ: Float,
    tireRadiusFt: Float,
  ): Float {
    val tireMaxZ = frontRightStaticZ + tireRadiusFt
    val tireMinZ = rearRightStaticZ - tireRadiusFt
    val maxZ = max(tireMaxZ, bodyMaxZ)
    val minZ = min(tireMinZ, bodyMinZ)
    return maxZ + (-minZ)
  }

  /**
   * `TRUCK.C::getTruckTotalWidth()` — includes original MTM1 `width == 4.0 -> -1.0` correction.
   */
  fun totalWidthFt(
    frontRightStaticX: Float,
    tireWidthFt: Float,
    truckVersion: Int = 2,
  ): Float {
    val tireWidthCorrection = if (truckVersion == 1 && tireWidthFt == 4.0f) -1.0f else 0.0f
    return (frontRightStaticX * 2.0f) + tireWidthFt + tireWidthCorrection
  }

  /** `TRUCK.C::getTruckTotalHeight()` — from bottom of front tire to top of body in feet. */
  fun totalHeightFt(
    bodyMaxY: Float,
    frontRightStaticY: Float,
    tireRadiusFt: Float,
  ): Float = bodyMaxY - frontRightStaticY + tireRadiusFt

  /** `TRUCK.C::getTruckWheelbase()` — distance between front and rear axles in feet. */
  fun wheelbaseFt(
    frontRightStaticZ: Float,
    rearRightStaticZ: Float,
  ): Float = frontRightStaticZ + (-rearRightStaticZ)
}
