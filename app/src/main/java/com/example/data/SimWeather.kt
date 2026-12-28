package com.example.data

import com.example.model.TimeOfDay
import com.example.model.Vec3
import com.example.model.WeatherType
import kotlin.math.sqrt

/**
 * Direct port of Terminal Reality's retail Build 47 `WEATHER.H` / `WEATHER.CPP`
 * ambient lighting, fog colors/distances, headlight visibility rules, precipitation
 * fall speeds/UVs, and weather audio constants.
 */
object SimWeather {
  // WEATHER.CPP constants
  const val RETAIL_MAX_PRECIP = 200
  const val MAX_RAIN_HEIGHT_FT = 100.0f
  const val SNOW_SPAWN_HEIGHT_FT = MAX_RAIN_HEIGHT_FT * 0.5f
  const val RAIN_FALL_SPEED_FT_S = 160.0f
  const val SNOW_FALL_SPEED_FT_S = RAIN_FALL_SPEED_FT_S * 0.5f
  const val RAIN_DELTA_FT = 200.0f

  // Precipitation audio constants (WEATHER.CPP lines 890–980)
  const val WAV_RAIN = "rain4.wav"
  const val WAV_THUNDER = "thundr9b.wav"
  const val WAV_CRICKETS = "crickets.wav"
  const val AMBIENT_WEATHER_VOLUME = 0.25f
  const val UNDERWATER_RAIN_PITCH = 0.6f
  const val NORMAL_RAIN_PITCH = 1.0f

  // Exact WEATHER.CPP default light vector (0.7071068, -0.7071068, 0.0)
  val DEFAULT_LIGHT_VECTOR = Vec3(0.7071068f, -0.7071068f, 0.0f)

  // Exact WEATHER.CPP UV cell bounds (8/256 inset prevents bilinear neighbor bleed)
  val RAIN_DROP_UV_RECT = floatArrayOf(8f / 256f, 8f / 256f, 120f / 256f, 248f / 256f)
  val WATER_SPLAT_UV_RECT = floatArrayOf(8f / 256f, 8f / 256f, 248f / 256f, 248f / 256f)

  /** Returns `(u0, v0, u1, v1)` matching `WEATHER.CPP` 4×4 `SNOWFLKE.RAW` sprite indexing with 8/256 inset. */
  fun snowFlakeUvInset(spriteIndex: Int): FloatArray {
    val i = ((spriteIndex % 16) + 16) % 16
    val sx = (i and 3) * 0.25f
    val sy = ((i shr 2) and 3) * 0.25f
    return floatArrayOf(
      sx + 8f / 256f,
      sy + 8f / 256f,
      sx + 56f / 256f,
      sy + 56f / 256f,
    )
  }

  /**
   * Direct port of `CWeather::getAmbientLight()` (`WEATHER.CPP` lines 756–779).
   * Note: Dawn maps to Dusk (`0.10f`) because retail Build 47 omitted `TOD_DAWN`.
   */
  fun ambientLight(tod: TimeOfDay): Float =
    when (tod) {
      TimeOfDay.DAY -> 0.35f
      TimeOfDay.DAWN, TimeOfDay.DUSK -> 0.10f
      TimeOfDay.NIGHT -> 0.05f
      TimeOfDay.PITCH_BLACK -> 1.0f / 255.0f
    }

  /**
   * Direct port of `CWeather::getLightScalar()` (`WEATHER.CPP` lines 786–808).
   */
  fun lightScalar(tod: TimeOfDay): Float =
    when (tod) {
      TimeOfDay.DAY -> 0.65f
      TimeOfDay.DAWN, TimeOfDay.DUSK -> 0.50f
      TimeOfDay.NIGHT -> 0.25f
      TimeOfDay.PITCH_BLACK -> 1.0f / 255.0f
    }

  /**
   * Direct port of `CWeather::setTime()` -> `lightsWouldShowUp` (`WEATHER.CPP` lines 257–288):
   * - `0`: headlights off (clear/snow during Day)
   * - `1`: headlights on (rain/fog/dense fog during Day, or Dawn/Dusk)
   * - `2`: headlights + dynamic vertex lighting (Night / Pitch Black)
   */
  fun wouldLightsShowUp(tod: TimeOfDay, weather: WeatherType): Int {
    if (tod == TimeOfDay.NIGHT || tod == TimeOfDay.PITCH_BLACK) return 2
    if (tod == TimeOfDay.DAY) {
      return when (weather) {
        WeatherType.RAIN,
        WeatherType.FOG,
        WeatherType.DENSE_FOG -> 1
        WeatherType.CLEAR,
        WeatherType.SNOW -> 0
      }
    }
    return 1
  }

  /**
   * Direct port of `CWeather::setFogTable()` (`WEATHER.CPP` lines 702–748).
   * Returns normalized RGB fog color `(r, g, b)` in `[0..1]`.
   */
  fun fogColorRgb(tod: TimeOfDay, weather: WeatherType): Triple<Float, Float, Float> {
    val (br, bg, bb) =
      when (weather) {
        WeatherType.RAIN -> Triple(72f, 72f, 74f)
        WeatherType.SNOW -> Triple(192f, 192f, 192f)
        WeatherType.FOG -> Triple(140f, 140f, 140f)
        WeatherType.DENSE_FOG -> Triple(139f, 139f, 139f)
        WeatherType.CLEAR -> Triple(140f, 140f, 140f)
      }
    val scalar = if (tod == TimeOfDay.DAY) lightScalar(tod) else ambientLight(tod)
    return Triple(
      ((br * scalar) / 255f).coerceIn(0f, 1f),
      ((bg * scalar) / 255f).coerceIn(0f, 1f),
      ((bb * scalar) / 255f).coerceIn(0f, 1f),
    )
  }

  /**
   * Direct port of `CWeather::setFogDistance()` (`WEATHER.CPP` lines 650–695).
   * Returns `(startFt, endFt)` scaled by `visibilityTiles * 32.0f`.
   */
  fun fogDistanceFt(
    weather: WeatherType,
    visibilityTiles: Float,
    underwater: Boolean = false,
  ): Pair<Float, Float> {
    val vis = visibilityTiles.coerceAtLeast(1f)
    val startNorm: Float
    val saturateNorm: Float
    if (underwater) {
      startNorm = 0.0f
      saturateNorm = 0.1f
    } else {
      when (weather) {
        WeatherType.RAIN -> {
          startNorm = 0.0f
          saturateNorm = 0.707f
        }
        WeatherType.FOG -> {
          startNorm = 0.0f
          saturateNorm = 10.0f / vis
        }
        WeatherType.DENSE_FOG -> {
          startNorm = 0.0f
          saturateNorm = 5.0f / vis
        }
        WeatherType.CLEAR -> {
          if (vis > 20f) {
            startNorm = 0.2f
            saturateNorm = 1.2f
          } else {
            startNorm = 0.5f
            saturateNorm = 0.707f
          }
        }
        WeatherType.SNOW -> {
          startNorm = 0.5f
          saturateNorm = 0.707f
        }
      }
    }
    return (startNorm * vis * 32.0f) to (saturateNorm * vis * 32.0f)
  }

  /** Direct port of `CWeather::setLightVector()` clamping light pitch to 45° downward. */
  fun clampRealtimeLightVector(v: Vec3): Vec3 {
    val y = -sqrt(v.x * v.x + v.z * v.z)
    if (y == 0f) return DEFAULT_LIGHT_VECTOR
    val len = sqrt(v.x * v.x + y * y + v.z * v.z)
    return if (len > 1e-6f) Vec3(v.x / len, y / len, v.z / len) else DEFAULT_LIGHT_VECTOR
  }

  /** Direct port of `CWeather::processSounds()` underwater pitch adjustment. */
  fun rainAudioPitch(underwater: Boolean): Float =
    if (underwater) UNDERWATER_RAIN_PITCH else NORMAL_RAIN_PITCH
}
