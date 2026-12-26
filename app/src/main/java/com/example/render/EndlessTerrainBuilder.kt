package com.example.render

import com.example.model.EvoTrackData
import com.example.model.TerrainSubdivision
import com.example.model.TerrainSurfaceMode
import com.example.model.TrackTerrainData
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

data class EndlessTerrainMesh(
  val triFloats: FloatArray,
  val triVertexCount: Int,
  val wireFloats: FloatArray,
  val wireVertexCount: Int,
  val markerFloats: FloatArray,
  val markerVertexCount: Int,
  val propMarkerFloats: FloatArray,
  val propMarkerVertexCount: Int,
  val texturedTileCount: Int,
  val shadowedTileCount: Int,
  val centerTileX: Int,
  val centerTileZ: Int,
  val centerHeightFt: Float,
  val usesPerTileAtlas: Boolean,
  val effectiveSurfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.SPLINE_EVO,
  val effectiveSubdivisionSteps: Int = 1,
  val subQuadCount: Int = 0,
)

/**
 * Dynamically generates a local, seamlessly looping terrain patch around `(centerTileX, centerTileZ)`
 * from a 256×256 4x4 Evolution heightmap + `.CLR` tile texture map + `.SDW` shadow map + `.TEX` table.
 *
 * Uses [TerrainSplineProcessor] to faithfully run Evo 1/2 `CGround::splineRange` (bicubic Catmull-Rom)
 * or MTM 1/2 / EvoR `CGround::flattenRange` (`flattenTile1` / `flattenTile2`) across each tile's 4×4
 * sub-grid, matching the original engine's alternating-parity diagonal triangulation.
 */
object EndlessTerrainBuilder {

  const val DEFAULT_RENDER_RADIUS = 40
  const val FLOATS_PER_VERTEX = 11

  /** Safe max radius for full native 4×4 sub-grid (~153k verts at radius 20). */
  const val MAX_FULL_4X4_RADIUS = 22

  /** World-unit scaling so an 80-tile window fits comfortably in the GL camera frustum. */
  const val TILE_WORLD_SIZE = 0.09f
  const val HEIGHT_WORLD_SCALE = 0.0065f

  fun effectiveSubdivisionSteps(
    surfaceMode: TerrainSurfaceMode,
    subdivision: TerrainSubdivision,
    radius: Int,
  ): Int {
    if (surfaceMode == TerrainSurfaceMode.RAW) return 1
    return when (subdivision) {
      TerrainSubdivision.LOW -> 1
      TerrainSubdivision.MEDIUM -> if (radius > 44) 1 else 2
      TerrainSubdivision.FULL -> if (radius > MAX_FULL_4X4_RADIUS) 2 else 4
    }
  }

  fun buildWindow(
    track: EvoTrackData,
    centerX: Float,
    centerZ: Float,
    renderRadius: Int = DEFAULT_RENDER_RADIUS,
    applyShadows: Boolean = true,
    includeProps: Boolean = true,
    includeWaypoints: Boolean = true,
    surfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    subdivision: TerrainSubdivision = TerrainSubdivision.MEDIUM,
    textureRotationOffset: Int = 0,
    textureIndexOffset: Int = 0,
    flipTextureX: Boolean = false,
    flipTextureY: Boolean = false,
  ): EndlessTerrainMesh? {
    val terrain = track.terrainData ?: return null
    val grid = terrain.gridSize
    if (grid < 4) return null

    val radius = renderRadius.coerceIn(10, 64)
    val baseTileX = floor(centerX.toDouble()).toInt()
    val baseTileZ = floor(centerZ.toDouble()).toInt()
    val fracX = centerX - baseTileX
    val fracZ = centerZ - baseTileZ
    val centerHeightFt = terrain.heightAt(baseTileX, baseTileZ)
    val refHeightFt = (terrain.minHeightFt + terrain.maxHeightFt) * 0.5f
    val heightRange = (terrain.maxHeightFt - terrain.minHeightFt).coerceAtLeast(1f)

    val resolvedMode = TerrainSplineProcessor.resolveEffectiveMode(surfaceMode, track.sitVersion)
    val subSteps = effectiveSubdivisionSteps(resolvedMode, subdivision, radius)
    val subStride = TerrainSplineProcessor.SUB_GRID / subSteps // 4, 2, or 1

    val side = radius * 2
    val subGridPatch =
      if (subSteps > 1) {
        TerrainSplineProcessor.buildSubGrid(
          terrain = terrain,
          minTileX = baseTileX - radius,
          minTileZ = baseTileZ - radius,
          tilesX = side,
          tilesZ = side,
          requestedMode = resolvedMode,
          sitVersion = track.sitVersion,
        )
      } else {
        null
      }

    val totalTiles = side * side
    val totalSubQuads = totalTiles * subSteps * subSteps
    val triFloats = FloatArray(totalSubQuads * 6 * FLOATS_PER_VERTEX)
    val wireFloats = FloatArray(totalSubQuads * 6 * 3) // top, left, diagonal edges per sub-quad
    var tIdx = 0
    var wIdx = 0
    var texturedTiles = 0
    var shadowedTiles = 0

    val atlasCols = track.atlasColumns
    val atlasRows = track.atlasRows
    val tileToSlot = track.atlasTileToSlot
    val hasAtlas = atlasCols > 0 && atlasRows > 0 && tileToSlot.isNotEmpty()
    val cellU = if (hasAtlas) 1f / atlasCols else 1f
    val cellV = if (hasAtlas) 1f / atlasRows else 1f
    val insetU = if (hasAtlas) cellU * 0.04f else 0f
    val insetV = if (hasAtlas) cellV * 0.04f else 0f

    fun sampleSubWorldPos(
      tileRelX: Int,
      tileRelZ: Int,
      rx: Int,
      rz: Int,
      subX: Int,
      subZ: Int,
    ): Triple<Float, Float, Float> {
      val wx = (rx + subX / 4f - fracX) * TILE_WORLD_SIZE
      val wz = (rz + subZ / 4f - fracZ) * TILE_WORLD_SIZE
      val h =
        if (subGridPatch != null) {
          subGridPatch.heightAtSub(tileRelX, tileRelZ, subX, subZ)
        } else {
          terrain.heightAt(baseTileX + rx + (if (subX >= 4) 1 else 0), baseTileZ + rz + (if (subZ >= 4) 1 else 0))
        }
      val wy = (h - refHeightFt) * HEIGHT_WORLD_SCALE
      return Triple(wx, wy, wz)
    }

    fun fallbackTileColor(hFt: Float, clrIdx: Int, shadowed: Boolean): Triple<Float, Float, Float> {
      val norm = ((hFt - terrain.minHeightFt) / heightRange).coerceIn(0f, 1f)
      val baseR: Float
      val baseG: Float
      val baseB: Float
      when {
        norm < 0.22f -> {
          baseR = 0.42f; baseG = 0.34f; baseB = 0.25f // dry wash / canyon floor
        }
        norm < 0.50f -> {
          baseR = 0.69f; baseG = 0.46f; baseB = 0.26f // desert dirt
        }
        norm < 0.78f -> {
          baseR = 0.80f; baseG = 0.53f; baseB = 0.28f // sandstone slope
        }
        else -> {
          baseR = 0.90f; baseG = 0.73f; baseB = 0.47f // mesa ridge
        }
      }
      // Subtle deterministic variation per tile index so individual tiles are visually distinct
      val jitter = if (clrIdx >= 0) (((clrIdx * 37) % 19) - 9) * 0.011f else 0f
      val shade = if (shadowed) 0.52f else 1.0f
      return Triple(
        ((baseR + jitter) * shade).coerceIn(0.08f, 1f),
        ((baseG + jitter * 0.8f) * shade).coerceIn(0.08f, 1f),
        ((baseB + jitter * 0.5f) * shade).coerceIn(0.08f, 1f),
      )
    }

    // 4 rotated UV corners for a tile (0=0°, 1=90°, 2=180°, 3=270°)
    val uvCorners = FloatArray(8)
    fun fillTileUvs(slot: Int?, rot: Int) {
      if (slot == null || !hasAtlas) {
        uvCorners[0] = 0f; uvCorners[1] = 0f
        uvCorners[2] = 1f; uvCorners[3] = 0f
        uvCorners[4] = 0f; uvCorners[5] = 1f
        uvCorners[6] = 1f; uvCorners[7] = 1f
        return
      }
      val col = slot % atlasCols
      val row = slot / atlasCols
      var u0 = col * cellU + insetU
      var u1 = (col + 1) * cellU - insetU
      var v0 = row * cellV + insetV
      var v1 = (row + 1) * cellV - insetV
      if (flipTextureX) {
        val tmp = u0
        u0 = u1
        u1 = tmp
      }
      if (flipTextureY) {
        val tmp = v0
        v0 = v1
        v1 = tmp
      }
      // 4x4 Evolution tile orientation is rotated 180 degrees relative to our GL X/Z grid,
      // plus any live debug rotation offset (steps of 90 degrees CW).
      when ((rot + 2 + textureRotationOffset) and 3) {
        1 -> { // 90 deg CW
          uvCorners[0] = u0; uvCorners[1] = v1
          uvCorners[2] = u0; uvCorners[3] = v0
          uvCorners[4] = u1; uvCorners[5] = v1
          uvCorners[6] = u1; uvCorners[7] = v0
        }
        2 -> { // 180 deg
          uvCorners[0] = u1; uvCorners[1] = v1
          uvCorners[2] = u0; uvCorners[3] = v1
          uvCorners[4] = u1; uvCorners[5] = v0
          uvCorners[6] = u0; uvCorners[7] = v0
        }
        3 -> { // 270 deg CW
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

    fun bilerp(c00: Float, c10: Float, c01: Float, c11: Float, fx: Float, fz: Float): Float {
      val top = c00 + (c10 - c00) * fx
      val bot = c01 + (c11 - c01) * fx
      return top + (bot - top) * fz
    }

    for (rz in -radius until radius) {
      val tileRelZ = rz + radius
      for (rx in -radius until radius) {
        val tileRelX = rx + radius
        val worldTx = baseTileX + rx
        val worldTz = baseTileZ + rz
        val tx = terrain.wrapCoord(worldTx)
        val tz = terrain.wrapCoord(worldTz)

        val rawClrIdx = terrain.clrIndexAt(tx, tz)
        val clrIdx = if (rawClrIdx >= 0) rawClrIdx + textureIndexOffset else rawClrIdx
        val rawSdwIdx = if (applyShadows) terrain.sdwIndexAt(tx, tz) else TrackTerrainData.UNSHADOWED_MARKER
        val sdwIdx =
          if (applyShadows && rawSdwIdx != TrackTerrainData.UNSHADOWED_MARKER) {
            rawSdwIdx + textureIndexOffset
          } else {
            TrackTerrainData.UNSHADOWED_MARKER
          }
        val hasShadow = applyShadows && sdwIdx != TrackTerrainData.UNSHADOWED_MARKER && sdwIdx in terrain.texEntries.indices
        if (hasShadow) shadowedTiles++

        val chosenEntryIdx =
          when {
            hasShadow && tileToSlot.containsKey(sdwIdx) -> sdwIdx
            clrIdx in terrain.texEntries.indices -> clrIdx
            else -> -1
          }
        val slot = if (hasAtlas && chosenEntryIdx >= 0) tileToSlot[chosenEntryIdx] else null
        val rot = if (chosenEntryIdx >= 0) terrain.texEntries[chosenEntryIdx].rotation else 0
        if (slot != null) texturedTiles++
        fillTileUvs(slot, rot)

        val hAvg =
          (terrain.heightAt(tx, tz) + terrain.heightAt(tx + 1, tz) + terrain.heightAt(tx, tz + 1) + terrain.heightAt(tx + 1, tz + 1)) * 0.25f
        val tileCol =
          if (slot != null) {
            val tint = if (hasShadow && chosenEntryIdx != sdwIdx) 0.58f else 1.0f
            Triple(tint, tint, tint)
          } else {
            fallbackTileColor(hAvg, clrIdx, hasShadow)
          }

        // Match `CGround::flattenTile` diagonal parity:
        // (wx & 1) == (wz & 1) -> flattenTile1 (shared diagonal p00 -> p11)
        // else                 -> flattenTile2 (shared diagonal p01 -> p10)
        val useDiag00To11 = (worldTx and 1) == (worldTz and 1)

        for (sz in 0 until subSteps) {
          val s0z = sz * subStride
          val s1z = s0z + subStride
          val fz0 = s0z / 4f
          val fz1 = s1z / 4f
          for (sx in 0 until subSteps) {
            val s0x = sx * subStride
            val s1x = s0x + subStride
            val fx0 = s0x / 4f
            val fx1 = s1x / 4f

            val p00 = sampleSubWorldPos(tileRelX, tileRelZ, rx, rz, s0x, s0z)
            val p10 = sampleSubWorldPos(tileRelX, tileRelZ, rx, rz, s1x, s0z)
            val p01 = sampleSubWorldPos(tileRelX, tileRelZ, rx, rz, s0x, s1z)
            val p11 = sampleSubWorldPos(tileRelX, tileRelZ, rx, rz, s1x, s1z)

            val u00 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx0, fz0)
            val v00 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx0, fz0)
            val u10 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx1, fz0)
            val v10 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx1, fz0)
            val u01 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx0, fz1)
            val v01 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx0, fz1)
            val u11 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx1, fz1)
            val v11 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx1, fz1)

            if (useDiag00To11) {
              // Tri 1: (p00, p01, p11)
              val n1 = triNormal(p00, p01, p11)
              tIdx = writeVert(triFloats, tIdx, p00, n1.first, n1.second, n1.third, u00, v00, tileCol)
              tIdx = writeVert(triFloats, tIdx, p01, n1.first, n1.second, n1.third, u01, v01, tileCol)
              tIdx = writeVert(triFloats, tIdx, p11, n1.first, n1.second, n1.third, u11, v11, tileCol)

              // Tri 2: (p00, p11, p10)
              val n2 = triNormal(p00, p11, p10)
              tIdx = writeVert(triFloats, tIdx, p00, n2.first, n2.second, n2.third, u00, v00, tileCol)
              tIdx = writeVert(triFloats, tIdx, p11, n2.first, n2.second, n2.third, u11, v11, tileCol)
              tIdx = writeVert(triFloats, tIdx, p10, n2.first, n2.second, n2.third, u10, v10, tileCol)

              wIdx = writeEdge(wireFloats, wIdx, p00, p10)
              wIdx = writeEdge(wireFloats, wIdx, p00, p01)
              wIdx = writeEdge(wireFloats, wIdx, p00, p11)
            } else {
              // Tri 1: (p00, p01, p10)
              val n1 = triNormal(p00, p01, p10)
              tIdx = writeVert(triFloats, tIdx, p00, n1.first, n1.second, n1.third, u00, v00, tileCol)
              tIdx = writeVert(triFloats, tIdx, p01, n1.first, n1.second, n1.third, u01, v01, tileCol)
              tIdx = writeVert(triFloats, tIdx, p10, n1.first, n1.second, n1.third, u10, v10, tileCol)

              // Tri 2: (p10, p01, p11)
              val n2 = triNormal(p10, p01, p11)
              tIdx = writeVert(triFloats, tIdx, p10, n2.first, n2.second, n2.third, u10, v10, tileCol)
              tIdx = writeVert(triFloats, tIdx, p01, n2.first, n2.second, n2.third, u01, v01, tileCol)
              tIdx = writeVert(triFloats, tIdx, p11, n2.first, n2.second, n2.third, u11, v11, tileCol)

              wIdx = writeEdge(wireFloats, wIdx, p00, p10)
              wIdx = writeEdge(wireFloats, wIdx, p00, p01)
              wIdx = writeEdge(wireFloats, wIdx, p01, p10)
            }
          }
        }
      }
    }

    // Wrap world coordinates into the local [-radius, +radius) tile window
    fun wrappedDeltaTile(targetTile: Float, centerTile: Float): Float {
      var d = targetTile - centerTile
      val half = grid * 0.5f
      while (d > half) d -= grid
      while (d < -half) d += grid
      return d
    }

    val markerList = mutableListOf<Float>()
    if (includeWaypoints && track.waypoints.isNotEmpty()) {
      for (i in track.waypoints.indices) {
        val wp = track.waypoints[i]
        val dx = wrappedDeltaTile(wp.x / terrain.tileSizeFt, centerX)
        val dz = wrappedDeltaTile(wp.z / terrain.tileSizeFt, centerZ)
        if (abs(dx) <= radius + 4f && abs(dz) <= radius + 4f) {
          val wx = dx * TILE_WORLD_SIZE
          val wz = dz * TILE_WORLD_SIZE
          val wy = (wp.y - refHeightFt) * HEIGHT_WORLD_SCALE
          markerList += listOf(wx, wy, wz, wx, wy + 0.55f, wz)
          val nextWp = track.waypoints[(i + 1) % track.waypoints.size]
          val ndx = wrappedDeltaTile(nextWp.x / terrain.tileSizeFt, centerX)
          val ndz = wrappedDeltaTile(nextWp.z / terrain.tileSizeFt, centerZ)
          if (abs(ndx - dx) <= radius && abs(ndz - dz) <= radius) {
            val nwx = ndx * TILE_WORLD_SIZE
            val nwz = ndz * TILE_WORLD_SIZE
            val nwy = (nextWp.y - refHeightFt) * HEIGHT_WORLD_SCALE
            markerList += listOf(wx, wy + 0.14f, wz, nwx, nwy + 0.14f, nwz)
          }
        }
      }
    }

    val propList = mutableListOf<Float>()
    if (includeProps && track.placedObjects.isNotEmpty()) {
      for (obj in track.placedObjects) {
        val dx = wrappedDeltaTile(obj.x / terrain.tileSizeFt, centerX)
        val dz = wrappedDeltaTile(obj.z / terrain.tileSizeFt, centerZ)
        if (abs(dx) <= radius && abs(dz) <= radius) {
          val wx = dx * TILE_WORLD_SIZE
          val wz = dz * TILE_WORLD_SIZE
          val wy = (obj.y - refHeightFt) * HEIGHT_WORLD_SCALE
          propList += listOf(wx, wy, wz, wx, wy + 0.22f, wz)
          val s = 0.05f
          val yaw = Math.toRadians(obj.yawDeg.toDouble()).toFloat()
          val ox = cos(yaw) * s
          val oz = sin(yaw) * s
          propList += listOf(wx - ox, wy + 0.22f, wz - oz, wx + ox, wy + 0.22f, wz + oz)
        }
      }
    }

    return EndlessTerrainMesh(
      triFloats = triFloats,
      triVertexCount = tIdx / FLOATS_PER_VERTEX,
      wireFloats = wireFloats.copyOf(wIdx),
      wireVertexCount = wIdx / 3,
      markerFloats = markerList.toFloatArray(),
      markerVertexCount = markerList.size / 3,
      propMarkerFloats = propList.toFloatArray(),
      propMarkerVertexCount = propList.size / 3,
      texturedTileCount = texturedTiles,
      shadowedTileCount = shadowedTiles,
      centerTileX = terrain.wrapCoord(baseTileX),
      centerTileZ = terrain.wrapCoord(baseTileZ),
      centerHeightFt = centerHeightFt,
      usesPerTileAtlas = hasAtlas,
      effectiveSurfaceMode = resolvedMode,
      effectiveSubdivisionSteps = subSteps,
      subQuadCount = totalSubQuads,
    )
  }

  private fun triNormal(
    a: Triple<Float, Float, Float>,
    b: Triple<Float, Float, Float>,
    c: Triple<Float, Float, Float>,
  ): Triple<Float, Float, Float> {
    val ux = b.first - a.first
    val uy = b.second - a.second
    val uz = b.third - a.third
    val vx = c.first - a.first
    val vy = c.second - a.second
    val vz = c.third - a.third
    val nx = uy * vz - uz * vy
    val ny = uz * vx - ux * vz
    val nz = ux * vy - uy * vx
    val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
    return Triple(nx / len, ny / len, nz / len)
  }

  private fun writeVert(
    arr: FloatArray,
    startIdx: Int,
    pos: Triple<Float, Float, Float>,
    nx: Float,
    ny: Float,
    nz: Float,
    u: Float,
    v: Float,
    col: Triple<Float, Float, Float>,
  ): Int {
    var i = startIdx
    arr[i++] = pos.first
    arr[i++] = pos.second
    arr[i++] = pos.third
    arr[i++] = nx
    arr[i++] = ny
    arr[i++] = nz
    arr[i++] = u
    arr[i++] = v
    arr[i++] = col.first
    arr[i++] = col.second
    arr[i++] = col.third
    return i
  }

  private fun writeEdge(
    arr: FloatArray,
    startIdx: Int,
    a: Triple<Float, Float, Float>,
    b: Triple<Float, Float, Float>,
  ): Int {
    var i = startIdx
    arr[i++] = a.first
    arr[i++] = a.second + 0.004f
    arr[i++] = a.third
    arr[i++] = b.first
    arr[i++] = b.second + 0.004f
    arr[i++] = b.third
    return i
  }
}
