package com.example.data

/**
 * Direct port of Terminal Reality's MRGL polygon lighting model from `LIGHT.H` / `LIGHT.C`.
 */
object SimLight {
  const val LIGHT_MODEL_DIFFUSE = 0
  const val LIGHT_MODEL_SPECULAR = 1

  /** Default `ambientFraction = 32768` out of `65536` (`0.5`). */
  const val DEFAULT_AMBIENT_FIXED = 32768
  /** Specular threshold `48000 / 65535` (`~0.7324f`) before raising to the 32nd power. */
  const val SPECULAR_THRESHOLD = 48000.0f / 65535.0f

  /**
   * Direct port of `LIGHT.C::lightCalcDiffuse()` returning normalized intensity `[0..1]`.
   */
  fun calcDiffuse(
    nx: Float,
    ny: Float,
    nz: Float,
    lx: Float,
    ly: Float,
    lz: Float,
    ambient: Float = 0.5f,
    kd: Float = 1.0f,
  ): Float {
    val amb = ambient.coerceIn(0f, 1f)
    val ndotl = -(lx * nx + ly * ny + lz * nz)
    val diffTerm = ndotl.coerceIn(0f, 1f)
    val diff = (amb + (1f - amb) * diffTerm).coerceIn(0f, 1f)
    return diff * kd
  }

  /**
   * Direct port of `LIGHT.C::lightCalc()` including the exact 32nd-power specular highlight
   * (`spec > 48000/65535` raised via 5 squarings: `^2 -> ^4 -> ^8 -> ^16 -> ^32`).
   */
  fun calcLight(
    nx: Float,
    ny: Float,
    nz: Float,
    lx: Float,
    ly: Float,
    lz: Float,
    vx: Float,
    vy: Float,
    vz: Float,
    ambient: Float = 0.5f,
    kd: Float = 1.0f,
    ks: Float = 1.0f,
    model: Int = LIGHT_MODEL_SPECULAR,
  ): Float {
    val amb = ambient.coerceIn(0f, 1f)
    val dotLN = lx * nx + ly * ny + lz * nz
    val diffTerm = (-dotLN).coerceIn(0f, 1f)
    val diff = (amb + (1f - amb) * diffTerm).coerceIn(0f, 1f)

    if (model == LIGHT_MODEL_DIFFUSE) {
      return diff * kd
    }

    // Reflection vector r = 2 * (l·n) * n - l
    val rx = 2f * dotLN * nx - lx
    val ry = 2f * dotLN * ny - ly
    val rz = 2f * dotLN * nz - lz
    val rawSpec = -(vx * rx + vy * ry + vz * rz)
    if (rawSpec < 0f) {
      return diff
    }

    var spec = rawSpec.coerceIn(0f, 1f)
    spec =
      if (spec > SPECULAR_THRESHOLD) {
        spec *= spec // ^2
        spec *= spec // ^4
        spec *= spec // ^8
        spec *= spec // ^16
        spec *= spec // ^32
        spec
      } else {
        0f
      }
    return diff * kd + spec * ks
  }

  /** Converts normalized intensity `[0..2]` to the fixed-point MRGL palette index (`i / 16 + 0x100`). */
  fun toMrglLookupIndex(normalizedIntensity: Float): Int {
    val fixed = (normalizedIntensity * 65536f).toInt().coerceAtLeast(0)
    return fixed / 16 + 0x100
  }
}
