package com.example.render

import com.example.model.TimeOfDay
import com.example.model.WeatherType
import kotlin.math.sqrt

/**
 * Pure math helpers for projecting the player vehicle's articulated 3D mesh
 * onto the local terrain plane along the scene sun direction.
 */
object PlayerShadowMath {
  // Shared with uLightDir in EvoGlViewport.kt
  const val SUN_DIR_X = 0.55f
  const val SUN_DIR_Y = 0.85f
  const val SUN_DIR_Z = 0.45f

  /** Height bias in world units to avoid z-fighting against terrain triangles. */
  const val SHADOW_PLANE_BIAS_WORLD = 0.0020f

  /** Minimum allowed dot(N, L) before skipping projection to prevent blow-ups on vertical cliffs. */
  private const val MIN_DOT_NL = 0.15f

  /**
   * Computes a unit upward terrain normal from world-space height slopes `dy/dx` and `dy/dz`.
   */
  fun computeTerrainNormal(dyDx: Float, dyDz: Float): Triple<Float, Float, Float> {
    val nx = -dyDx
    val ny = 1.0f
    val nz = -dyDz
    val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
    return Triple(nx / len, ny / len, nz / len)
  }

  /**
   * Writes a column-major 4x4 directional planar shadow projection matrix into [out]
   * projecting points onto the plane `nx*x + ny*y + nz*z + planeD = 0` along light vector
   * `(lx, ly, lz, 0)` (pointing *toward* the light).
   *
   * Returns `false` if the light is nearly parallel to or behind the plane.
   */
  fun buildPlanarShadowMatrix(
    out: FloatArray,
    nx: Float,
    ny: Float,
    nz: Float,
    planeD: Float,
    lx: Float = SUN_DIR_X,
    ly: Float = SUN_DIR_Y,
    lz: Float = SUN_DIR_Z,
  ): Boolean {
    val lLen = sqrt(lx * lx + ly * ly + lz * lz)
    if (lLen < 1e-5f) return false
    val nlx = lx / lLen
    val nly = ly / lLen
    val nlz = lz / lLen

    val dot = nx * nlx + ny * nly + nz * nlz
    if (dot <= MIN_DOT_NL) return false

    // Column 0
    out[0] = dot - nlx * nx
    out[1] = -nly * nx
    out[2] = -nlz * nx
    out[3] = 0f

    // Column 1
    out[4] = -nlx * ny
    out[5] = dot - nly * ny
    out[6] = -nlz * ny
    out[7] = 0f

    // Column 2
    out[8] = -nlx * nz
    out[9] = -nly * nz
    out[10] = dot - nlz * nz
    out[11] = 0f

    // Column 3
    out[12] = -nlx * planeD
    out[13] = -nly * planeD
    out[14] = -nlz * planeD
    out[15] = dot
    return true
  }

  /**
   * Computes shadow opacity based on time of day, weather haze, and airborne height in feet.
   */
  fun computeShadowAlpha(
    timeOfDay: TimeOfDay,
    weather: WeatherType,
    heightAboveGroundFt: Float,
  ): Float {
    val base =
      when (timeOfDay) {
        TimeOfDay.DAY -> 0.44f
        TimeOfDay.DAWN,
        TimeOfDay.DUSK -> 0.28f
        TimeOfDay.NIGHT -> 0.14f
        TimeOfDay.PITCH_BLACK -> 0.06f
      }
    val weatherScale =
      when (weather) {
        WeatherType.CLEAR -> 1.0f
        WeatherType.RAIN -> 0.55f
        WeatherType.SNOW -> 0.62f
        WeatherType.FOG -> 0.48f
        WeatherType.DENSE_FOG -> 0.30f
      }
    val clampedHeight = heightAboveGroundFt.coerceAtLeast(0f)
    val airFade = (1.0f - clampedHeight / 36.0f).coerceIn(0.22f, 1.0f)
    return base * weatherScale * airFade
  }

  /** Projects a single world point onto the plane `N·P + planeD = 0` along `(lx, ly, lz)`. */
  fun projectPointOntoPlane(
    px: Float,
    py: Float,
    pz: Float,
    nx: Float,
    ny: Float,
    nz: Float,
    planeD: Float,
    lx: Float = SUN_DIR_X,
    ly: Float = SUN_DIR_Y,
    lz: Float = SUN_DIR_Z,
  ): Triple<Float, Float, Float>? {
    val lLen = sqrt(lx * lx + ly * ly + lz * lz)
    if (lLen < 1e-5f) return null
    val nlx = lx / lLen
    val nly = ly / lLen
    val nlz = lz / lLen
    val dot = nx * nlx + ny * nly + nz * nlz
    if (dot <= MIN_DOT_NL) return null
    val dist = (nx * px + ny * py + nz * pz + planeD) / dot
    return Triple(px - nlx * dist, py - nly * dist, pz - nlz * dist)
  }
}
