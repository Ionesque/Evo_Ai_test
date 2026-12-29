package com.example.data

import kotlin.math.PI
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Exact default vehicle constants and helper formulas from Terminal Reality's
 * 1999/2000 `VEHICLE.H` and `VEHICLE.CPP::setupDefault()`.
 */
object SimVehicleDefaults {
  // VEHICLE.H defines
  const val MAX_CHECKPOINTS = 32
  const val MAX_LAPS = 20
  const val MAX_TRUCK_LIGHTS = 14
  const val MAX_TRUCK_COLORS = 16
  const val MAX_TRUCK_STOCK_PARTS = 20
  const val MAX_GEARS = 10
  const val TRKFILE_VERSION = 6

  const val CG_HEIGHT_FT = 2.685f
  const val TORQUE_BOOST = 1.5f

  // VEHICLE.CPP::setupDefault() geometry & mass defaults
  const val TIRE_WIDTH_FT = 1.25f
  const val TIRE_RADIUS_FT = 1.9f
  const val TIRE_CF = 1.75f
  const val FRONT_AXLE_Z_FT = 5.67f
  const val REAR_AXLE_Z_FT = -4.0f
  const val AXLE_HALF_TRACK_FT = 4.0f
  const val AXLE_Y_FT = -4.0f
  const val FRONT_AXLE_WEIGHT_LBS = 500.0f
  const val REAR_AXLE_WEIGHT_LBS = 500.0f
  const val DRY_WEIGHT_LBS = 3000.0f
  const val FRONT_AXLE_IXX = 3750.0f
  const val REAR_AXLE_IXX = 7500.0f
  const val FRONT_TORQUE_PCT = 0.2f
  const val REAR_TORQUE_PCT = 0.8f
  const val DAMPING_FRICTION_LBS = 10.0f

  // VEHICLE.CPP::setupDefault() transmission defaults
  const val FINAL_DRIVE_RATIO = 5.86f
  const val AXLE_RATIO = 1.0f
  const val XFR_LOW_RATIO = 2.72f

  /** Exact `xm.gear_ratio[1..9]` (Park, Reverse, Neutral, 1st..6th) from `VEHICLE.CPP`. */
  val DEFAULT_GEAR_RATIOS_1_TO_9 =
    floatArrayOf(
      0.000f, // 1: Park
      -2.20f, // 2: Reverse
      0.000f, // 3: Neutral
      4.010f, // 4: 1st
      2.320f, // 5: 2nd
      1.400f, // 6: 3rd
      1.000f, // 7: 4th
      0.730f, // 8: 5th
      0.400f, // 9: 6th
    )

  /** Exact `xm.gearInertia[1..9]` (Park, Reverse, Neutral, 1st..6th) from `VEHICLE.CPP`. */
  val DEFAULT_GEAR_INERTIAS_1_TO_9 =
    floatArrayOf(
      0.000f, // 1: Park
      1.300f, // 2: Reverse
      0.000f, // 3: Neutral
      1.100f, // 4: 1st
      0.900f, // 5: 2nd
      0.700f, // 6: 3rd
      0.500f, // 7: 4th
      0.300f, // 8: 5th
      0.100f, // 9: 6th
    )

  // VEHICLE.CPP::setupDefault() aero & inertia defaults
  const val REF_AREA_SIDE_SQFT = 125.0f
  const val REF_AREA_PLANFORM_SQFT = 150.0f
  const val REF_AREA_FRONTAL_SQFT = 75.0f
  const val CD = 1.5f
  const val CL = 1.5f
  const val CY = 5.0f
  const val CLP = -0.2f
  const val CMQ = -0.2f
  const val CNR = -0.4f
  const val IXX = 2500.0f
  const val IYY = 2500.0f
  const val IZZ = 3750.0f
  const val CG_OFFSET_Y_FT = 0.5f
  const val STEERING_SCALER = 0.4f
  const val MAX_BRAKE_FORCE_PCT = 1.0f
  const val BRAKE_BALANCE = 0.5f
  const val VISUAL_TRACK_SCALAR = 1.05f
  const val MTM_MAX_WHEELBASE_FT = 11.6f

  // VEHICLE.CPP::setupDefault() & setupPerformanceParts() headlight projection defaults
  const val DEFAULT_LIGHT_INTENSITY = 3.5f
  const val DEFAULT_LIGHT_FALLOFF_FT = 125.0f
  const val DEFAULT_LIGHT_FOV_DEG = 80.0f

  data class GroundLightParams(
    val intensity: Float,
    val falloffFt: Float,
    val fovDeg: Float,
    val zoom: Float,
  )

  /** Exact `VEHICLE.CPP::setupDefault()` / `setSuspension()` damping formula. */
  fun dampingCoeffForSpringRate(springRate: Float): Float =
    3.5f * sqrt(springRate.coerceAtLeast(0f))

  /**
   * Returns `xm.gearInertia` for the active drive gear (`-1` = Reverse, `0` = Neutral, `1..6` = Forward).
   * Uses parsed `.TRK` values when aligned with `1..9` (`size >= 9`) or `1..N`, falling back to `VEHICLE.CPP` defaults.
   */
  fun gearInertiaForGearIndex(gearIndex: Int, parsedInertias: List<Float> = emptyList()): Float {
    val slot =
      when {
        gearIndex < 0 -> 2 // Reverse
        gearIndex == 0 -> 3 // Neutral
        else -> (3 + gearIndex).coerceIn(4, 9) // 1st..6th
      }
    if (parsedInertias.isNotEmpty()) {
      val idx =
        when {
          gearIndex < 0 -> 1 // Reverse
          gearIndex == 0 -> 2 // Neutral
          else -> (2 + gearIndex).coerceIn(3, parsedInertias.size - 1)
        }
      if (idx in parsedInertias.indices) {
        val v = parsedInertias[idx]
        if (v >= 0f) return v
      }
    }
    return DEFAULT_GEAR_INERTIAS_1_TO_9[slot - 1]
  }

  /**
   * Direct port of `VEHICLE.CPP::setupPerformanceParts()` ground headlight projection math.
   */
  fun groundLightParams(
    drivingLights: Boolean,
    fogLightsBushBar: Boolean,
    fogLightsRoof: Boolean,
  ): GroundLightParams {
    var intensity = DEFAULT_LIGHT_INTENSITY
    var falloff = DEFAULT_LIGHT_FALLOFF_FT
    var fov = DEFAULT_LIGHT_FOV_DEG
    if (drivingLights) {
      intensity += 0.5f
      falloff += 25.0f
      fov += 10.0f
    }
    if (fogLightsBushBar) {
      intensity += 0.5f
      falloff += 25.0f
      fov += 5.0f
    }
    if (fogLightsRoof) {
      intensity += 0.5f
      falloff += 25.0f
      fov += 5.0f
    }
    val zoom = 1.0f / tan(((fov * 0.5f) * PI / 180.0)).toFloat()
    return GroundLightParams(intensity = intensity, falloffFt = falloff, fovDeg = fov, zoom = zoom)
  }
}
