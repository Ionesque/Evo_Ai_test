package com.example.data

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Port of Terminal Reality's 1999 `SIMMATH.CPP` math utilities
 * ensuring consistent angle wrapping and clamped inverse trig behavior.
 */
object SimMath {
  const val PI_F = PI.toFloat()
  const val TWO_PI_F = (2.0 * PI).toFloat()
  const val PI_OVER_TWO_F = (PI * 0.5).toFloat()
  const val DEG_TO_RAD = (PI / 180.0).toFloat()
  const val RAD_TO_DEG = (180.0 / PI).toFloat()
  const val GRAVITY_FT_S2 = 32.174f

  fun fpsToMph(x: Float): Float = x * (3600.0f / 5280.0f)
  fun mphToFps(x: Float): Float = x * (5280.0f / 3600.0f)
  fun fpsToKph(x: Float): Float = x * (3600.0f / 3280.833f)
  fun kphToFps(x: Float): Float = x * (3280.833f / 3600.0f)
  fun mphToKph(x: Float): Float = x * (3280.833f / 5280.0f)
  fun kphToMph(x: Float): Float = x * (5280.0f / 3280.833f)

  fun fltToFxd8(x: Float): Int = (x * 256.0f).toInt()
  fun fxd8ToFlt(x: Int): Float = x * (1.0f / 256.0f)
  fun fltToFxd16(x: Float): Int = (x * 65536.0f).toInt()
  fun fxd16ToFlt(x: Int): Float = x * (1.0f / 65536.0f)

  fun simMax(a: Float, b: Float): Float = if (a > b) a else b
  fun simMin(a: Float, b: Float): Float = if (a < b) a else b

  fun wrapPi(x: Float): Float {
    val n = (x / TWO_PI_F).toInt()
    var y = x - n * TWO_PI_F
    if (y > PI_F) y -= TWO_PI_F
    if (y < -PI_F) y += TWO_PI_F
    return y
  }

  fun wrap2Pi(x: Float): Float {
    val n = (x / TWO_PI_F).toInt()
    var y = x - n * TWO_PI_F
    if (y > TWO_PI_F) y -= TWO_PI_F
    if (y < 0.0f) y += TWO_PI_F
    return y
  }

  /** Returns a uniform random scalar in `[-1.0, 1.0]`. */
  fun simRand(random: Random = Random.Default): Float = (random.nextFloat() - 0.5f) * 2.0f

  fun simAtan2(x: Float, y: Float): Float {
    if (x == 0.0f) {
      return if (y < 0.0f) PI_F else 0.0f
    }
    if (y == 0.0f) {
      return if (x < 0.0f) -PI_OVER_TWO_F else PI_OVER_TWO_F
    }
    return atan2(x.toDouble(), y.toDouble()).toFloat()
  }

  fun simAsin(x: Float): Float {
    if (x <= -1.0f) return -PI_OVER_TWO_F
    if (x >= 1.0f) return PI_OVER_TWO_F
    return asin(x.toDouble()).toFloat()
  }

  fun simAcos(x: Float): Float {
    if (x <= -1.0f) return PI_F
    if (x >= 1.0f) return 0.0f
    return acos(x.toDouble()).toFloat()
  }

  /**
   * Spherical-to-Cartesian conversion shared by `SIMANTEN.CPP` and `SIMHEAD.CPP` (`xformSpher2Cardi`).
   */
  fun xformSpher2Cardi(rho: Float, phi: Float, theta: Float): Triple<Float, Float, Float> {
    val sinPhi = sin(phi.toDouble()).toFloat()
    val cosPhi = cos(phi.toDouble()).toFloat()
    val sinHalfMinusPhi = sin((PI_OVER_TWO_F - phi).toDouble()).toFloat()
    val sinTheta = sin(theta.toDouble()).toFloat()
    val cosTheta = cos(theta.toDouble()).toFloat()
    val x = rho * sinHalfMinusPhi * sinTheta
    val y = rho * cosPhi
    val z = -rho * sinPhi * cosTheta
    return Triple(x, y, z)
  }
}
