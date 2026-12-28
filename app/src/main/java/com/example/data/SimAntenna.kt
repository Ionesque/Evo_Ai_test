package com.example.data

import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Port of Terminal Reality's 1999 `SIMANTEN.CPP` (`CAntenna`) whip antenna physics simulation.
 * Fixes the original 1999 typo `fabs(errorAng.x >= 40°)` -> `abs(errorAng.x) >= 40°`.
 */
data class SimAntennaState(
  val angPosX: Float = 0f,
  val angPosZ: Float = 0f,
  val angVelX: Float = 0f,
  val angVelZ: Float = 0f,
  val angAccX: Float = 0f,
  val angAccZ: Float = 0f,
  val linkAngleX: Float = 0f,
  val linkAngleZ: Float = 0f,
  /** 6 link node offsets in local antenna coordinates (x, y, z per point, 18 floats). */
  val pointCoords: FloatArray = defaultPointCoords(),
) {
  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is SimAntennaState) return false
    return angPosX == other.angPosX &&
      angPosZ == other.angPosZ &&
      angVelX == other.angVelX &&
      angVelZ == other.angVelZ &&
      linkAngleX == other.linkAngleX &&
      linkAngleZ == other.linkAngleZ
  }

  override fun hashCode(): Int {
    var result = angPosX.hashCode()
    result = 31 * result + angPosZ.hashCode()
    result = 31 * result + angVelX.hashCode()
    result = 31 * result + angVelZ.hashCode()
    return result
  }

  companion object {
    const val MAX_ANT_POINTS = 6
    const val LENGTH_FT = 1.0f * (MAX_ANT_POINTS - 1) // 5.0 ft
    private const val INERTIA_X = 4.0f
    private const val INERTIA_Z = 4.0f
    private const val MASS = 1.0f
    private const val GRAVITY_FT_S2 = 32.174f
    private const val SPRING_COEFF = 500.0f
    private val DAMPING_COEFF = sqrt(300.0f)
    private const val K_DRAG = 0.005f
    const val MAX_ANGLE_RAD = 40.0f * 3.1416f / 180.0f

    fun defaultPointCoords(): FloatArray {
      val arr = FloatArray(MAX_ANT_POINTS * 3)
      val linkLen = LENGTH_FT / (MAX_ANT_POINTS - 1)
      for (i in 0 until MAX_ANT_POINTS) {
        arr[i * 3 + 1] = i * linkLen
      }
      return arr
    }
  }
}

object SimAntenna {
  /**
   * Advances `CAntenna::sim` by `dtSec` given vehicle body-space velocity `(bvelX, bvelZ)`
   * and body-space acceleration `(baccX, baccZ)` in ft/s and ft/s².
   */
  fun step(
    state: SimAntennaState,
    bvelX: Float,
    bvelZ: Float,
    baccX: Float,
    baccZ: Float,
    dtSec: Float,
  ): SimAntennaState {
    val dt = dtSec.coerceIn(0.001f, 0.05f)

    // Disturbance force clamped per SIMANTEN.CPP lines 101-106
    var disFX = baccX
    var disFZ = baccZ
    if (abs(disFX) >= 1000.0f) disFX = if (disFX < 0.0f) -800.0f else 800.0f
    if (abs(disFZ) >= 1000.0f) disFZ = if (disFZ < 0.0f) -800.0f else 800.0f

    var errX = state.angPosX
    var errZ = state.angPosZ

    val len = SimAntennaState.LENGTH_FT
    val disTX = disFX * (0.5f * len) + 1.0f * 32.174f * len * sin(errX.toDouble()).toFloat()
    val disTZ = disFZ * (0.5f * len) + 1.0f * 32.174f * len * sin(errZ.toDouble()).toFloat()

    // Quadratic aerodynamic drag torque per SIMANTEN.CPP lines 120-133
    val kDrag = 0.005f
    val aeroTX = (if (bvelX >= 0.0f) 0.5f else -0.5f) * kDrag * len * bvelX * bvelX
    val aeroTZ = (if (bvelZ >= 0.0f) 0.5f else -0.5f) * kDrag * len * bvelZ * bvelZ

    val spring = 500.0f
    val damping = sqrt(300.0f)
    val inertia = 4.0f

    val accX = (-spring * errX - damping * state.angVelX + disTX + aeroTX) / inertia
    val accZ = (-spring * errZ - damping * state.angVelZ + disTZ + aeroTZ) / inertia

    var velX = state.angVelX + accX * dt
    var velZ = state.angVelZ + accZ * dt

    errX += velX * dt
    errZ += velZ * dt

    // Fixed 1999 clamp typo: fabs(errorAng >= 40°) -> abs(errorAng) >= 40°
    val maxRad = SimAntennaState.MAX_ANGLE_RAD
    if (abs(errX) >= maxRad) {
      errX = if (errX < 0.0f) -maxRad else maxRad
      velX *= -0.15f
    }
    if (abs(errZ) >= maxRad) {
      errZ = if (errZ < 0.0f) -maxRad else maxRad
      velZ *= -0.15f
    }

    // baseAngle() -> equal segment base angle sumAngle = pointCount - 1 = 5
    val segCount = (SimAntennaState.MAX_ANT_POINTS - 1).toFloat()
    val linkAngX = 2.0f * errX / segCount
    val linkAngZ = 2.0f * errZ / segCount

    // linkPos() -> progressive bend curve angleGain = 1.0 + 0.2 * i
    val linkLen = len / segCount
    val pts = FloatArray(SimAntennaState.MAX_ANT_POINTS * 3)
    var px = 0f
    var py = 0f
    var pz = 0f
    for (i in 1 until SimAntennaState.MAX_ANT_POINTS) {
      val angleGain = 1.0f + 0.2f * i
      val (dx, dy, dz) = SimMath.xformSpher2Cardi(linkLen, angleGain * linkAngZ, angleGain * linkAngX)
      px += dx
      py += dy
      pz += dz
      pts[i * 3] = px
      pts[i * 3 + 1] = py
      pts[i * 3 + 2] = pz
    }

    return SimAntennaState(
      angPosX = errX,
      angPosZ = errZ,
      angVelX = velX,
      angVelZ = velZ,
      angAccX = accX,
      angAccZ = accZ,
      linkAngleX = linkAngX,
      linkAngleZ = linkAngZ,
      pointCoords = pts,
    )
  }
}
