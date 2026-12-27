package com.example.render

import android.graphics.Bitmap
import com.example.model.DecodedTexture
import com.example.model.EvoTrackData
import com.example.model.TerrainGraphicsSettings
import com.example.model.TrackTerrainData
import kotlin.math.roundToInt

/**
 * Bakes the entire 256×256 terrain grid into a single merged distant-terrain texture
 * (512, 1024, 2048, or 4096 px square, powers of 2) matching 4x4 Evolution 2's far terrain ring.
 *
 * Uses tile-by-tile writing into an `RGB_565` [Bitmap] so even 4096×4096 (32 MB) never allocates
 * a transient 64 MB full-frame `IntArray`. Orientation matches [EndlessTerrainBuilder]'s confirmed
 * Y-flipped V + native `.TEX` rotation (`rot and 3`).
 */
object DistantTerrainTextureBuilder {

  fun sanitizeResolution(requestedSize: Int): Int {
    return TerrainGraphicsSettings.DISTANT_TEX_SIZES.minByOrNull {
      kotlin.math.abs(it - requestedSize)
    } ?: TerrainGraphicsSettings.DEFAULT_DISTANT_TEX_SIZE
  }

  /**
   * Bakes the entire wrapped track terrain into a single opaque `RGB_565` [Bitmap].
   * Each tile `(tx, tz)` is placed at `[tx * size / grid .. (tx+1) * size / grid)` so the distant
   * mesh can sample seamlessly with `u = worldTx / grid`, `v = worldTz / grid` and `GL_REPEAT`.
   */
  fun buildMergedBitmap(
    track: EvoTrackData,
    atlasTexture: DecodedTexture?,
    requestedSize: Int = TerrainGraphicsSettings.DEFAULT_DISTANT_TEX_SIZE,
    applyShadows: Boolean = true,
    onProgress: (Float) -> Unit = {},
  ): Bitmap? {
    val terrain = track.terrainData ?: return null
    val grid = terrain.gridSize
    if (grid < 2) return null

    val size = sanitizeResolution(requestedSize)
    var bitmap: Bitmap? = null
    return runCatching {
      val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
      bitmap = bmp
      val maxTilePx = ((size + grid - 1) / grid).coerceAtLeast(1)
      val tileBuf = IntArray(maxTilePx * maxTilePx)

      val atlasCols = track.atlasColumns
      val atlasRows = track.atlasRows
      val tileToSlot = track.atlasTileToSlot
      val hasAtlas =
        atlasTexture != null &&
          atlasCols > 0 &&
          atlasRows > 0 &&
          atlasTexture.width >= atlasCols &&
          atlasTexture.height >= atlasRows &&
          atlasTexture.argbPixels.size >= atlasTexture.width * atlasTexture.height &&
          tileToSlot.isNotEmpty()
      val cellW = if (hasAtlas) (atlasTexture!!.width / atlasCols).coerceAtLeast(1) else 0
      val cellH = if (hasAtlas) (atlasTexture!!.height / atlasRows).coerceAtLeast(1) else 0
      val heightRange = (terrain.maxHeightFt - terrain.minHeightFt).coerceAtLeast(1f)
      val uvCorners = FloatArray(8)
      val reportStep = (grid / 16).coerceAtLeast(1)

      for (tz in 0 until grid) {
        val dstY0 = (tz * size) / grid
        val dstY1 = ((tz + 1) * size) / grid
        val tileH = (dstY1 - dstY0).coerceAtLeast(1)
        if (dstY0 >= size) continue
        val clampedH = tileH.coerceAtMost(size - dstY0)

        for (tx in 0 until grid) {
          val dstX0 = (tx * size) / grid
          val dstX1 = ((tx + 1) * size) / grid
          val tileW = (dstX1 - dstX0).coerceAtLeast(1)
          if (dstX0 >= size) continue
          val clampedW = tileW.coerceAtMost(size - dstX0)

          bakeSingleTile(
            terrain = terrain,
            tx = tx,
            tz = tz,
            heightRange = heightRange,
            applyShadows = applyShadows,
            atlasTexture = if (hasAtlas) atlasTexture else null,
            atlasCols = atlasCols,
            cellW = cellW,
            cellH = cellH,
            tileToSlot = tileToSlot,
            uvCorners = uvCorners,
            outBuf = tileBuf,
            dstW = clampedW,
            dstH = clampedH,
          )
          bmp.setPixels(tileBuf, 0, clampedW, dstX0, dstY0, clampedW, clampedH)
        }
        if (tz % reportStep == 0 || tz == grid - 1) {
          onProgress((tz + 1).toFloat() / grid.toFloat())
        }
      }
      bmp
    }.onFailure {
      bitmap?.let { if (!it.isRecycled) it.recycle() }
    }.getOrNull()
  }

  /**
   * Pure-Kotlin pixel array bake (used by JVM/Robolectric tests without Bitmap readback overhead).
   */
  fun bakeMergedPixels(
    track: EvoTrackData,
    atlasTexture: DecodedTexture?,
    requestedSize: Int = TerrainGraphicsSettings.DEFAULT_DISTANT_TEX_SIZE,
    applyShadows: Boolean = true,
  ): IntArray? {
    val terrain = track.terrainData ?: return null
    val grid = terrain.gridSize
    if (grid < 2) return null

    val size = sanitizeResolution(requestedSize)
    val out = IntArray(size * size)
    val maxTilePx = ((size + grid - 1) / grid).coerceAtLeast(1)
    val tileBuf = IntArray(maxTilePx * maxTilePx)

    val atlasCols = track.atlasColumns
    val atlasRows = track.atlasRows
    val tileToSlot = track.atlasTileToSlot
    val hasAtlas =
      atlasTexture != null &&
        atlasCols > 0 &&
        atlasRows > 0 &&
        atlasTexture.width >= atlasCols &&
        atlasTexture.height >= atlasRows &&
        atlasTexture.argbPixels.size >= atlasTexture.width * atlasTexture.height &&
        tileToSlot.isNotEmpty()
    val cellW = if (hasAtlas) (atlasTexture!!.width / atlasCols).coerceAtLeast(1) else 0
    val cellH = if (hasAtlas) (atlasTexture!!.height / atlasRows).coerceAtLeast(1) else 0
    val heightRange = (terrain.maxHeightFt - terrain.minHeightFt).coerceAtLeast(1f)
    val uvCorners = FloatArray(8)

    for (tz in 0 until grid) {
      val dstY0 = (tz * size) / grid
      val dstY1 = ((tz + 1) * size) / grid
      if (dstY0 >= size) continue
      val clampedH = (dstY1 - dstY0).coerceAtLeast(1).coerceAtMost(size - dstY0)

      for (tx in 0 until grid) {
        val dstX0 = (tx * size) / grid
        val dstX1 = ((tx + 1) * size) / grid
        if (dstX0 >= size) continue
        val clampedW = (dstX1 - dstX0).coerceAtLeast(1).coerceAtMost(size - dstX0)

        bakeSingleTile(
          terrain = terrain,
          tx = tx,
          tz = tz,
          heightRange = heightRange,
          applyShadows = applyShadows,
          atlasTexture = if (hasAtlas) atlasTexture else null,
          atlasCols = atlasCols,
          cellW = cellW,
          cellH = cellH,
          tileToSlot = tileToSlot,
          uvCorners = uvCorners,
          outBuf = tileBuf,
          dstW = clampedW,
          dstH = clampedH,
        )
        for (dy in 0 until clampedH) {
          System.arraycopy(tileBuf, dy * clampedW, out, (dstY0 + dy) * size + dstX0, clampedW)
        }
      }
    }
    return out
  }

  private fun bakeSingleTile(
    terrain: TrackTerrainData,
    tx: Int,
    tz: Int,
    heightRange: Float,
    applyShadows: Boolean,
    atlasTexture: DecodedTexture?,
    atlasCols: Int,
    cellW: Int,
    cellH: Int,
    tileToSlot: Map<Int, Int>,
    uvCorners: FloatArray,
    outBuf: IntArray,
    dstW: Int,
    dstH: Int,
  ) {
    val clrIdx = terrain.clrIndexAt(tx, tz)
    val sdwIdx = if (applyShadows) terrain.sdwIndexAt(tx, tz) else TrackTerrainData.UNSHADOWED_MARKER
    val hasShadow =
      applyShadows && sdwIdx != TrackTerrainData.UNSHADOWED_MARKER && sdwIdx in terrain.texEntries.indices
    val chosenEntryIdx =
      when {
        hasShadow && tileToSlot.containsKey(sdwIdx) -> sdwIdx
        clrIdx in terrain.texEntries.indices -> clrIdx
        else -> -1
      }
    val slot = if (atlasTexture != null && chosenEntryIdx >= 0) tileToSlot[chosenEntryIdx] else null

    if (slot == null || atlasTexture == null) {
      val hAvg =
        (terrain.heightAt(tx, tz) +
          terrain.heightAt(tx + 1, tz) +
          terrain.heightAt(tx, tz + 1) +
          terrain.heightAt(tx + 1, tz + 1)) * 0.25f
      val col = fallbackTileColorRgb(terrain, heightRange, hAvg, clrIdx, hasShadow)
      val argb =
        (0xFF shl 24) or
          ((col.first * 255f).roundToInt().coerceIn(0, 255) shl 16) or
          ((col.second * 255f).roundToInt().coerceIn(0, 255) shl 8) or
          (col.third * 255f).roundToInt().coerceIn(0, 255)
      val count = dstW * dstH
      for (i in 0 until count) {
        outBuf[i] = argb
      }
      return
    }

    val rot = if (chosenEntryIdx >= 0) terrain.texEntries[chosenEntryIdx].rotation else 0
    fillNormalizedTileUvs(uvCorners, rot)

    val srcBaseX = (slot % atlasCols) * cellW
    val srcBaseY = (slot / atlasCols) * cellH
    val atlasW = atlasTexture.width
    val atlasPixels = atlasTexture.argbPixels
    val tint = if (hasShadow && chosenEntryIdx != sdwIdx) 0.58f else 1.0f
    val maxSx = (cellW - 1).coerceAtLeast(0)
    val maxSy = (cellH - 1).coerceAtLeast(0)

    // Light box-averaging when downsampling a detailed atlas cell into a smaller distant tile block
    val samplesX = (cellW / dstW).coerceIn(1, 3)
    val samplesY = (cellH / dstH).coerceIn(1, 3)
    val sampleCount = samplesX * samplesY

    for (dy in 0 until dstH) {
      val rowOff = dy * dstW
      for (dx in 0 until dstW) {
        if (sampleCount == 1) {
          val fx = (dx + 0.5f) / dstW
          val fz = (dy + 0.5f) / dstH
          val su = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx, fz)
          val sv = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx, fz)
          val sx = (su * maxSx).roundToInt().coerceIn(0, maxSx)
          val sy = (sv * maxSy).roundToInt().coerceIn(0, maxSy)
          val px = atlasPixels[(srcBaseY + sy) * atlasW + (srcBaseX + sx)]
          outBuf[rowOff + dx] = applyTint(px, tint)
        } else {
          var rSum = 0
          var gSum = 0
          var bSum = 0
          for (oy in 0 until samplesY) {
            val fz = (dy + (oy + 0.5f) / samplesY) / dstH
            for (ox in 0 until samplesX) {
              val fx = (dx + (ox + 0.5f) / samplesX) / dstW
              val su = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx, fz)
              val sv = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx, fz)
              val sx = (su * maxSx).roundToInt().coerceIn(0, maxSx)
              val sy = (sv * maxSy).roundToInt().coerceIn(0, maxSy)
              val px = atlasPixels[(srcBaseY + sy) * atlasW + (srcBaseX + sx)]
              rSum += (px shr 16) and 0xFF
              gSum += (px shr 8) and 0xFF
              bSum += px and 0xFF
            }
          }
          val r = ((rSum / sampleCount) * tint).roundToInt().coerceIn(0, 255)
          val g = ((gSum / sampleCount) * tint).roundToInt().coerceIn(0, 255)
          val b = ((bSum / sampleCount) * tint).roundToInt().coerceIn(0, 255)
          outBuf[rowOff + dx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
      }
    }
  }

  private fun applyTint(argb: Int, tint: Float): Int {
    if (tint >= 0.999f) return argb or (0xFF shl 24)
    val r = (((argb shr 16) and 0xFF) * tint).roundToInt().coerceIn(0, 255)
    val g = (((argb shr 8) and 0xFF) * tint).roundToInt().coerceIn(0, 255)
    val b = ((argb and 0xFF) * tint).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
  }

  /**
   * Matches [EndlessTerrainBuilder]'s confirmed tile UV orientation:
   * flipped V (`v0 = 1f`, `v1 = 0f`) with native `.TEX` rotation (`rot and 3`).
   */
  private fun fillNormalizedTileUvs(uvCorners: FloatArray, rot: Int) {
    val u0 = 0f
    val u1 = 1f
    val v0 = 1f
    val v1 = 0f
    when (rot and 3) {
      1 -> {
        uvCorners[0] = u0; uvCorners[1] = v1
        uvCorners[2] = u0; uvCorners[3] = v0
        uvCorners[4] = u1; uvCorners[5] = v1
        uvCorners[6] = u1; uvCorners[7] = v0
      }
      2 -> {
        uvCorners[0] = u1; uvCorners[1] = v1
        uvCorners[2] = u0; uvCorners[3] = v1
        uvCorners[4] = u1; uvCorners[5] = v0
        uvCorners[6] = u0; uvCorners[7] = v0
      }
      3 -> {
        uvCorners[0] = u1; uvCorners[1] = v0
        uvCorners[2] = u1; uvCorners[3] = v1
        uvCorners[4] = u0; uvCorners[5] = v0
        uvCorners[6] = u0; uvCorners[7] = v1
      }
      else -> {
        uvCorners[0] = u0; uvCorners[1] = v0
        uvCorners[2] = u1; uvCorners[3] = v0
        uvCorners[4] = u0; uvCorners[5] = v1
        uvCorners[6] = u1; uvCorners[7] = v1
      }
    }
  }

  private fun bilerp(c00: Float, c10: Float, c01: Float, c11: Float, fx: Float, fz: Float): Float {
    val top = c00 + (c10 - c00) * fx
    val bot = c01 + (c11 - c01) * fx
    return top + (bot - top) * fz
  }

  internal fun fallbackTileColorRgb(
    terrain: TrackTerrainData,
    heightRange: Float,
    hFt: Float,
    clrIdx: Int,
    shadowed: Boolean,
  ): Triple<Float, Float, Float> {
    val norm = ((hFt - terrain.minHeightFt) / heightRange).coerceIn(0f, 1f)
    val baseR: Float
    val baseG: Float
    val baseB: Float
    when {
      norm < 0.22f -> {
        baseR = 0.42f; baseG = 0.34f; baseB = 0.25f
      }
      norm < 0.50f -> {
        baseR = 0.69f; baseG = 0.46f; baseB = 0.26f
      }
      norm < 0.78f -> {
        baseR = 0.80f; baseG = 0.53f; baseB = 0.28f
      }
      else -> {
        baseR = 0.90f; baseG = 0.73f; baseB = 0.47f
      }
    }
    val jitter = if (clrIdx >= 0) (((clrIdx * 37) % 19) - 9) * 0.011f else 0f
    val shade = if (shadowed) 0.52f else 1.0f
    return Triple(
      ((baseR + jitter) * shade).coerceIn(0.08f, 1f),
      ((baseG + jitter * 0.8f) * shade).coerceIn(0.08f, 1f),
      ((baseB + jitter * 0.5f) * shade).coerceIn(0.08f, 1f),
    )
  }
}
