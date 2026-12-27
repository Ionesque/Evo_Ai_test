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
  val anchorTileX: Int = 0,
  val anchorTileZ: Int = 0,
)

/**
 * Dynamically generates a local, seamlessly looping two-ring terrain patch around
 * `(centerTileX, centerTileZ)` from a 256×256 4x4 Evolution heightmap + `.CLR` + `.SDW` + `.TEX`:
 * - **Detail ring** (`<= detailDistance`, 10–40 altitude points): full user-selected subdivision
 *   (`1×1`, `2×2`, or `4×4`) via [TerrainSplineProcessor] and per-tile texture atlas UVs.
 * - **Distant mesh** (`<= distantDistance`, up to 80 altitude points): **no subdivisions**,
 *   **no culling**, drawn across the full area lowered by [DISTANT_WORLD_Y_OFFSET] to prevent
 *   clipping/Z-fighting while sampling a single merged whole-terrain texture (512–4096 px).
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

  /** Lower the full unculled distant mesh below the detail mesh to prevent clipping and Z-fighting. */
  const val DISTANT_WORLD_Y_OFFSET = -0.032f

  fun effectiveSubdivisionSteps(
    @Suppress("UNUSED_PARAMETER") surfaceMode: TerrainSurfaceMode,
    @Suppress("UNUSED_PARAMETER") subdivision: TerrainSubdivision,
    @Suppress("UNUSED_PARAMETER") radius: Int = DEFAULT_RENDER_RADIUS,
  ): Int {
    // Subdivisions are locked to 4×4 to match the 4×4 ground collision mesh regardless of visual appearance.
    return TerrainSplineProcessor.SUB_GRID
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
    subdivision: TerrainSubdivision = TerrainSubdivision.FULL,
    distantDistance: Int = renderRadius,
    disableDistantMesh: Boolean = false,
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

    // Detail ring optional visibility mask
    val tileBoundRadius = TILE_WORLD_SIZE * 0.78f
    val detailVisMask = BooleanArray(detailSide * detailSide)
    var visibleDetailTiles = 0
    val totalDetailTiles = detailSide * detailSide
    for (rz in -detailDist until detailDist) {
      val vz = rz + detailDist
      val tileCenterWz = (rz + 0.5f - fracZ) * TILE_WORLD_SIZE
      val rowOff = vz * detailSide
      for (rx in -detailDist until detailDist) {
        val vx = rx + detailDist
        val tileCenterWx = (rx + 0.5f - fracX) * TILE_WORLD_SIZE
        val vis = cameraCull.isPointVisible(tileCenterWx, tileCenterWz, tileBoundRadius)
        detailVisMask[rowOff + vx] = vis
        if (vis) visibleDetailTiles++
      }
    }

    // Distant mesh: NO culling — draw the whole [-distantDist, +distantDist) square lowered vertically
    val distantSide = distantDist * 2
    val emitDistantMesh = !disableDistantMesh && distantDist > detailDist
    val totalDistantTiles = if (emitDistantMesh) distantSide * distantSide else 0
    val visibleDistantTiles = totalDistantTiles

    val detailSubQuads = visibleDetailTiles * subSteps * subSteps
    val triFloats = FloatArray(detailSubQuads * 6 * FLOATS_PER_VERTEX)
    val wireFloats = FloatArray(detailSubQuads * 6 * 3)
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
      val v0 = (row + 1) * cellV - insetV
      val v1 = row * cellV + insetV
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

    fun bilerp(c00: Float, c10: Float, c01: Float, c11: Float, fx: Float, fz: Float): Float {
      val top = c00 + (c10 - c00) * fx
      val bot = c01 + (c11 - c01) * fx
      return top + (bot - top) * fz
    }

    val invGrid = 1f / grid.toFloat()

    // Pass 2a: Detail Ring (rx, rz in [-detailDist, detailDist)) with full selected subdivision
    for (rz in -detailDist until detailDist) {
      val tileRelZ = rz + detailDist
      val visRowOff = tileRelZ * detailSide
      for (rx in -detailDist until detailDist) {
        val tileRelX = rx + detailDist
        if (!detailVisMask[visRowOff + tileRelX]) continue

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

        val colR: Float
        val colG: Float
        val colB: Float
        if (slot != null) {
          val tint = if (hasShadow && chosenEntryIdx != sdwIdx) 0.58f else 1.0f
          colR = tint
          colG = tint
          colB = tint
        } else {
          val hAvg =
            (terrain.heightAt(tx, tz) + terrain.heightAt(tx + 1, tz) + terrain.heightAt(tx, tz + 1) + terrain.heightAt(tx + 1, tz + 1)) * 0.25f
          val fallback = DistantTerrainTextureBuilder.fallbackTileColorRgb(terrain, heightRange, hAvg, clrIdx, hasShadow)
          colR = fallback.first
          colG = fallback.second
          colB = fallback.third
        }

        val useDiag00To11 = (worldTx and 1) == (worldTz and 1)

        for (sz in 0 until subSteps) {
          val s0z = sz * subStride
          val s1z = s0z + subStride
          val fz0 = s0z / 4f
          val fz1 = s1z / 4f
          val wz0 = (rz + fz0 - fracZ) * TILE_WORLD_SIZE
          val wz1 = (rz + fz1 - fracZ) * TILE_WORLD_SIZE
          for (sx in 0 until subSteps) {
            val s0x = sx * subStride
            val s1x = s0x + subStride
            val fx0 = s0x / 4f
            val fx1 = s1x / 4f
            val wx0 = (rx + fx0 - fracX) * TILE_WORLD_SIZE
            val wx1 = (rx + fx1 - fracX) * TILE_WORLD_SIZE

            val h00 =
              if (subGridPatch != null) subGridPatch.heightAtSub(tileRelX, tileRelZ, s0x, s0z)
              else terrain.heightAt(worldTx + (if (s0x >= 4) 1 else 0), worldTz + (if (s0z >= 4) 1 else 0))
            val h10 =
              if (subGridPatch != null) subGridPatch.heightAtSub(tileRelX, tileRelZ, s1x, s0z)
              else terrain.heightAt(worldTx + (if (s1x >= 4) 1 else 0), worldTz + (if (s0z >= 4) 1 else 0))
            val h01 =
              if (subGridPatch != null) subGridPatch.heightAtSub(tileRelX, tileRelZ, s0x, s1z)
              else terrain.heightAt(worldTx + (if (s0x >= 4) 1 else 0), worldTz + (if (s1z >= 4) 1 else 0))
            val h11 =
              if (subGridPatch != null) subGridPatch.heightAtSub(tileRelX, tileRelZ, s1x, s1z)
              else terrain.heightAt(worldTx + (if (s1x >= 4) 1 else 0), worldTz + (if (s1z >= 4) 1 else 0))

            val wy00 = (h00 - refHeightFt) * HEIGHT_WORLD_SCALE
            val wy10 = (h10 - refHeightFt) * HEIGHT_WORLD_SCALE
            val wy01 = (h01 - refHeightFt) * HEIGHT_WORLD_SCALE
            val wy11 = (h11 - refHeightFt) * HEIGHT_WORLD_SCALE

            val u00 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx0, fz0)
            val v00 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx0, fz0)
            val u10 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx1, fz0)
            val v10 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx1, fz0)
            val u01 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx0, fz1)
            val v01 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx0, fz1)
            val u11 = bilerp(uvCorners[0], uvCorners[2], uvCorners[4], uvCorners[6], fx1, fz1)
            val v11 = bilerp(uvCorners[1], uvCorners[3], uvCorners[5], uvCorners[7], fx1, fz1)

            val n00 = computeVertexNormal(terrain, worldTx + (if (s0x >= 4) 1 else 0), worldTz + (if (s0z >= 4) 1 else 0))
            val n10 = computeVertexNormal(terrain, worldTx + (if (s1x >= 4) 1 else 0), worldTz + (if (s0z >= 4) 1 else 0))
            val n01 = computeVertexNormal(terrain, worldTx + (if (s0x >= 4) 1 else 0), worldTz + (if (s1z >= 4) 1 else 0))
            val n11 = computeVertexNormal(terrain, worldTx + (if (s1x >= 4) 1 else 0), worldTz + (if (s1z >= 4) 1 else 0))

            if (useDiag00To11) {
              tIdx = writeTriSmooth(triFloats, tIdx, wx0, wy00, wz0, u00, v00, n00.first, n00.second, n00.third, wx0, wy01, wz1, u01, v01, n01.first, n01.second, n01.third, wx1, wy11, wz1, u11, v11, n11.first, n11.second, n11.third, colR, colG, colB)
              tIdx = writeTriSmooth(triFloats, tIdx, wx0, wy00, wz0, u00, v00, n00.first, n00.second, n00.third, wx1, wy11, wz1, u11, v11, n11.first, n11.second, n11.third, wx1, wy10, wz0, u10, v10, n10.first, n10.second, n10.third, colR, colG, colB)

              wIdx = writeEdgeRaw(wireFloats, wIdx, wx0, wy00, wz0, wx1, wy10, wz0)
              wIdx = writeEdgeRaw(wireFloats, wIdx, wx0, wy00, wz0, wx0, wy01, wz1)
              wIdx = writeEdgeRaw(wireFloats, wIdx, wx0, wy00, wz0, wx1, wy11, wz1)
            } else {
              tIdx = writeTriSmooth(triFloats, tIdx, wx0, wy00, wz0, u00, v00, n00.first, n00.second, n00.third, wx0, wy01, wz1, u01, v01, n01.first, n01.second, n01.third, wx1, wy10, wz0, u10, v10, n10.first, n10.second, n10.third, colR, colG, colB)
              tIdx = writeTriSmooth(triFloats, tIdx, wx1, wy10, wz0, u10, v10, n10.first, n10.second, n10.third, wx0, wy01, wz1, u01, v01, n01.first, n01.second, n01.third, wx1, wy11, wz1, u11, v11, n11.first, n11.second, n11.third, colR, colG, colB)

              wIdx = writeEdgeRaw(wireFloats, wIdx, wx0, wy00, wz0, wx1, wy10, wz0)
              wIdx = writeEdgeRaw(wireFloats, wIdx, wx0, wy00, wz0, wx0, wy01, wz1)
              wIdx = writeEdgeRaw(wireFloats, wIdx, wx0, wy01, wz1, wx1, wy10, wz0)
            }
          }
        }
      }
    }

    // Pass 2b: Full unculled Distant Mesh ([-distantDist, +distantDist)) lowered by DISTANT_WORLD_Y_OFFSET
    if (emitDistantMesh) {
      for (rz in -distantDist until distantDist) {
        val worldTz = baseTileZ + rz
        val wz0 = (rz - fracZ) * TILE_WORLD_SIZE
        val wz1 = (rz + 1f - fracZ) * TILE_WORLD_SIZE
        val v0 = worldTz * invGrid
        val v1 = (worldTz + 1) * invGrid
        for (rx in -distantDist until distantDist) {
          val worldTx = baseTileX + rx
          val wx0 = (rx - fracX) * TILE_WORLD_SIZE
          val wx1 = (rx + 1f - fracX) * TILE_WORLD_SIZE

          val y00 = (terrain.heightAt(worldTx, worldTz) - refHeightFt) * HEIGHT_WORLD_SCALE + DISTANT_WORLD_Y_OFFSET
          val y10 = (terrain.heightAt(worldTx + 1, worldTz) - refHeightFt) * HEIGHT_WORLD_SCALE + DISTANT_WORLD_Y_OFFSET
          val y01 = (terrain.heightAt(worldTx, worldTz + 1) - refHeightFt) * HEIGHT_WORLD_SCALE + DISTANT_WORLD_Y_OFFSET
          val y11 = (terrain.heightAt(worldTx + 1, worldTz + 1) - refHeightFt) * HEIGHT_WORLD_SCALE + DISTANT_WORLD_Y_OFFSET

          val u0 = worldTx * invGrid
          val u1 = (worldTx + 1) * invGrid

          val n00 = computeVertexNormal(terrain, worldTx, worldTz)
          val n10 = computeVertexNormal(terrain, worldTx + 1, worldTz)
          val n01 = computeVertexNormal(terrain, worldTx, worldTz + 1)
          val n11 = computeVertexNormal(terrain, worldTx + 1, worldTz + 1)

          val useDiag00To11 = (worldTx and 1) == (worldTz and 1)
          if (useDiag00To11) {
            dtIdx = writeTriSmooth(distantTriFloats, dtIdx, wx0, y00, wz0, u0, v0, n00.first, n00.second, n00.third, wx0, y01, wz1, u0, v1, n01.first, n01.second, n01.third, wx1, y11, wz1, u1, v1, n11.first, n11.second, n11.third, 1f, 1f, 1f)
            dtIdx = writeTriSmooth(distantTriFloats, dtIdx, wx0, y00, wz0, u0, v0, n00.first, n00.second, n00.third, wx1, y11, wz1, u1, v1, n11.first, n11.second, n11.third, wx1, y10, wz0, u1, v0, n10.first, n10.second, n10.third, 1f, 1f, 1f)

            dwIdx = writeEdgeRaw(distantWireFloats, dwIdx, wx0, y00, wz0, wx1, y10, wz0)
            dwIdx = writeEdgeRaw(distantWireFloats, dwIdx, wx0, y00, wz0, wx0, y01, wz1)
            dwIdx = writeEdgeRaw(distantWireFloats, dwIdx, wx0, y00, wz0, wx1, y11, wz1)
          } else {
            dtIdx = writeTriSmooth(distantTriFloats, dtIdx, wx0, y00, wz0, u0, v0, n00.first, n00.second, n00.third, wx0, y01, wz1, u0, v1, n01.first, n01.second, n01.third, wx1, y10, wz0, u1, v0, n10.first, n10.second, n10.third, 1f, 1f, 1f)
            dtIdx = writeTriSmooth(distantTriFloats, dtIdx, wx1, y10, wz0, u1, v0, n10.first, n10.second, n10.third, wx0, y01, wz1, u0, v1, n01.first, n01.second, n01.third, wx1, y11, wz1, u1, v1, n11.first, n11.second, n11.third, 1f, 1f, 1f)

            dwIdx = writeEdgeRaw(distantWireFloats, dwIdx, wx0, y00, wz0, wx1, y10, wz0)
            dwIdx = writeEdgeRaw(distantWireFloats, dwIdx, wx0, y00, wz0, wx0, y01, wz1)
            dwIdx = writeEdgeRaw(distantWireFloats, dwIdx, wx0, y01, wz1, wx1, y10, wz0)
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
      anchorTileX = baseTileX,
      anchorTileZ = baseTileZ,
    )
  }

  private fun computeVertexNormal(
    terrain: TrackTerrainData,
    worldTx: Int,
    worldTz: Int,
  ): Triple<Float, Float, Float> {
    val hL = terrain.heightAt(worldTx - 1, worldTz)
    val hR = terrain.heightAt(worldTx + 1, worldTz)
    val hD = terrain.heightAt(worldTx, worldTz - 1)
    val hU = terrain.heightAt(worldTx, worldTz + 1)
    val dhdx = (hR - hL) * 0.5f * HEIGHT_WORLD_SCALE
    val dhdz = (hU - hD) * 0.5f * HEIGHT_WORLD_SCALE
    val nx = -dhdx
    val ny = TILE_WORLD_SIZE * 1.6f
    val nz = -dhdz
    val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
    return Triple(nx / len, ny / len, nz / len)
  }

  private fun writeTriSmooth(
    arr: FloatArray,
    startIdx: Int,
    ax: Float, ay: Float, az: Float, au: Float, av: Float, anx: Float, any: Float, anz: Float,
    bx: Float, by: Float, bz: Float, bu: Float, bv: Float, bnx: Float, bny: Float, bnz: Float,
    cx: Float, cy: Float, cz: Float, cu: Float, cv: Float, cnx: Float, cny: Float, cnz: Float,
    colR: Float, colG: Float, colB: Float,
  ): Int {
    var i = startIdx
    arr[i++] = ax; arr[i++] = ay; arr[i++] = az; arr[i++] = anx; arr[i++] = any; arr[i++] = anz; arr[i++] = au; arr[i++] = av; arr[i++] = colR; arr[i++] = colG; arr[i++] = colB
    arr[i++] = bx; arr[i++] = by; arr[i++] = bz; arr[i++] = bnx; arr[i++] = bny; arr[i++] = bnz; arr[i++] = bu; arr[i++] = bv; arr[i++] = colR; arr[i++] = colG; arr[i++] = colB
    arr[i++] = cx; arr[i++] = cy; arr[i++] = cz; arr[i++] = cnx; arr[i++] = cny; arr[i++] = cnz; arr[i++] = cu; arr[i++] = cv; arr[i++] = colR; arr[i++] = colG; arr[i++] = colB
    return i
  }

  private fun writeEdgeRaw(
    arr: FloatArray,
    startIdx: Int,
    ax: Float, ay: Float, az: Float,
    bx: Float, by: Float, bz: Float,
  ): Int {
    var i = startIdx
    arr[i++] = ax
    arr[i++] = ay + 0.004f
    arr[i++] = az
    arr[i++] = bx
    arr[i++] = by + 0.004f
    arr[i++] = bz
    return i
  }
}
