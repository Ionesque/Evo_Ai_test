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
  val distantTriFloats: FloatArray = FloatArray(0),
  val distantTriVertexCount: Int = 0,
  val distantWireFloats: FloatArray = FloatArray(0),
  val distantWireVertexCount: Int = 0,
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
  val cullStats: TerrainCullStats = TerrainCullStats(),
)

/**
 * Dynamically generates a local, seamlessly looping two-ring terrain patch around
 * `(centerTileX, centerTileZ)` from a 256×256 4x4 Evolution heightmap + `.CLR` + `.SDW` + `.TEX`:
 * - **Detail ring** (`<= detailDistance`, 10–40 altitude points): full user-selected subdivision
 *   (`1×1`, `2×2`, or `4×4`) via [TerrainSplineProcessor] and per-tile texture atlas UVs.
 * - **Distant ring** (`detailDistance..distantDistance`, up to 80 altitude points): **no subdivisions**
 *   (1 quad / 2 tris per tile) sampling a single merged whole-terrain texture (512–4096 px).
 *
 * Rendering distance is measured strictly in altitude points (tiles), independent of subdivision.
 */
object EndlessTerrainBuilder {

  const val DEFAULT_RENDER_RADIUS = com.example.model.TerrainGraphicsSettings.DEFAULT_DETAIL_DISTANCE
  const val DEFAULT_DISTANT_RADIUS = com.example.model.TerrainGraphicsSettings.DEFAULT_DISTANT_DISTANCE
  const val FLOATS_PER_VERTEX = 11

  /** World-unit scaling so an 80-tile radius window fits comfortably in the GL camera frustum. */
  const val TILE_WORLD_SIZE = 0.09f
  const val HEIGHT_WORLD_SCALE = 0.0065f

  fun effectiveSubdivisionSteps(
    surfaceMode: TerrainSurfaceMode,
    subdivision: TerrainSubdivision,
    @Suppress("UNUSED_PARAMETER") radius: Int = DEFAULT_RENDER_RADIUS,
  ): Int {
    if (surfaceMode == TerrainSurfaceMode.RAW) return 1
    return subdivision.steps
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
    distantDistance: Int = renderRadius,
    cameraCull: TerrainCameraCull = TerrainCameraCull(),
  ): EndlessTerrainMesh? {
    val terrain = track.terrainData ?: return null
    val grid = terrain.gridSize
    if (grid < 4) return null

    val detailDist =
      renderRadius.coerceIn(
        com.example.model.TerrainGraphicsSettings.DETAIL_DISTANCE_MIN,
        com.example.model.TerrainGraphicsSettings.DETAIL_DISTANCE_MAX,
      )
    val distantDist =
      distantDistance.coerceIn(
        detailDist,
        com.example.model.TerrainGraphicsSettings.DISTANT_DISTANCE_MAX,
      )
    val baseTileX = floor(centerX.toDouble()).toInt()
    val baseTileZ = floor(centerZ.toDouble()).toInt()
    val fracX = centerX - baseTileX
    val fracZ = centerZ - baseTileZ
    val centerHeightFt = terrain.heightAt(baseTileX, baseTileZ)
    val refHeightFt = (terrain.minHeightFt + terrain.maxHeightFt) * 0.5f
    val heightRange = (terrain.maxHeightFt - terrain.minHeightFt).coerceAtLeast(1f)

    val resolvedMode = TerrainSplineProcessor.resolveEffectiveMode(surfaceMode, track.sitVersion)
    val subSteps = effectiveSubdivisionSteps(resolvedMode, subdivision, detailDist)
    val subStride = TerrainSplineProcessor.SUB_GRID / subSteps // 4, 2, or 1

    val detailSide = detailDist * 2
    val subGridPatch =
      if (subSteps > 1) {
        TerrainSplineProcessor.buildSubGrid(
          terrain = terrain,
          minTileX = baseTileX - detailDist,
          minTileZ = baseTileZ - detailDist,
          tilesX = detailSide,
          tilesZ = detailSide,
          requestedMode = resolvedMode,
          sitVersion = track.sitVersion,
        )
      } else {
        null
      }

    val distantSide = distantDist * 2
    val tileBoundRadius = TILE_WORLD_SIZE * 0.78f
    val visibilityMask = BooleanArray(distantSide * distantSide)
    var visibleDetailTiles = 0
    var totalDetailTiles = 0
    var visibleDistantTiles = 0
    var totalDistantTiles = 0

    for (rz in -distantDist until distantDist) {
      val vz = rz + distantDist
      val tileCenterWz = (rz + 0.5f - fracZ) * TILE_WORLD_SIZE
      val inDetailZ = rz >= -detailDist && rz < detailDist
      val rowOff = vz * distantSide
      for (rx in -distantDist until distantDist) {
        val vx = rx + distantDist
        val tileCenterWx = (rx + 0.5f - fracX) * TILE_WORLD_SIZE
        val isDetail = inDetailZ && rx >= -detailDist && rx < detailDist
        val vis = cameraCull.isPointVisible(tileCenterWx, tileCenterWz, tileBoundRadius)
        visibilityMask[rowOff + vx] = vis
        if (isDetail) {
          totalDetailTiles++
          if (vis) visibleDetailTiles++
        } else {
          totalDistantTiles++
          if (vis) visibleDistantTiles++
        }
      }
    }

    val detailSubQuads = visibleDetailTiles * subSteps * subSteps
    val triFloats = FloatArray(detailSubQuads * 6 * FLOATS_PER_VERTEX)
    val wireFloats = FloatArray(detailSubQuads * 6 * 3) // top, left, diagonal edges per sub-quad
    val distantTriFloats = FloatArray(visibleDistantTiles * 6 * FLOATS_PER_VERTEX)
    val distantWireFloats = FloatArray(visibleDistantTiles * 6 * 3)
    var tIdx = 0
    var wIdx = 0
    var dtIdx = 0
    var dwIdx = 0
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

    // 4 rotated UV corners for a detail tile (0=0°, 1=90°, 2=180°, 3=270°)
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
      val u0 = col * cellU + insetU
      val u1 = (col + 1) * cellU - insetU
      // Flip V inside the atlas cell and use native .TEX rotation (rotated 180° from prior offset)
      // to match 4x4 Evolution's ground tile orientation in OpenGL coordinates.
      val v0 = (row + 1) * cellV - insetV
      val v1 = row * cellV + insetV
      when (rot and 3) {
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

    val invGrid = 1f / grid.toFloat()
    val whiteCol = Triple(1f, 1f, 1f)

    // Pass 2a: Detail Ring (rx, rz in [-detailDist, detailDist)) with full selected subdivision
    for (rz in -detailDist until detailDist) {
      val tileRelZ = rz + detailDist
      val visRowOff = (rz + distantDist) * distantSide
      for (rx in -detailDist until detailDist) {
        if (!visibilityMask[visRowOff + (rx + distantDist)]) continue
        val tileRelX = rx + detailDist
        val worldTx = baseTileX + rx
        val worldTz = baseTileZ + rz
        val tx = terrain.wrapCoord(worldTx)
        val tz = terrain.wrapCoord(worldTz)

        val clrIdx = terrain.clrIndexAt(tx, tz)
        val sdwIdx = if (applyShadows) terrain.sdwIndexAt(tx, tz) else TrackTerrainData.UNSHADOWED_MARKER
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
            DistantTerrainTextureBuilder.fallbackTileColorRgb(terrain, heightRange, hAvg, clrIdx, hasShadow)
          }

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
              val n1 = triNormal(p00, p01, p11)
              tIdx = writeVert(triFloats, tIdx, p00, n1.first, n1.second, n1.third, u00, v00, tileCol)
              tIdx = writeVert(triFloats, tIdx, p01, n1.first, n1.second, n1.third, u01, v01, tileCol)
              tIdx = writeVert(triFloats, tIdx, p11, n1.first, n1.second, n1.third, u11, v11, tileCol)

              val n2 = triNormal(p00, p11, p10)
              tIdx = writeVert(triFloats, tIdx, p00, n2.first, n2.second, n2.third, u00, v00, tileCol)
              tIdx = writeVert(triFloats, tIdx, p11, n2.first, n2.second, n2.third, u11, v11, tileCol)
              tIdx = writeVert(triFloats, tIdx, p10, n2.first, n2.second, n2.third, u10, v10, tileCol)

              wIdx = writeEdge(wireFloats, wIdx, p00, p10)
              wIdx = writeEdge(wireFloats, wIdx, p00, p01)
              wIdx = writeEdge(wireFloats, wIdx, p00, p11)
            } else {
              val n1 = triNormal(p00, p01, p10)
              tIdx = writeVert(triFloats, tIdx, p00, n1.first, n1.second, n1.third, u00, v00, tileCol)
              tIdx = writeVert(triFloats, tIdx, p01, n1.first, n1.second, n1.third, u01, v01, tileCol)
              tIdx = writeVert(triFloats, tIdx, p10, n1.first, n1.second, n1.third, u10, v10, tileCol)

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

    // Pass 2b: Distant Ring (outside detailDist, up to distantDist) — NO subdivisions, merged whole-terrain UVs
    if (visibleDistantTiles > 0) {
      for (rz in -distantDist until distantDist) {
        val inDetailZ = rz >= -detailDist && rz < detailDist
        val visRowOff = (rz + distantDist) * distantSide
        for (rx in -distantDist until distantDist) {
          if (inDetailZ && rx >= -detailDist && rx < detailDist) continue
          if (!visibilityMask[visRowOff + (rx + distantDist)]) continue

          val worldTx = baseTileX + rx
          val worldTz = baseTileZ + rz
          val wx0 = (rx - fracX) * TILE_WORLD_SIZE
          val wx1 = (rx + 1f - fracX) * TILE_WORLD_SIZE
          val wz0 = (rz - fracZ) * TILE_WORLD_SIZE
          val wz1 = (rz + 1f - fracZ) * TILE_WORLD_SIZE

          val y00 = (terrain.heightAt(worldTx, worldTz) - refHeightFt) * HEIGHT_WORLD_SCALE
          val y10 = (terrain.heightAt(worldTx + 1, worldTz) - refHeightFt) * HEIGHT_WORLD_SCALE
          val y01 = (terrain.heightAt(worldTx, worldTz + 1) - refHeightFt) * HEIGHT_WORLD_SCALE
          val y11 = (terrain.heightAt(worldTx + 1, worldTz + 1) - refHeightFt) * HEIGHT_WORLD_SCALE

          val p00 = Triple(wx0, y00, wz0)
          val p10 = Triple(wx1, y10, wz0)
          val p01 = Triple(wx0, y01, wz1)
          val p11 = Triple(wx1, y11, wz1)

          // Seamless global UV across endless 256×256 wrap using GL_REPEAT
          val u0 = worldTx * invGrid
          val u1 = (worldTx + 1) * invGrid
          val v0 = worldTz * invGrid
          val v1 = (worldTz + 1) * invGrid

          val useDiag00To11 = (worldTx and 1) == (worldTz and 1)
          if (useDiag00To11) {
            val n1 = triNormal(p00, p01, p11)
            dtIdx = writeVert(distantTriFloats, dtIdx, p00, n1.first, n1.second, n1.third, u0, v0, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p01, n1.first, n1.second, n1.third, u0, v1, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p11, n1.first, n1.second, n1.third, u1, v1, whiteCol)

            val n2 = triNormal(p00, p11, p10)
            dtIdx = writeVert(distantTriFloats, dtIdx, p00, n2.first, n2.second, n2.third, u0, v0, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p11, n2.first, n2.second, n2.third, u1, v1, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p10, n2.first, n2.second, n2.third, u1, v0, whiteCol)

            dwIdx = writeEdge(distantWireFloats, dwIdx, p00, p10)
            dwIdx = writeEdge(distantWireFloats, dwIdx, p00, p01)
            dwIdx = writeEdge(distantWireFloats, dwIdx, p00, p11)
          } else {
            val n1 = triNormal(p00, p01, p10)
            dtIdx = writeVert(distantTriFloats, dtIdx, p00, n1.first, n1.second, n1.third, u0, v0, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p01, n1.first, n1.second, n1.third, u0, v1, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p10, n1.first, n1.second, n1.third, u1, v0, whiteCol)

            val n2 = triNormal(p10, p01, p11)
            dtIdx = writeVert(distantTriFloats, dtIdx, p10, n2.first, n2.second, n2.third, u1, v0, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p01, n2.first, n2.second, n2.third, u0, v1, whiteCol)
            dtIdx = writeVert(distantTriFloats, dtIdx, p11, n2.first, n2.second, n2.third, u1, v1, whiteCol)

            dwIdx = writeEdge(distantWireFloats, dwIdx, p00, p10)
            dwIdx = writeEdge(distantWireFloats, dwIdx, p00, p01)
            dwIdx = writeEdge(distantWireFloats, dwIdx, p01, p10)
          }
        }
      }
    }

    // Wrap world coordinates into the local [-distantDist, +distantDist) tile window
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
        if (abs(dx) <= distantDist + 4f && abs(dz) <= distantDist + 4f) {
          val wx = dx * TILE_WORLD_SIZE
          val wz = dz * TILE_WORLD_SIZE
          val wy = (wp.y - refHeightFt) * HEIGHT_WORLD_SCALE
          markerList += listOf(wx, wy, wz, wx, wy + 0.55f, wz)
          val nextWp = track.waypoints[(i + 1) % track.waypoints.size]
          val ndx = wrappedDeltaTile(nextWp.x / terrain.tileSizeFt, centerX)
          val ndz = wrappedDeltaTile(nextWp.z / terrain.tileSizeFt, centerZ)
          if (abs(ndx - dx) <= distantDist && abs(ndz - dz) <= distantDist) {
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
        if (abs(dx) <= detailDist && abs(dz) <= detailDist) {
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
      distantTriFloats = distantTriFloats,
      distantTriVertexCount = dtIdx / FLOATS_PER_VERTEX,
      distantWireFloats = distantWireFloats.copyOf(dwIdx),
      distantWireVertexCount = dwIdx / 3,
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
      subQuadCount = detailSubQuads,
      cullStats =
        TerrainCullStats(
          visibleDetailTiles = visibleDetailTiles,
          totalDetailTiles = totalDetailTiles,
          visibleDistantTiles = visibleDistantTiles,
          totalDistantTiles = totalDistantTiles,
        ),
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
