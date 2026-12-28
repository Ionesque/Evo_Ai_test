package com.example.data

import kotlin.math.PI
import kotlin.math.abs

/**
 * Direct port of Terminal Reality's 1999/2000 `SIM.C` tire slip curve,
 * effective driveline inertia, wheelspin slip-ratio dynamics, and
 * open / limited-slip / locked differential torque transfer.
 */
object SimTireModel {
  // SIM.C / SIM.H constants
  const val MAX_LONG_FORCE_PCT = 0.8f
  const val ROLL_RESIST = 0.02f
  const val STEERING_LIMIT_RAD = 0.45f
  const val IDLE_RPM = 800.0f
  const val MIN_SLIP_VEL = 10.0f
  const val DT_THRESHOLD = 30.0f
  const val CRITICAL_F_CONST = 200.0f
  const val EBRAKE_CF = 0.1f
  const val RHO_AIR = 0.002377f
  const val RHO_WATER = 0.15f

  /** Exact 25-entry lateral slip table from `SIM.C` lines 296–322 (`[slipAngleRad, corneringCF]`). */
  val SLIP_ANGLES =
    floatArrayOf(
      -3.1416f, -3.0543f, -2.9671f, -2.9248f, -2.7925f, -2.7053f, -1.5707f,
      -0.4363f, -0.3491f, -0.2618f, -0.1745f, -0.0873f, 0.0000f,
      0.0873f, 0.1745f, 0.2618f, 0.3491f, 0.4363f, 1.5708f,
      2.7053f, 2.7925f, 2.9248f, 2.9671f, 3.0543f, 3.1416f,
    )

  val SLIP_CFS =
    floatArrayOf(
      0.00f, 0.50f, 0.80f, 0.90f, 1.00f, 1.00f, 0.95f,
      1.00f, 1.00f, 0.90f, 0.80f, 0.50f, 0.00f,
      -0.50f, -0.80f, -0.90f, -1.00f, -1.00f, -0.95f,
      -1.00f, -1.00f, -0.90f, -0.80f, -0.50f, 0.00f,
    )

  /**
   * Direct port of `SIM.C::sliplookup()` with safe bounds clamping.
   */
  fun slipLookup(slipAngleRad: Float): Float {
    val angle = slipAngleRad.coerceIn(SLIP_ANGLES.first(), SLIP_ANGLES.last())
    var n = 1
    while (n < SLIP_ANGLES.size - 1 && angle > SLIP_ANGLES[n]) {
      n++
    }
    val x0 = SLIP_ANGLES[n - 1]
    val x1 = SLIP_ANGLES[n]
    val y0 = SLIP_CFS[n - 1]
    val y1 = SLIP_CFS[n]
    val slope = (y1 - y0) / (x1 - x0).coerceAtLeast(1e-6f)
    return y0 + slope * (angle - x0)
  }

  /**
   * Direct port of `SIM.C::effictiveInertia()` computing rotational inertia reflected at the wheel.
   */
  fun effectiveInertia(
    gearRatio: Float,
    finalRatio: Float,
    transInertia: Float = 0.25f,
  ): Float {
    val engineInertia = 0.8f
    val driveInertia = 1.2f
    val tireInertia = 11.0f
    val transRatio = 0.8f * gearRatio
    val tfRatio = abs(transRatio) * finalRatio
    return (engineInertia + transInertia) * tfRatio * tfRatio +
      driveInertia * finalRatio * finalRatio + tireInertia
  }

  /**
   * Direct port of `SIM.C::slipping()` returning the updated wheel slip ratio `[0.0 .. 100.0]`.
   */
  fun stepSlipRatio(
    prevSlipRatio: Float,
    rawDriveForce: Float,
    maxForce: Float,
    maxCF: Float,
    bodySpeedMag: Float,
    effInertia: Float,
    onGround: Boolean,
    dtSec: Float,
  ): Float {
    val peakRollCf = ((0.84f - 0.002f * bodySpeedMag).coerceAtLeast(0.15f)) * maxCF
    var critlFx = 0.01f * CRITICAL_F_CONST * peakRollCf * maxForce
    if (!onGround) {
      critlFx *= 0.1f
    }
    // Reverse makes it harder to spin tires (SIM.C line 3600)
    val driveForce = if (rawDriveForce < 0f) rawDriveForce * 0.5f else rawDriveForce
    var slip = prevSlipRatio
    if (abs(driveForce) > critlFx) {
      val diff = abs(driveForce) - critlFx
      val springConst = -0.001f
      val gain = if (slip > 50.0f) 230.0f else 330.0f
      val safeInertia = effInertia.coerceAtLeast(1.0f)
      val slipVel = gain * (diff - springConst * slip) / safeInertia
      slip += slipVel * dtSec
    } else {
      slip *= 0.99f
    }
    return when {
      slip > 100.0f -> 100.0f
      slip <= 0.9f -> 0.0f
      else -> slip
    }
  }

  /**
   * Direct port of `SIM.C::deltaTorqueTrans(int slipDiffType)`.
   * Returns `(leftTirePct, rightTirePct)` summing to `1.0`.
   */
  fun deltaTorqueTransfer(
    slipDiffTypeCode: Int,
    leftSlipRatio: Float,
    rightSlipRatio: Float,
    leftForceZ: Float,
    rightForceZ: Float,
    prevLeftPct: Float = 0.5f,
    prevRightPct: Float = 0.5f,
  ): Pair<Float, Float> {
    var lPct = prevLeftPct
    var rPct = prevRightPct
    when (slipDiffTypeCode) {
      // Open differential (note: SIM.C uses 1 = Open, 2 = Limited Slip, else Locked/Spool)
      1 -> {
        val net = leftForceZ + rightForceZ
        if (leftForceZ > 0f && rightForceZ > 0f && net > 1e-4f) {
          if (leftForceZ > 1.01f * rightForceZ) {
            lPct = (lPct - (leftForceZ - rightForceZ) / net).coerceIn(0f, 1f)
            rPct = 1f - lPct
          } else if (rightForceZ > 1.01f * leftForceZ) {
            rPct = (rPct - (rightForceZ - leftForceZ) / net).coerceIn(0f, 1f)
            lPct = 1f - rPct
          }
        } else {
          lPct = 0.5f
          rPct = 0.5f
        }
      }
      // Limited-slip differential
      2 -> {
        val netSlip = leftSlipRatio + rightSlipRatio
        val diffSlip = leftSlipRatio - rightSlipRatio
        if (netSlip > 1e-4f && diffSlip > 5.0f) {
          lPct = (lPct - diffSlip / netSlip).coerceIn(0f, 1f)
          rPct = 1f - lPct
        } else if (netSlip > 1e-4f && -diffSlip > 5.0f) {
          rPct = (rPct - (-diffSlip) / netSlip).coerceIn(0f, 1f)
          lPct = 1f - rPct
        } else {
          lPct = 0.5f
          rPct = 0.5f
        }
      }
      // Locked / Spool differential
      else -> {
        lPct = 0.5f
        rPct = 0.5f
      }
    }
    return lPct to rPct
  }

  /**
   * Direct port of `SIM.C::tireAreas` computing submerged drag area components (x, y, z).
   */
  fun slipAngleSafe(gvelX: Float, gvelZ: Float): Float =
    if (abs(gvelZ) > MIN_SLIP_VEL) {
      SimMath.simAtan2(gvelX, gvelZ)
    } else if (gvelZ >= 0f) {
      SimMath.simAtan2(gvelX, MIN_SLIP_VEL)
    } else {
      SimMath.simAtan2(gvelX, -MIN_SLIP_VEL)
    }

  /** Computes wheel angular velocity including `SIM.C` line 2130 wheelspin term `0.3f * slipRatio`. */
  fun wheelSpinOmegaRadPerSec(gvelZ: Float, tireRadiusFt: Float, slipRatio: Float): Float =
    (gvelZ / tireRadiusFt.coerceAtLeast(0.1f)) + 0.3f * slipRatio

  /** Exact shift road-speed threshold from `SIM.C::enginecalc` lines 1580–1586 (MPH). */
  fun shiftSpeedMph(tireRadiusFt: Float, targetRpm: Float, gearRatio: Float, finalRatio: Float): Float {
    val denom = 60.0f * abs(gearRatio) * abs(finalRatio)
    if (denom <= 1e-4f) return 0f
    val fps = (2.0f * PI.toFloat() * tireRadiusFt * targetRpm) / denom
    return SimMath.fpsToMph(fps)
  }
}
