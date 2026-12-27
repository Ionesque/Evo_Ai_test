package com.example.render

import com.example.model.EvoTrackData
import com.example.model.TerrainSurfaceMode
import com.example.model.TimeOfDay
import com.example.model.TrackTerrainData
import com.example.model.WeatherSpriteUvs
import com.example.model.WeatherType
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

object AtmosphereHelper {
  fun computeFogColor(timeOfDay: TimeOfDay, weather: WeatherType): Triple<Float, Float, Float> {
    val lightGain =
      when (timeOfDay) {
        TimeOfDay.DAWN -> 0.72f
        TimeOfDay.DAY -> 1.0f
        TimeOfDay.DUSK -> 0.65f
        TimeOfDay.NIGHT -> 0.24f
        TimeOfDay.PITCH_BLACK -> 0.02f
      }
    return when (weather) {
      WeatherType.CLEAR -> timeOfDay.baseFogColorRgb
      WeatherType.FOG,
      WeatherType.DENSE_FOG ->
        Triple(
          (0.74f * timeOfDay.skyTintRgb.first * lightGain).coerceIn(0.005f, 0.92f),
          (0.78f * timeOfDay.skyTintRgb.second * lightGain).coerceIn(0.005f, 0.94f),
          (0.82f * timeOfDay.skyTintRgb.third * lightGain).coerceIn(0.008f, 0.96f),
        )
      WeatherType.RAIN ->
        Triple(
          (0.42f * timeOfDay.skyTintRgb.first * lightGain).coerceIn(0.005f, 0.72f),
          (0.48f * timeOfDay.skyTintRgb.second * lightGain).coerceIn(0.005f, 0.76f),
          (0.54f * timeOfDay.skyTintRgb.third * lightGain).coerceIn(0.008f, 0.80f),
        )
      WeatherType.SNOW ->
        Triple(
          (0.76f * timeOfDay.skyTintRgb.first * lightGain).coerceIn(0.005f, 0.92f),
          (0.80f * timeOfDay.skyTintRgb.second * lightGain).coerceIn(0.005f, 0.94f),
          (0.86f * timeOfDay.skyTintRgb.third * lightGain).coerceIn(0.008f, 0.97f),
        )
    }
  }
}

/**
 * Generates animated billboard/quad vertex buffers for falling raindrops (`raindrp1.raw`),
 * ground splashes (`rainsplt.raw`), water splashes (`rainspl2.raw`), and snowflakes (`snowflke.raw`).
 */
class WeatherParticleSystem {

  private data class RainDrop(
    var relX: Float,
    var relZ: Float,
    var worldY: Float,
    var speedY: Float,
    var rightHalf: Boolean,
    var scale: Float,
  )

  private data class GroundSplash(
    var worldX: Float,
    var worldY: Float,
    var worldZ: Float,
    var age: Float,
    var duration: Float,
    var size: Float,
  )

  private data class WaterSplash(
    var worldX: Float,
    var worldY: Float,
    var worldZ: Float,
    var age: Float,
    var duration: Float,
    var maxRadius: Float,
  )

  private data class SnowFlake(
    var relX: Float,
    var relZ: Float,
    var worldY: Float,
    var fallSpeed: Float,
    var driftPhase: Float,
    var driftFreq: Float,
    var driftAmp: Float,
    var spriteIndex: Int,
    var size: Float,
  )

  private var seed = 0x51A7F3C9
  private val drops = ArrayList<RainDrop>(800)
  private val groundSplashes = ArrayList<GroundSplash>(256)
  private val waterSplashes = ArrayList<WaterSplash>(256)
  private val flakes = ArrayList<SnowFlake>(800)

  var rainVertexCount: Int = 0
    private set
  var rainFloats: FloatArray = FloatArray(0)
    private set

  var groundSplashVertexCount: Int = 0
    private set
  var groundSplashFloats: FloatArray = FloatArray(0)
    private set

  var waterSplashVertexCount: Int = 0
    private set
  var waterSplashFloats: FloatArray = FloatArray(0)
    private set

  var snowVertexCount: Int = 0
    private set
  var snowFloats: FloatArray = FloatArray(0)
    private set

  private val scratch25 = IntArray(25)
  private var simTime = 0f

  private fun nextRand(): Float {
    var x = seed
    x = x xor (x shl 13)
    x = x xor (x ushr 17)
    x = x xor (x shl 5)
    seed = x
    return ((x ushr 1) and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
  }

  fun clear() {
    rainVertexCount = 0
    groundSplashVertexCount = 0
    waterSplashVertexCount = 0
    snowVertexCount = 0
    groundSplashes.clear()
    waterSplashes.clear()
  }

  fun stepAndBuild(
    weather: WeatherType,
    rainCount: Int,
    snowCount: Int,
    snowTexWidth: Int,
    snowTexHeight: Int,
    dtSec: Float,
    camX: Float,
    camY: Float,
    camZ: Float,
    lookDirX: Float = 0f,
    lookDirY: Float = 0f,
    lookDirZ: Float = -1f,
    centerGroundWorldY: Float = camY - 0.8f,
    isLowFollowCam: Boolean = true,
    terrainCenterX: Float,
    terrainCenterZ: Float,
    track: EvoTrackData?,
    surfaceMode: TerrainSurfaceMode,
    anchorTileX: Int,
    anchorTileZ: Int,
  ) {
    val dt = dtSec.coerceIn(0.001f, 0.05f)
    simTime += dt

    if (weather != WeatherType.RAIN && weather != WeatherType.SNOW) {
      rainVertexCount = 0
      groundSplashVertexCount = 0
      waterSplashVertexCount = 0
      snowVertexCount = 0
      return
    }

    val terrain = track?.terrainData
    val refHeightFt = if (terrain != null) (terrain.minHeightFt + terrain.maxHeightFt) * 0.5f else 0f
    val waterWorldY =
      if (track != null && track.hasActiveWaterPlane && track.waterHeightFt != null) {
        (track.waterHeightFt - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
      } else {
        null
      }

    fun sampleSurfaceAtWorld(wx: Float, wz: Float): Pair<Float, Boolean> {
      if (terrain == null) return centerGroundWorldY to false
      val tileOffsetX = wx / EndlessTerrainBuilder.TILE_WORLD_SIZE
      val tileOffsetZ = wz / EndlessTerrainBuilder.TILE_WORLD_SIZE
      val tx = terrainCenterX + tileOffsetX
      val tz = terrainCenterZ + tileOffsetZ
      val hFt = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, tx, tz, surfaceMode, track.sitVersion, scratch25)
      val groundY = (hFt - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
      if (waterWorldY != null && waterWorldY > groundY + 0.0015f) {
        return waterWorldY to true
      }
      return groundY to false
    }

    // Camera-facing horizontal basis derived directly from lookDir (works identically in Free Cam where camX=camZ=0)
    val horizLen = sqrt(lookDirX * lookDirX + lookDirZ * lookDirZ)
    val fwdX: Float
    val fwdZ: Float
    if (horizLen >= 1e-4f) {
      fwdX = lookDirX / horizLen
      fwdZ = lookDirZ / horizLen
    } else {
      fwdX = 0f
      fwdZ = -1f
    }
    val rightX = -fwdZ
    val rightZ = fwdX

    // Full 3D camera basis for crisp pitched snow billboards
    val lookLen = sqrt(lookDirX * lookDirX + lookDirY * lookDirY + lookDirZ * lookDirZ).coerceAtLeast(1e-4f)
    val lx = lookDirX / lookLen
    val ly = lookDirY / lookLen
    val lz = lookDirZ / lookLen
    val camUpX = -lz * 0f - rightZ * ly // right=(rightX, 0, rightZ) => right x look
    val camUpY = rightZ * lx - rightX * lz
    val camUpZ = rightX * ly

    if (weather == WeatherType.RAIN) {
      snowVertexCount = 0
      val targetDrops = rainCount.coerceIn(20, 800)
      val spreadRadius = 0.85f
      val volCenterX = camX + fwdX * 0.45f
      val volCenterZ = camZ + fwdZ * 0.45f
      val topHeight = 1.25f

      while (drops.size < targetDrops) {
        val rx = (nextRand() * 2f - 1f) * spreadRadius
        val rz = (nextRand() * 2f - 1f) * spreadRadius
        val (hitY, _) = sampleSurfaceAtWorld(volCenterX + rx, volCenterZ + rz)
        val minY = hitY + 0.02f
        val span = maxOf(0.55f, (camY + topHeight) - minY)
        drops +=
          RainDrop(
            relX = rx,
            relZ = rz,
            worldY = minY + nextRand() * span,
            speedY = 2.6f + nextRand() * 1.4f,
            rightHalf = nextRand() >= 0.5f,
            scale = 0.78f + nextRand() * 0.45f,
          )
      }
      if (drops.size > targetDrops) {
        drops.subList(targetDrops, drops.size).clear()
      }

      val requiredRainFloats = targetDrops * 6 * 11
      if (rainFloats.size < requiredRainFloats) {
        rainFloats = FloatArray(requiredRainFloats)
      }

      var rIdx = 0
      for (i in 0 until targetDrops) {
        val d = drops[i]
        d.worldY -= d.speedY * dt
        val wx = volCenterX + d.relX
        val wz = volCenterZ + d.relZ
        val (hitY, isWater) = sampleSurfaceAtWorld(wx, wz)

        if (d.worldY <= hitY) {
          if (isWater) {
            if (waterSplashes.size < 160) {
              waterSplashes +=
                WaterSplash(
                  worldX = wx,
                  worldY = hitY + 0.002f,
                  worldZ = wz,
                  age = 0f,
                  duration = 0.42f + nextRand() * 0.18f,
                  maxRadius = 0.022f + nextRand() * 0.016f,
                )
            }
          } else {
            if (groundSplashes.size < 160) {
              groundSplashes +=
                GroundSplash(
                  worldX = wx,
                  worldY = hitY + 0.0015f,
                  worldZ = wz,
                  age = 0f,
                  duration = 0.20f + nextRand() * 0.08f,
                  size = 0.016f + nextRand() * 0.010f,
                )
            }
          }
          // Respawn raindrop above ground within visible canopy
          d.relX = (nextRand() * 2f - 1f) * spreadRadius
          d.relZ = (nextRand() * 2f - 1f) * spreadRadius
          val (newHitY, _) = sampleSurfaceAtWorld(volCenterX + d.relX, volCenterZ + d.relZ)
          val canopyTop = maxOf(newHitY + 0.85f, camY + topHeight * (0.65f + nextRand() * 0.45f))
          d.worldY = canopyTop
          d.rightHalf = nextRand() >= 0.5f
        } else if (d.worldY > maxOf(hitY + 1.25f, camY + topHeight + 0.5f)) {
          val minY = hitY + 0.02f
          val span = maxOf(0.55f, (camY + topHeight) - minY)
          d.worldY = minY + nextRand() * span
        }

        // raindrp1.raw scaled way down into crisp slender vertical streaks
        val halfW = 0.0038f * d.scale
        val streakH = 0.048f * d.scale
        val (u0, u1) = WeatherSpriteUvs.rainDropU(d.rightHalf)
        val drawX = volCenterX + d.relX
        val drawZ = volCenterZ + d.relZ
        val rx = rightX * halfW
        val rz = rightZ * halfW
        rIdx =
          writeQuad(
            arr = rainFloats,
            start = rIdx,
            x0 = drawX - rx, y0 = d.worldY + streakH, z0 = drawZ - rz, u0 = u0, v0 = 0f,
            x1 = drawX + rx, y1 = d.worldY + streakH, z1 = drawZ + rz, u1 = u1, v1 = 0f,
            x2 = drawX - rx, y2 = d.worldY, z2 = drawZ - rz, u2 = u0, v2 = 1f,
            x3 = drawX + rx, y3 = d.worldY, z3 = drawZ + rz, u3 = u1, v3 = 1f,
            alpha = 1f,
          )
      }
      rainVertexCount = rIdx / 11

      // Update & build rainsplt.raw (2-frame X-split ground splashes)
      var gWrite = 0
      val maxG = groundSplashes.size
      if (groundSplashFloats.size < maxG * 6 * 11) {
        groundSplashFloats = FloatArray(maxOf(256, maxG) * 6 * 11)
      }
      var gsIdx = 0
      for (i in 0 until groundSplashes.size) {
        val sp = groundSplashes[i]
        sp.age += dt
        if (sp.age < sp.duration) {
          groundSplashes[gWrite++] = sp
          val progress = (sp.age / sp.duration).coerceIn(0f, 1f)
          val frame = if (progress < 0.48f) 0 else 1
          val (u0, u1) = WeatherSpriteUvs.rainSplashU(frame)
          val hw = sp.size * (0.75f + progress * 0.6f)
          val h = sp.size * 1.15f
          val fade = (1f - progress).coerceIn(0f, 1f)
          val rx = rightX * hw
          val rz = rightZ * hw
          gsIdx =
            writeQuad(
              arr = groundSplashFloats,
              start = gsIdx,
              x0 = sp.worldX - rx, y0 = sp.worldY + h, z0 = sp.worldZ - rz, u0 = u0, v0 = 0f,
              x1 = sp.worldX + rx, y1 = sp.worldY + h, z1 = sp.worldZ + rz, u1 = u1, v1 = 0f,
              x2 = sp.worldX - rx, y2 = sp.worldY, z2 = sp.worldZ - rz, u2 = u0, v2 = 1f,
              x3 = sp.worldX + rx, y3 = sp.worldY, z3 = sp.worldZ + rz, u3 = u1, v3 = 1f,
              alpha = fade,
            )
        }
      }
      if (gWrite < groundSplashes.size) groundSplashes.subList(gWrite, groundSplashes.size).clear()
      groundSplashVertexCount = gsIdx / 11

      // Update & build rainspl2.raw (water ripple quads that scale outwards horizontally and fade out)
      var wWrite = 0
      val maxW = waterSplashes.size
      if (waterSplashFloats.size < maxW * 6 * 11) {
        waterSplashFloats = FloatArray(maxOf(256, maxW) * 6 * 11)
      }
      var wsIdx = 0
      for (i in 0 until waterSplashes.size) {
        val wp = waterSplashes[i]
        wp.age += dt
        if (wp.age < wp.duration) {
          waterSplashes[wWrite++] = wp
          val progress = (wp.age / wp.duration).coerceIn(0f, 1f)
          val rad = wp.maxRadius * (0.25f + progress * 0.95f)
          val fade = ((1f - progress) * (1f - progress)).coerceIn(0f, 1f)
          wsIdx =
            writeQuad(
              arr = waterSplashFloats,
              start = wsIdx,
              x0 = wp.worldX - rad, y0 = wp.worldY, z0 = wp.worldZ - rad, u0 = 0f, v0 = 0f,
              x1 = wp.worldX + rad, y1 = wp.worldY, z1 = wp.worldZ - rad, u1 = 1f, v1 = 0f,
              x2 = wp.worldX - rad, y2 = wp.worldY, z2 = wp.worldZ + rad, u2 = 0f, v2 = 1f,
              x3 = wp.worldX + rad, y3 = wp.worldY, z3 = wp.worldZ + rad, u3 = 1f, v3 = 1f,
              alpha = fade,
            )
        }
      }
      if (wWrite < waterSplashes.size) waterSplashes.subList(wWrite, waterSplashes.size).clear()
      waterSplashVertexCount = wsIdx / 11
    } else {
      // WeatherType.SNOW
      rainVertexCount = 0
      groundSplashVertexCount = 0
      waterSplashVertexCount = 0
      val targetFlakes = snowCount.coerceIn(20, 800)

      // Anchor snow volume forward inside the fog-clear visual frustum (fogStart=0.90, fogEnd=1.80)
      val spreadRadius = if (isLowFollowCam) 0.56f else 0.64f
      val focusDist = if (isLowFollowCam) 0.44f else 0.72f
      val volCenterX = camX + lx * focusDist
      val volCenterZ = camZ + lz * focusDist
      val focusY = camY + ly * focusDist

      fun verticalBandForHit(hitY: Float, hw: Float): Pair<Float, Float> {
        // Keep bottom quad edge strictly above ground/water surface (zero flakes below terrain)
        val minBottomY = hitY + maxOf(0.004f, hw * 1.15f)
        val bandBottomY =
          if (isLowFollowCam) {
            minBottomY
          } else {
            maxOf(minBottomY, focusY - 0.28f)
          }
        val bandTopY =
          if (isLowFollowCam) {
            maxOf(bandBottomY + 0.34f, camY + 0.34f)
          } else {
            maxOf(bandBottomY + 0.42f, focusY + 0.26f)
          }
        return bandBottomY to bandTopY
      }

      while (flakes.size < targetFlakes) {
        val rx = (nextRand() * 2f - 1f) * spreadRadius
        val rz = (nextRand() * 2f - 1f) * spreadRadius
        val flakeHw = 0.0014f + nextRand() * 0.0011f
        val (hitY, _) = sampleSurfaceAtWorld(volCenterX + rx, volCenterZ + rz)
        val (minY, maxY) = verticalBandForHit(hitY, flakeHw)
        flakes +=
          SnowFlake(
            relX = rx,
            relZ = rz,
            worldY = minY + nextRand() * (maxY - minY),
            fallSpeed = 0.16f + nextRand() * 0.16f,
            driftPhase = nextRand() * 6.283f,
            driftFreq = 0.85f + nextRand() * 1.15f,
            driftAmp = 0.08f + nextRand() * 0.10f,
            spriteIndex = (nextRand() * 16f).toInt().coerceIn(0, 15),
            size = flakeHw,
          )
      }
      if (flakes.size > targetFlakes) {
        flakes.subList(targetFlakes, flakes.size).clear()
      }

      val requiredSnowFloats = targetFlakes * 6 * 11
      if (snowFloats.size < requiredSnowFloats) {
        snowFloats = FloatArray(requiredSnowFloats)
      }

      var sIdx = 0
      for (i in 0 until targetFlakes) {
        val f = flakes[i]
        val breezeX = sin(simTime * f.driftFreq + f.driftPhase) * f.driftAmp
        val breezeZ = cos(simTime * f.driftFreq * 0.78f + f.driftPhase * 1.3f) * f.driftAmp * 0.75f
        f.relX += breezeX * dt
        f.relZ += breezeZ * dt
        f.worldY -= f.fallSpeed * dt

        // Wrap horizontally around visible forward volume
        if (f.relX > spreadRadius) f.relX -= spreadRadius * 2f
        if (f.relX < -spreadRadius) f.relX += spreadRadius * 2f
        if (f.relZ > spreadRadius) f.relZ -= spreadRadius * 2f
        if (f.relZ < -spreadRadius) f.relZ += spreadRadius * 2f

        var wx = volCenterX + f.relX
        var wz = volCenterZ + f.relZ
        var (hitY, _) = sampleSurfaceAtWorld(wx, wz)
        var (minY, maxY) = verticalBandForHit(hitY, f.size)

        if (f.worldY < minY) {
          // Hit ground/water or drifted over higher terrain: respawn inside upper visible band above terrain
          f.relX = (nextRand() * 2f - 1f) * spreadRadius
          f.relZ = (nextRand() * 2f - 1f) * spreadRadius
          wx = volCenterX + f.relX
          wz = volCenterZ + f.relZ
          hitY = sampleSurfaceAtWorld(wx, wz).first
          val band = verticalBandForHit(hitY, f.size)
          minY = band.first
          maxY = band.second
          f.worldY = minY + (0.60f + nextRand() * 0.40f) * (maxY - minY)
          f.spriteIndex = (nextRand() * 16f).toInt().coerceIn(0, 15)
        } else if (f.worldY > maxY + 0.14f) {
          f.worldY = minY + nextRand() * (maxY - minY)
        }

        val uv = WeatherSpriteUvs.snowFlakeUvRect(f.spriteIndex, snowTexWidth, snowTexHeight)
        val uPad = (uv[2] - uv[0]) * 0.015f
        val vPad = (uv[3] - uv[1]) * 0.015f
        val hw = f.size
        val centerX = wx
        val centerY = f.worldY + hw
        val centerZ = wz
        val rx = rightX * hw
        val rz = rightZ * hw
        val ux = camUpX * hw
        val uy = camUpY * hw
        val uz = camUpZ * hw
        sIdx =
          writeQuad(
            arr = snowFloats,
            start = sIdx,
            x0 = centerX - rx + ux, y0 = centerY + uy, z0 = centerZ - rz + uz, u0 = uv[0] + uPad, v0 = uv[1] + vPad,
            x1 = centerX + rx + ux, y1 = centerY + uy, z1 = centerZ + rz + uz, u1 = uv[2] - uPad, v1 = uv[1] + vPad,
            x2 = centerX - rx - ux, y2 = centerY - uy, z2 = centerZ - rz - uz, u2 = uv[0] + uPad, v2 = uv[3] - vPad,
            x3 = centerX + rx - ux, y3 = centerY - uy, z3 = centerZ + rz - uz, u3 = uv[2] - uPad, v3 = uv[3] - vPad,
            alpha = 0.92f,
          )
      }
      snowVertexCount = sIdx / 11
    }
  }

  private fun writeQuad(
    arr: FloatArray,
    start: Int,
    x0: Float, y0: Float, z0: Float, u0: Float, v0: Float,
    x1: Float, y1: Float, z1: Float, u1: Float, v1: Float,
    x2: Float, y2: Float, z2: Float, u2: Float, v2: Float,
    x3: Float, y3: Float, z3: Float, u3: Float, v3: Float,
    alpha: Float,
  ): Int {
    var idx = start
    // Tri 1: 0, 2, 1
    idx = writeVert(arr, idx, x0, y0, z0, u0, v0, alpha)
    idx = writeVert(arr, idx, x2, y2, z2, u2, v2, alpha)
    idx = writeVert(arr, idx, x1, y1, z1, u1, v1, alpha)
    // Tri 2: 1, 2, 3
    idx = writeVert(arr, idx, x1, y1, z1, u1, v1, alpha)
    idx = writeVert(arr, idx, x2, y2, z2, u2, v2, alpha)
    idx = writeVert(arr, idx, x3, y3, z3, u3, v3, alpha)
    return idx
  }

  private fun writeVert(
    arr: FloatArray,
    idx: Int,
    x: Float,
    y: Float,
    z: Float,
    u: Float,
    v: Float,
    alpha: Float,
  ): Int {
    var i = idx
    arr[i++] = x
    arr[i++] = y
    arr[i++] = z
    arr[i++] = 0f
    arr[i++] = 1f
    arr[i++] = 0f
    arr[i++] = u
    arr[i++] = v
    // Encode per-particle fade in vertex color aColor so expanding splashes fade cleanly
    arr[i++] = alpha
    arr[i++] = alpha
    arr[i++] = alpha
    return i
  }
}
