package com.example.data

import com.example.model.DecodedTexture
import com.example.model.TimeOfDay
import com.example.model.WeatherType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class WeatherSpriteTextures(
  val rainDropTex: DecodedTexture,
  val rainSplashGroundTex: DecodedTexture,
  val rainSplashWaterTex: DecodedTexture,
  val snowFlakeTex: DecodedTexture,
)

object WeatherAssetsHelper {

  fun createProceduralSkyTexture(
    timeOfDay: TimeOfDay,
    weather: WeatherType,
    displayName: String,
  ): DecodedTexture {
    val w = 256
    val h = 256
    val pixels = IntArray(w * h)
    val isPitchBlack = timeOfDay == TimeOfDay.PITCH_BLACK
    val isNight = timeOfDay == TimeOfDay.NIGHT
    val isCloudy = weather == WeatherType.RAIN || weather == WeatherType.SNOW || weather == WeatherType.FOG || weather == WeatherType.DENSE_FOG

    val zenithRgb =
      when {
        isPitchBlack -> Triple(0.01f, 0.01f, 0.02f)
        weather == WeatherType.FOG || weather == WeatherType.DENSE_FOG ->
          Triple(0.55f * timeOfDay.skyTintRgb.first, 0.60f * timeOfDay.skyTintRgb.second, 0.66f * timeOfDay.skyTintRgb.third)
        weather == WeatherType.RAIN || weather == WeatherType.SNOW ->
          Triple(0.24f * timeOfDay.skyTintRgb.first, 0.28f * timeOfDay.skyTintRgb.second, 0.35f * timeOfDay.skyTintRgb.third)
        timeOfDay == TimeOfDay.NIGHT -> Triple(0.03f, 0.05f, 0.14f)
        timeOfDay == TimeOfDay.DAWN -> Triple(0.24f, 0.34f, 0.62f)
        timeOfDay == TimeOfDay.DUSK -> Triple(0.22f, 0.16f, 0.42f)
        else -> Triple(0.16f, 0.46f, 0.88f)
      }

    val horizonRgb =
      when {
        isPitchBlack -> Triple(0.015f, 0.015f, 0.025f)
        weather == WeatherType.FOG || weather == WeatherType.DENSE_FOG ->
          Triple(0.78f * timeOfDay.skyTintRgb.first, 0.82f * timeOfDay.skyTintRgb.second, 0.86f * timeOfDay.skyTintRgb.third)
        weather == WeatherType.RAIN || weather == WeatherType.SNOW ->
          Triple(0.48f * timeOfDay.skyTintRgb.first, 0.52f * timeOfDay.skyTintRgb.second, 0.58f * timeOfDay.skyTintRgb.third)
        timeOfDay == TimeOfDay.NIGHT -> Triple(0.10f, 0.14f, 0.26f)
        timeOfDay == TimeOfDay.DAWN -> Triple(0.96f, 0.62f, 0.44f)
        timeOfDay == TimeOfDay.DUSK -> Triple(0.94f, 0.44f, 0.26f)
        else -> Triple(0.68f, 0.84f, 0.98f)
      }

    // Build an overhead 256x256 sky texture (like Cloudsky.raw): zenith near center/edges and cloud wisps across
    for (y in 0 until h) {
      val ny = (y / (h - 1f)) * 2f - 1f
      for (x in 0 until w) {
        val nx = (x / (w - 1f)) * 2f - 1f
        val radial = sqrt(nx * nx + ny * ny).coerceIn(0f, 1.25f)
        val horizonFactor = (radial / 1.15f).coerceIn(0f, 1f)
        val smoothH = horizonFactor * horizonFactor * (3f - 2f * horizonFactor)

        var r = zenithRgb.first + (horizonRgb.first - zenithRgb.first) * smoothH
        var g = zenithRgb.second + (horizonRgb.second - zenithRgb.second) * smoothH
        var b = zenithRgb.third + (horizonRgb.third - zenithRgb.third) * smoothH

        if (!isPitchBlack) {
          val n1 = sin(nx * 5.2f + ny * 3.1f) * cos(ny * 4.7f - nx * 2.4f)
          val n2 = sin(nx * 11.4f - ny * 8.3f) * cos(nx * 7.2f + ny * 9.8f)
          val cloud = ((n1 * 0.6f + n2 * 0.4f) * 0.5f + 0.5f).coerceIn(0f, 1f)
          val cloudWeight =
            when {
              isCloudy -> 0.28f * cloud
              isNight -> 0.08f * cloud
              else -> 0.44f * ((cloud - 0.35f).coerceAtLeast(0f) / 0.65f)
            }
          val cloudColor =
            when (timeOfDay) {
              TimeOfDay.DAWN -> Triple(1.0f, 0.80f, 0.72f)
              TimeOfDay.DUSK -> Triple(0.95f, 0.62f, 0.54f)
              TimeOfDay.NIGHT -> Triple(0.28f, 0.34f, 0.48f)
              else -> Triple(0.96f, 0.98f, 1.0f)
            }
          r = r * (1f - cloudWeight) + cloudColor.first * cloudWeight
          g = g * (1f - cloudWeight) + cloudColor.second * cloudWeight
          b = b * (1f - cloudWeight) + cloudColor.third * cloudWeight

          if (isNight && weather == WeatherType.CLEAR) {
            val hash = ((x * 73856093) xor (y * 19349663)) and 0xFF
            if (hash == 17) {
              r = 0.92f; g = 0.95f; b = 1.0f
            }
          }
        }

        val ri = (r.coerceIn(0f, 1f) * 255f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f).toInt()
        pixels[y * w + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
      }
    }

    return DecodedTexture(
      name = displayName,
      formatLabel = "Procedural Sky (${timeOfDay.label} • ${weather.label})",
      width = w,
      height = h,
      argbPixels = pixels,
      hasPalette = false,
      paletteName = null,
      paletteColors = null,
      hasAlphaChannel = false,
    )
  }

  /**
   * raindrp1.raw: two narrow falling raindrop streaks side-by-side split on the X-axis ([0..0.5], [0.5..1.0]).
   */
  fun createProceduralRainDropTexture(): DecodedTexture {
    val w = 64
    val h = 64
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
      val v = y / (h - 1f)
      val tailFade = sin(v * Math.PI).toFloat().coerceIn(0f, 1f)
      for (x in 0 until w) {
        val halfLocalX = if (x < w / 2) x else x - w / 2
        val halfCenter = w * 0.25f
        val distX = abs(halfLocalX - halfCenter) / (w * 0.14f)
        val core = (1f - distX * distX).coerceIn(0f, 1f)
        val slightOffset = if (x >= w / 2) 0.9f else 1.0f
        val alpha = (core * tailFade * slightOffset * 220f).toInt().coerceIn(0, 255)
        pixels[y * w + x] = (alpha shl 24) or (205 shl 16) or (228 shl 8) or 255
      }
    }
    return DecodedTexture(
      name = "raindrp1.raw",
      formatLabel = "Procedural Rain Streak Sheet (2× X-Split)",
      width = w,
      height = h,
      argbPixels = pixels,
      hasPalette = false,
      paletteName = null,
      paletteColors = null,
      hasAlphaChannel = true,
    )
  }

  /**
   * rainsplt.raw: 2 frames of ground splash crowns split along the X-axis ([0..0.5] frame 0, [0.5..1.0] frame 1).
   */
  fun createProceduralRainGroundSplashTexture(): DecodedTexture {
    val w = 128
    val h = 64
    val pixels = IntArray(w * h)
    val halfW = w / 2
    for (frame in 0..1) {
      val xStart = frame * halfW
      val spread = if (frame == 0) 0.35f else 0.78f
      for (y in 0 until h) {
        val v = 1f - (y / (h - 1f)) // 0 at ground bottom, 1 at top
        for (lx in 0 until halfW) {
          val nx = (lx / (halfW - 1f)) * 2f - 1f
          val dropletArch1 = 1f - abs(abs(nx) - spread) * 4.5f
          val dropletArch2 = 1f - abs(abs(nx) - spread * 0.45f) * 6.0f
          val hProfile = (1f - v * 1.15f).coerceIn(0f, 1f)
          val intensity = maxOf(dropletArch1, dropletArch2).coerceIn(0f, 1f) * hProfile
          val alpha = (intensity * 225f).toInt().coerceIn(0, 255)
          pixels[y * w + xStart + lx] = (alpha shl 24) or (215 shl 16) or (235 shl 8) or 255
        }
      }
    }
    return DecodedTexture(
      name = "rainsplt.raw",
      formatLabel = "Procedural Ground Splash (2-Frame X-Split)",
      width = w,
      height = h,
      argbPixels = pixels,
      hasPalette = false,
      paletteName = null,
      paletteColors = null,
      hasAlphaChannel = true,
    )
  }

  /**
   * rainspl2.raw: concentric expanding water splash ripple ring (fades outward cleanly).
   */
  fun createProceduralRainWaterSplashTexture(): DecodedTexture {
    val w = 64
    val h = 64
    val pixels = IntArray(w * h)
    for (y in 0 until h) {
      val ny = (y / (h - 1f)) * 2f - 1f
      for (x in 0 until w) {
        val nx = (x / (w - 1f)) * 2f - 1f
        val r = sqrt(nx * nx + ny * ny)
        val outerRing = (1f - abs(r - 0.72f) * 5.2f).coerceIn(0f, 1f)
        val innerRing = (1f - abs(r - 0.40f) * 6.2f).coerceIn(0f, 1f) * 0.65f
        val alpha = (maxOf(outerRing, innerRing) * 235f).toInt().coerceIn(0, 255)
        pixels[y * w + x] = (alpha shl 24) or (225 shl 16) or (242 shl 8) or 255
      }
    }
    return DecodedTexture(
      name = "rainspl2.raw",
      formatLabel = "Procedural Water Ripple (rainspl2)",
      width = w,
      height = h,
      argbPixels = pixels,
      hasPalette = false,
      paletteName = null,
      paletteColors = null,
      hasAlphaChannel = true,
    )
  }

  /**
   * snowflke.raw: 16 distinct snowflake sprites arranged in a 4×4 grid (128×128).
   */
  fun createProceduralSnowFlakeTexture(): DecodedTexture {
    val size = 128
    val cell = 32
    val pixels = IntArray(size * size)
    for (spriteIdx in 0 until 16) {
      val col = spriteIdx % 4
      val row = spriteIdx / 4
      val branches = 5 + (spriteIdx % 4)
      val softBlur = 0.28f + (spriteIdx / 4) * 0.08f
      for (ly in 0 until cell) {
        val ny = (ly / (cell - 1f)) * 2f - 1f
        for (lx in 0 until cell) {
          val nx = (lx / (cell - 1f)) * 2f - 1f
          val r = sqrt(nx * nx + ny * ny)
          if (r <= 1.0f) {
            val angle = kotlin.math.atan2(ny, nx)
            val spoke = abs(cos(angle * branches * 0.5f))
            val flake = ((1f - r) * (0.45f + 0.55f * spoke * spoke) + (1f - (r / softBlur).coerceIn(0f, 1f)) * 0.35f)
              .coerceIn(0f, 1f)
            val alpha = (flake * 235f).toInt().coerceIn(0, 255)
            pixels[(row * cell + ly) * size + (col * cell + lx)] =
              (alpha shl 24) or (245 shl 16) or (250 shl 8) or 255
          }
        }
      }
    }
    return DecodedTexture(
      name = "snowflke.raw",
      formatLabel = "Procedural Snowflake Sheet (16 sprites • 4×4)",
      width = size,
      height = size,
      argbPixels = pixels,
      hasPalette = false,
      paletteName = null,
      paletteColors = null,
      hasAlphaChannel = true,
    )
  }
}
