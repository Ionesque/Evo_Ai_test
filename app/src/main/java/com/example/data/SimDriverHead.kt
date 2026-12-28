package com.example.data

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Port of Terminal Reality's 1999 `SIMHEAD.CPP` (`CDriverHead`) driver head & torso dynamics.
 */
data class SimDriverHeadState(
  val angPosX: Float = 0f, // pitch (rad), clamped [-15°, +25°]
  val angPosY: Float = 0f, // yaw (rad), follows steering, clamped ±25°
  val angPosZ: Float = 0f, // roll (rad), clamped ±25°
  val angVelX: Float = 0f,
  val angVelZ: Float = 0f,
  val offsetYFt: Float = 0f,
  val oldBvelZ: Float = 0f,
) {
  val pitchDeg: Float get() = angPosX * SimMath.RAD_TO_DEG
  val yawDeg: Float get() = angPosY * SimMath.RAD_TO_DEG
  val rollDeg: Float get() = angPosZ * SimMath.RAD_TO_DEG

  companion object {
    const val PITCH_MAX_RAD = 0.4363f // +25°
    const val PITCH_MIN_RAD = -0.2618f // -15°
    const val YAW_MAX_RAD = 0.4363f // ±25°
    const val ROLL_MAX_RAD = 0.4363f // ±25°
  }
}

object SimDriverHead {
  private const val INERTIA_X = 5.0f
  private const val INERTIA_Z = 15.0f
  private const val MASS = 20.0f
  private const val LENGTH = 1.0f
  private const val GRAVITY_FT_S2 = 32.174f
  private const val WEIGHT = MASS * GRAVITY_FT_S2
  private const val PROPO_GAIN_1 = 15.0f
  private const val PROPO_GAIN_2 = 100.0f
  private const val DERIV_GAIN_1 = 12.5f
  private const val DERIV_GAIN_2 = 250.0f

  /**
   * Advances `CDriverHead::sim` by `dtSec`.
   * - `compFl/Fr/Rl/Rr`: suspension compressions at the 4 corners.
   * - `steeringAngleRad`: front axle steering angle in radians.
   */
  fun step(
    state: SimDriverHeadState,
    bvelZ: Float,
    baccX: Float,
    compFl: Float,
    compFr: Float,
    compRl: Float,
    compRr: Float,
    steeringAngleRad: Float,
    dtSec: Float,
  ): SimDriverHeadState {
    val dt = dtSec.coerceIn(0.001f, 0.05f)

    // Vertical suspension bob (SIMHEAD.CPP lines 88-95)
    val offsetY = -0.25f * (compFl + compFr + compRl + compRr) * 0.03f

    // Longitudinal jerk disturbance force (SIMHEAD.CPP lines 115-127)
    val velDiff = bvelZ - state.oldBvelZ
    var disFX = -0.01f * velDiff * velDiff * velDiff
    var disFZ = baccX

    if (abs(disFX) >= 500.0f) disFX = if (disFX < 0.0f) -500.0f else 500.0f
    if (abs(disFZ) >= 75.0f) disFZ = if (disFZ < 0.0f) -75.0f else 75.0f

    // SIMHEAD.CPP executes 1 half-step (numCount = 2, i < numCount - 1)
    val dt1 = dt * 0.5f
    var angPosX = state.angPosX
    var angPosZ = state.angPosZ
    var angVelX = state.angVelX
    var angVelZ = state.angVelZ

    val thirdLen = LENGTH * 0.3333f
    val disTX = disFX * thirdLen * cos(angPosX.toDouble()).toFloat()

    val nonLinearX = WEIGHT * thirdLen * sin(angPosX.toDouble()).toFloat()
    val nonLinearZ = WEIGHT * thirdLen * sin(angPosZ.toDouble()).toFloat()

    val controlX = -DERIV_GAIN_1 * angVelX - PROPO_GAIN_1 * angPosX + nonLinearX
    val controlZ = -DERIV_GAIN_2 * angVelZ - PROPO_GAIN_2 * angPosZ + nonLinearZ

    val angAccX = (controlX - nonLinearX + disTX) / INERTIA_X
    val angAccZ = (controlZ - nonLinearZ + disFZ) / INERTIA_Z

    angVelX += angAccX * dt1
    angVelZ += angAccZ * dt1
    angPosX += angVelX * dt1
    angPosZ += angVelZ * dt1

    // Idle recentering decay (SIMHEAD.CPP lines 164-169)
    if (abs(disFX) <= 1.0f) {
      angPosX *= 0.85f
    }
    angPosZ *= 0.7f

    // Steering yaw tracking + strict angle clamps (SIMHEAD.CPP lines 182-196)
    val angPosY = steeringAngleRad.coerceIn(-SimDriverHeadState.YAW_MAX_RAD, SimDriverHeadState.YAW_MAX_RAD)
    angPosX = angPosX.coerceIn(SimDriverHeadState.PITCH_MIN_RAD, SimDriverHeadState.PITCH_MAX_RAD)
    angPosZ = angPosZ.coerceIn(-SimDriverHeadState.ROLL_MAX_RAD, SimDriverHeadState.ROLL_MAX_RAD)

    return SimDriverHeadState(
      angPosX = angPosX,
      angPosY = angPosY,
      angPosZ = angPosZ,
      angVelX = angVelX,
      angVelZ = angVelZ,
      offsetYFt = offsetY,
      oldBvelZ = bvelZ,
    )
  }
}
