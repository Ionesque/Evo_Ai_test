package com.example.render

import com.example.model.TerrainSurfaceMode
import com.example.model.TrackTerrainData
import kotlin.math.roundToInt

/**
 * Port of 4x4 Evolution / Monster Truck Madness `CGround` terrain surface subdivision:
 * - `splineRange` (Evo 1/2, `SIT version >= 3`): separable bicubic Catmull-Rom spline at `0.25, 0.50, 0.75`.
 * - `flattenRange` / `flattenTile1` / `flattenTile2` (MTM 1/2 & EvoR, `SIT version < 3`):
 *   full 4×4 sub-grid interior altitudes interpolated planarly from tile corners with alternating parity diagonals.
 * - `splineAll`: dispatches based on `.SIT` file version when mode is `AUTO`.
 */
object TerrainSplineProcessor {

  const val SUB_GRID = 4
  private const val MIN_Y = 0
  private const val MAX_Y = 65535
  private const val RAW_UNITS_PER_FT = 32f

  /** Resolves `AUTO` using the original `CGround::splineAll()` version check (`fileVersion < 3`). */
  fun resolveEffectiveMode(mode: TerrainSurfaceMode, sitVersion: Int): TerrainSurfaceMode {
    return if (mode == TerrainSurfaceMode.AUTO) {
      if (sitVersion < 3) TerrainSurfaceMode.FLATTEN_MTM else TerrainSurfaceMode.SPLINE_EVO
    } else {
      mode
    }
  }

  /**
   * Computes a `(tilesX * 4 + 1) × (tilesZ * 4 + 1)` sub-grid altitude patch in feet for tiles
   * `[minTileX .. minTileX + tilesX - 1] × [minTileZ .. minTileZ + tilesZ - 1]`, seamlessly wrapping
   * across the 256×256 terrain seam.
   */
  data class SubGridPatch(
    val minTileX: Int,
    val minTileZ: Int,
    val tilesX: Int,
    val tilesZ: Int,
    val strideX: Int,
    val strideZ: Int,
    /** Altitude values in feet, indexed `[vz * strideX + vx]` for `vx ∈ 0..tilesX*4`, `vz ∈ 0..tilesZ*4`. */
    val heightsFt: FloatArray,
    val effectiveMode: TerrainSurfaceMode,
  ) {
    fun heightAtSub(tileRelX: Int, tileRelZ: Int, subX: Int, subZ: Int): Float {
      val vx = tileRelX * SUB_GRID + subX
      val vz = tileRelZ * SUB_GRID + subZ
      return heightsFt[vz * strideX + vx]
    }
  }

  fun clampY(y: Int): Int = y.coerceIn(MIN_Y, MAX_Y)

  /**
   * Exact integer-scaled cubic Catmull-Rom spline basis matching `s25`, `s50`, `s75` scalars:
   * - `t = 0.25`: `(-9*p0 + 111*p1 + 29*p2 - 3*p3) / 128`
   * - `t = 0.50`: `(-p0 + 9*p1 + 9*p2 - p3) / 16`
   * - `t = 0.75`: `(-3*p0 + 29*p1 + 111*p2 - 9*p3) / 128`
   */
  fun s25(p0: Int, p1: Int, p2: Int, p3: Int): Int =
    clampY((-9 * p0 + 111 * p1 + 29 * p2 - 3 * p3 + 64) shr 7)

  fun s50(p0: Int, p1: Int, p2: Int, p3: Int): Int =
    clampY((-p0 + 9 * p1 + 9 * p2 - p3 + 8) shr 4)

  fun s75(p0: Int, p1: Int, p2: Int, p3: Int): Int =
    clampY((-3 * p0 + 29 * p1 + 111 * p2 - 9 * p3 + 64) shr 7)

  /** Result of `CGround::fGroundNormalHeight` returning both surface normal and altitude (ft). */
  data class GroundNormalHeight(
    val heightFt: Float,
    val nx: Float,
    val ny: Float,
    val nz: Float,
  )

  /**
   * Samples the exact ground collision height in feet at continuous `(tileX, tileZ)` using the
   * 4×4 subdivided terrain triangles (`SPLINE_EVO`, `FLATTEN_MTM`, or `RAW` 4×4) and matching
   * `GROUND.CPP` sub-tile diagonal parity `((wx * 4 + sx) and 1) == ((wz * 4 + sz) and 1)`.
   */
  fun sampleSubdividedHeightFt(
    terrain: TrackTerrainData,
    tileX: Float,
    tileZ: Float,
    requestedMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    sitVersion: Int = 3,
    scratch25: IntArray? = null,
  ): Float {
    val grid25 = if (scratch25 != null && scratch25.size >= 25) scratch25 else IntArray(25)
    return sampleNormalAndHeightInternal(
      terrain = terrain,
      tileX = tileX,
      tileZ = tileZ,
      requestedMode = requestedMode,
      sitVersion = sitVersion,
      scratch25 = grid25,
      frozenWaterHeightFt = null,
      outNormal = null,
    )
  }

  /**
   * Direct port of `CGround::fGroundNormalHeight`: returns unit surface normal and altitude (ft)
   * using exact sub-tile parity `((xp & 1) == (zp & 1))` and optional frozen water clamping.
   */
  fun sampleNormalAndHeight(
    terrain: TrackTerrainData,
    tileX: Float,
    tileZ: Float,
    requestedMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    sitVersion: Int = 3,
    scratch25: IntArray? = null,
    frozenWaterHeightFt: Float? = null,
  ): GroundNormalHeight {
    val grid25 = if (scratch25 != null && scratch25.size >= 25) scratch25 else IntArray(25)
    val n = FloatArray(3)
    val h =
      sampleNormalAndHeightInternal(
        terrain = terrain,
        tileX = tileX,
        tileZ = tileZ,
        requestedMode = requestedMode,
        sitVersion = sitVersion,
        scratch25 = grid25,
        frozenWaterHeightFt = frozenWaterHeightFt,
        outNormal = n,
      )
    return GroundNormalHeight(heightFt = h, nx = n[0], ny = n[1], nz = n[2])
  }

  private fun sampleNormalAndHeightInternal(
    terrain: TrackTerrainData,
    tileX: Float,
    tileZ: Float,
    requestedMode: TerrainSurfaceMode,
    sitVersion: Int,
    scratch25: IntArray,
    frozenWaterHeightFt: Float?,
    outNormal: FloatArray?,
  ): Float {
    val wx = kotlin.math.floor(tileX.toDouble()).toInt()
    val wz = kotlin.math.floor(tileZ.toDouble()).toInt()
    val fx = (tileX - wx).coerceIn(0f, 1f)
    val fz = (tileZ - wz).coerceIn(0f, 1f)

    computeSingleTile5x5(
      terrain = terrain,
      wx = wx,
      wz = wz,
      requestedMode = requestedMode,
      sitVersion = sitVersion,
      out25 = scratch25,
    )

    val sxF = fx * SUB_GRID
    val szF = fz * SUB_GRID
    val sx = sxF.toInt().coerceIn(0, SUB_GRID - 1)
    val sz = szF.toInt().coerceIn(0, SUB_GRID - 1)
    val u = (sxF - sx).coerceIn(0f, 1f)
    val v = (szF - sz).coerceIn(0f, 1f)

    val r0 = sz * 5 + sx
    val r1 = (sz + 1) * 5 + sx
    val h00 = scratch25[r0] / RAW_UNITS_PER_FT
    val h10 = scratch25[r0 + 1] / RAW_UNITS_PER_FT
    val h01 = scratch25[r1] / RAW_UNITS_PER_FT
    val h11 = scratch25[r1 + 1] / RAW_UNITS_PER_FT

    // GROUND.CPP line 5717: sub-tile parity ((xp & 1) == (zp & 1))
    val xp = wx * SUB_GRID + sx
    val zp = wz * SUB_GRID + sz
    val useDiag00To11 = (xp and 1) == (zp and 1)

    val nx: Float
    val ny = terrain.tileSizeFt / SUB_GRID
    val nz: Float
    val h: Float
    if (useDiag00To11) {
      if (u > v) {
        nx = h00 - h10
        nz = h10 - h11
        h = h00 - nx * u - nz * v
      } else {
        nx = h01 - h11
        nz = h00 - h01
        h = h00 - nx * u - nz * v
      }
    } else {
      if ((1f - u) > v) {
        nx = h00 - h10
        nz = h00 - h01
        h = h10 + nx * (1f - u) - nz * v
      } else {
        nx = h01 - h11
        nz = h10 - h11
        h = h10 + nx * (1f - u) - nz * v
      }
    }

    if (frozenWaterHeightFt != null && h < frozenWaterHeightFt) {
      if (outNormal != null) {
        outNormal[0] = 0f
        outNormal[1] = 1f
        outNormal[2] = 0f
      }
      return frozenWaterHeightFt
    }

    if (outNormal != null) {
      val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
      outNormal[0] = nx / len
      outNormal[1] = ny / len
      outNormal[2] = nz / len
    }
    return h
  }

  /**
   * Port of `CGround::rayWorldIntersection` (4.0 ft Nyquist step along segment `p1 -> p2` in feet).
   * Returns true if the ray hits or drops below the terrain surface.
   */
  fun rayWorldIntersection(
    terrain: TrackTerrainData,
    p1xFt: Float, p1yFt: Float, p1zFt: Float,
    p2xFt: Float, p2yFt: Float, p2zFt: Float,
    requestedMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    sitVersion: Int = 3,
    frozenWaterHeightFt: Float? = null,
  ): Boolean =
    rayWorldIntersectionPos(
      terrain = terrain,
      p1xFt = p1xFt, p1yFt = p1yFt, p1zFt = p1zFt,
      p2xFt = p2xFt, p2yFt = p2yFt, p2zFt = p2zFt,
      requestedMode = requestedMode,
      sitVersion = sitVersion,
      frozenWaterHeightFt = frozenWaterHeightFt,
    ) != null

  /**
   * Port of `CGround::rayWorldIntersectionPos` returning the `(x, y, z)` hit position in feet, or null.
   */
  fun rayWorldIntersectionPos(
    terrain: TrackTerrainData,
    p1xFt: Float, p1yFt: Float, p1zFt: Float,
    p2xFt: Float, p2yFt: Float, p2zFt: Float,
    requestedMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    sitVersion: Int = 3,
    frozenWaterHeightFt: Float? = null,
  ): Triple<Float, Float, Float>? {
    val dx = p2xFt - p1xFt
    val dy = p2yFt - p1yFt
    val dz = p2zFt - p1zFt
    val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
    if (dist <= 1e-4f) return null
    val steps = kotlin.math.ceil(dist / 4.0).toInt().coerceAtLeast(1)
    val invSteps = 1f / steps
    val scratch = IntArray(25)
    for (i in 0..steps) {
      val t = i * invSteps
      val px = p1xFt + dx * t
      val py = p1yFt + dy * t
      val pz = p1zFt + dz * t
      var gh = sampleSubdividedHeightFt(terrain, px / terrain.tileSizeFt, pz / terrain.tileSizeFt, requestedMode, sitVersion, scratch)
      if (frozenWaterHeightFt != null && gh < frozenWaterHeightFt) gh = frozenWaterHeightFt
      if (py <= gh) {
        return Triple(px, gh, pz)
      }
    }
    return null
  }

  private fun computeSingleTile5x5(
    terrain: TrackTerrainData,
    wx: Int,
    wz: Int,
    requestedMode: TerrainSurfaceMode,
    sitVersion: Int,
    out25: IntArray,
  ) {
    val effectiveMode = resolveEffectiveMode(requestedMode, sitVersion)
    fun cornerFixed(tx: Int, tz: Int): Int =
      clampY((terrain.heightAt(tx, tz) * RAW_UNITS_PER_FT).roundToInt())

    when (effectiveMode) {
      TerrainSurfaceMode.SPLINE_EVO -> {
        // Horizontal top edge (wz, subZ = 0) and bottom edge (wz + 1, subZ = 4)
        val t0 = cornerFixed(wx - 1, wz)
        val t1 = cornerFixed(wx, wz)
        val t2 = cornerFixed(wx + 1, wz)
        val t3 = cornerFixed(wx + 2, wz)
        out25[0] = t1
        out25[1] = s25(t0, t1, t2, t3)
        out25[2] = s50(t0, t1, t2, t3)
        out25[3] = s75(t0, t1, t2, t3)
        out25[4] = t2

        val b0 = cornerFixed(wx - 1, wz + 1)
        val b1 = cornerFixed(wx, wz + 1)
        val b2 = cornerFixed(wx + 1, wz + 1)
        val b3 = cornerFixed(wx + 2, wz + 1)
        out25[20] = b1
        out25[21] = s25(b0, b1, b2, b3)
        out25[22] = s50(b0, b1, b2, b3)
        out25[23] = s75(b0, b1, b2, b3)
        out25[24] = b2

        // Vertical edge samples along columns wx-1 .. wx+2 for interior rows z1 = 1..3
        val v0m1 = cornerFixed(wx - 1, wz - 1)
        val v0_1 = t0
        val v0_2 = b0
        val v0p2 = cornerFixed(wx - 1, wz + 2)

        val v1m1 = cornerFixed(wx, wz - 1)
        val v1p2 = cornerFixed(wx, wz + 2)

        val v2m1 = cornerFixed(wx + 1, wz - 1)
        val v2p2 = cornerFixed(wx + 1, wz + 2)

        val v3m1 = cornerFixed(wx + 2, wz - 1)
        val v3_1 = t3
        val v3_2 = b3
        val v3p2 = cornerFixed(wx + 2, wz + 2)

        for (z1 in 1..3) {
          val e0 =
            when (z1) {
              1 -> s25(v0m1, v0_1, v0_2, v0p2)
              2 -> s50(v0m1, v0_1, v0_2, v0p2)
              else -> s75(v0m1, v0_1, v0_2, v0p2)
            }
          val e1 =
            when (z1) {
              1 -> s25(v1m1, t1, b1, v1p2)
              2 -> s50(v1m1, t1, b1, v1p2)
              else -> s75(v1m1, t1, b1, v1p2)
            }
          val e2 =
            when (z1) {
              1 -> s25(v2m1, t2, b2, v2p2)
              2 -> s50(v2m1, t2, b2, v2p2)
              else -> s75(v2m1, t2, b2, v2p2)
            }
          val e3 =
            when (z1) {
              1 -> s25(v3m1, v3_1, v3_2, v3p2)
              2 -> s50(v3m1, v3_1, v3_2, v3p2)
              else -> s75(v3m1, v3_1, v3_2, v3p2)
            }
          val rowOff = z1 * 5
          out25[rowOff] = e1
          out25[rowOff + 1] = s25(e0, e1, e2, e3)
          out25[rowOff + 2] = s50(e0, e1, e2, e3)
          out25[rowOff + 3] = s75(e0, e1, e2, e3)
          out25[rowOff + 4] = e2
        }
      }
      TerrainSurfaceMode.FLATTEN_MTM -> {
        val y0 = cornerFixed(wx, wz)
        val y1 = cornerFixed(wx + 1, wz)
        val y2 = cornerFixed(wx + 1, wz + 1)
        val y3 = cornerFixed(wx, wz + 1)
        if ((wx and 1) == (wz and 1)) {
          flattenTile1(y0, y1, y2, y3, 0, 0, 5, out25)
        } else {
          flattenTile2(y0, y1, y2, y3, 0, 0, 5, out25)
        }
        val dzuRight = (y2 - y1) / 4
        for (z1 in 0 until SUB_GRID) {
          out25[z1 * 5 + 4] = clampY(y1 + z1 * dzuRight)
        }
        val dxlBottom = (y2 - y3) / 4
        for (x1 in 0 until SUB_GRID) {
          out25[20 + x1] = clampY(y3 + x1 * dxlBottom)
        }
        out25[24] = y2
      }
      TerrainSurfaceMode.RAW,
      TerrainSurfaceMode.AUTO -> {
        val y0 = cornerFixed(wx, wz)
        val y1 = cornerFixed(wx + 1, wz)
        val y2 = cornerFixed(wx + 1, wz + 1)
        val y3 = cornerFixed(wx, wz + 1)
        for (z1 in 0..SUB_GRID) {
          val tzFrac = z1 / SUB_GRID.toFloat()
          val left = y0 + (y3 - y0) * tzFrac
          val right = y1 + (y2 - y1) * tzFrac
          val rowOff = z1 * 5
          for (x1 in 0..SUB_GRID) {
            val txFrac = x1 / SUB_GRID.toFloat()
            out25[rowOff + x1] = clampY((left + (right - left) * txFrac).roundToInt())
          }
        }
      }
    }
  }

  fun buildSubGrid(
    terrain: TrackTerrainData,
    minTileX: Int,
    minTileZ: Int,
    tilesX: Int,
    tilesZ: Int,
    requestedMode: TerrainSurfaceMode,
    sitVersion: Int,
  ): SubGridPatch {
    val effectiveMode = resolveEffectiveMode(requestedMode, sitVersion)
    val strideX = tilesX * SUB_GRID + 1
    val strideZ = tilesZ * SUB_GRID + 1
    val yFixed = IntArray(strideX * strideZ)

    fun cornerFixed(tx: Int, tz: Int): Int =
      clampY((terrain.heightAt(tx, tz) * RAW_UNITS_PER_FT).roundToInt())

    when (effectiveMode) {
      TerrainSurfaceMode.SPLINE_EVO -> {
        splineRange(
          cornerFixed = ::cornerFixed,
          minTileX = minTileX,
          minTileZ = minTileZ,
          tilesX = tilesX,
          tilesZ = tilesZ,
          strideX = strideX,
          outY = yFixed,
        )
      }
      TerrainSurfaceMode.FLATTEN_MTM -> {
        flattenRange(
          cornerFixed = ::cornerFixed,
          minTileX = minTileX,
          minTileZ = minTileZ,
          tilesX = tilesX,
          tilesZ = tilesZ,
          strideX = strideX,
          outY = yFixed,
        )
      }
      TerrainSurfaceMode.RAW,
      TerrainSurfaceMode.AUTO -> {
        // Bilinear fill from corners so any sub-step matches flat raw unsmoothed corner heights
        for (tz in 0 until tilesZ) {
          for (tx in 0 until tilesX) {
            val y0 = cornerFixed(minTileX + tx, minTileZ + tz)
            val y1 = cornerFixed(minTileX + tx + 1, minTileZ + tz)
            val y2 = cornerFixed(minTileX + tx + 1, minTileZ + tz + 1)
            val y3 = cornerFixed(minTileX + tx, minTileZ + tz + 1)
            val baseX = tx * SUB_GRID
            val baseZ = tz * SUB_GRID
            for (z1 in 0..SUB_GRID) {
              val tzFrac = z1 / SUB_GRID.toFloat()
              val left = y0 + (y3 - y0) * tzFrac
              val right = y1 + (y2 - y1) * tzFrac
              val rowOff = (baseZ + z1) * strideX + baseX
              for (x1 in 0..SUB_GRID) {
                val txFrac = x1 / SUB_GRID.toFloat()
                yFixed[rowOff + x1] = clampY((left + (right - left) * txFrac).roundToInt())
              }
            }
          }
        }
      }
    }

    val heightsFt = FloatArray(yFixed.size) { i -> yFixed[i] / RAW_UNITS_PER_FT }
    return SubGridPatch(
      minTileX = minTileX,
      minTileZ = minTileZ,
      tilesX = tilesX,
      tilesZ = tilesZ,
      strideX = strideX,
      strideZ = strideZ,
      heightsFt = heightsFt,
      effectiveMode = effectiveMode,
    )
  }

  /**
   * Direct port of `CGround::splineRange(x1, z1, x2, z2)`:
   * Pass 1 blends horizontal (`y[0][1..3]`) and vertical (`y[1..3][0]`) tile edges from `y[0][0]` corners.
   * Pass 2 blends interior points (`y[1..3][1..3]`) horizontally from the vertical edge samples.
   */
  private fun splineRange(
    cornerFixed: (Int, Int) -> Int,
    minTileX: Int,
    minTileZ: Int,
    tilesX: Int,
    tilesZ: Int,
    strideX: Int,
    outY: IntArray,
  ) {
    // We need 1 tile left and 2 tiles right for Pass 2 horizontal splines along vertical edges.
    val padLeft = 1
    val padRight = 2
    val extTilesX = tilesX + padLeft + padRight
    val extTilesZ = tilesZ + 1 // +1 bottom row for z = tilesZ boundary edge

    // verticalEdges[(tz * extTilesX + tx) * 4 + z1] holds y[z1][0] for z1 = 0..3
    val verticalEdges = IntArray(extTilesX * extTilesZ * 4)

    // Pass 1a: Vertical edge samples for every extended column (needed by Pass 2)
    for (ez in 0 until extTilesZ) {
      val wz = minTileZ + ez
      for (ex in 0 until extTilesX) {
        val wx = minTileX - padLeft + ex
        val p0 = cornerFixed(wx, wz - 1)
        val p1 = cornerFixed(wx, wz)
        val p2 = cornerFixed(wx, wz + 1)
        val p3 = cornerFixed(wx, wz + 2)
        val base = (ez * extTilesX + ex) * 4
        verticalEdges[base] = p1
        verticalEdges[base + 1] = s25(p0, p1, p2, p3)
        verticalEdges[base + 2] = s50(p0, p1, p2, p3)
        verticalEdges[base + 3] = s75(p0, p1, p2, p3)
      }
    }

    // Pass 1b: Horizontal edge samples `y[0][0..3]` for all rows including bottom boundary row (z = tilesZ)
    for (tz in 0..tilesZ) {
      val vz = tz * SUB_GRID
      val rowOff = vz * strideX
      for (tx in 0 until tilesX) {
        val wx = minTileX + tx
        val wz = minTileZ + tz
        val p0 = cornerFixed(wx - 1, wz)
        val p1 = cornerFixed(wx, wz)
        val p2 = cornerFixed(wx + 1, wz)
        val p3 = cornerFixed(wx + 2, wz)
        val baseX = tx * SUB_GRID
        outY[rowOff + baseX] = p1
        outY[rowOff + baseX + 1] = s25(p0, p1, p2, p3)
        outY[rowOff + baseX + 2] = s50(p0, p1, p2, p3)
        outY[rowOff + baseX + 3] = s75(p0, p1, p2, p3)
      }
      // Right boundary corner vertex (tx = tilesX, subX = 0)
      outY[rowOff + tilesX * SUB_GRID] = cornerFixed(minTileX + tilesX, minTileZ + tz)
    }

    // Pass 2: Blend interior rows z1 = 1..3 horizontally from vertical edges `y[z1][0]`
    for (tz in 0 until tilesZ) {
      val baseZ = tz * SUB_GRID
      for (tx in 0 until tilesX) {
        val ex = tx + padLeft
        val baseX = tx * SUB_GRID
        for (z1 in 1 until SUB_GRID) {
          val e0 = verticalEdges[(tz * extTilesX + (ex - 1)) * 4 + z1]
          val e1 = verticalEdges[(tz * extTilesX + ex) * 4 + z1]
          val e2 = verticalEdges[(tz * extTilesX + (ex + 1)) * 4 + z1]
          val e3 = verticalEdges[(tz * extTilesX + (ex + 2)) * 4 + z1]
          val rowOff = (baseZ + z1) * strideX + baseX
          outY[rowOff] = e1
          outY[rowOff + 1] = s25(e0, e1, e2, e3)
          outY[rowOff + 2] = s50(e0, e1, e2, e3)
          outY[rowOff + 3] = s75(e0, e1, e2, e3)
        }
      }
      // Right boundary vertical edge samples (tx = tilesX, subX = 0)
      val rightEx = tilesX + padLeft
      val rightX = tilesX * SUB_GRID
      for (z1 in 1 until SUB_GRID) {
        outY[(baseZ + z1) * strideX + rightX] = verticalEdges[(tz * extTilesX + rightEx) * 4 + z1]
      }
    }
  }

  /**
   * Direct port of `CGround::flattenRange` -> `flattenTile` -> `flattenTile1` / `flattenTile2`:
   * Preserves full 4×4 vertex resolution while placing every interior vertex flat on the
   * alternating-diagonal triangle planes defined by the four tile corners.
   */
  private fun flattenRange(
    cornerFixed: (Int, Int) -> Int,
    minTileX: Int,
    minTileZ: Int,
    tilesX: Int,
    tilesZ: Int,
    strideX: Int,
    outY: IntArray,
  ) {
    for (tz in 0 until tilesZ) {
      val wz = minTileZ + tz
      for (tx in 0 until tilesX) {
        val wx = minTileX + tx
        val y0 = cornerFixed(wx, wz)
        val y1 = cornerFixed(wx + 1, wz)
        val y2 = cornerFixed(wx + 1, wz + 1)
        val y3 = cornerFixed(wx, wz + 1)
        val baseX = tx * SUB_GRID
        val baseZ = tz * SUB_GRID
        if ((wx and 1) == (wz and 1)) {
          flattenTile1(y0, y1, y2, y3, baseX, baseZ, strideX, outY)
        } else {
          flattenTile2(y0, y1, y2, y3, baseX, baseZ, strideX, outY)
        }
      }
    }
    // Fill right boundary column (vx = tilesX * 4) and bottom boundary row (vz = tilesZ * 4)
    val rightX = tilesX * SUB_GRID
    for (tz in 0 until tilesZ) {
      val wz = minTileZ + tz
      val y0 = cornerFixed(minTileX + tilesX, wz)
      val y3 = cornerFixed(minTileX + tilesX, wz + 1)
      val dzu = (y3 - y0) / 4
      val baseZ = tz * SUB_GRID
      for (z1 in 0 until SUB_GRID) {
        outY[(baseZ + z1) * strideX + rightX] = clampY(y0 + z1 * dzu)
      }
    }
    val bottomRowOff = tilesZ * SUB_GRID * strideX
    for (tx in 0 until tilesX) {
      val wx = minTileX + tx
      val y0 = cornerFixed(wx, minTileZ + tilesZ)
      val y1 = cornerFixed(wx + 1, minTileZ + tilesZ)
      val dxl = (y1 - y0) / 4
      val baseX = tx * SUB_GRID
      for (x1 in 0 until SUB_GRID) {
        outY[bottomRowOff + baseX + x1] = clampY(y0 + x1 * dxl)
      }
    }
    outY[bottomRowOff + rightX] = cornerFixed(minTileX + tilesX, minTileZ + tilesZ)
  }

  /** `CGround::flattenTile1` — shared diagonal along `(0,0) -> (4,4)` (LL and UR corners). */
  private fun flattenTile1(
    y0: Int,
    y1: Int,
    y2: Int,
    y3: Int,
    baseX: Int,
    baseZ: Int,
    strideX: Int,
    outY: IntArray,
  ) {
    val dxu = (y2 - y3) / 4
    val dzu = (y0 - y3) / 4
    val dxl = (y0 - y1) / 4
    val dzl = (y2 - y1) / 4
    for (z1 in 0 until SUB_GRID) {
      val rowOff = (baseZ + z1) * strideX + baseX
      for (x1 in 0 until SUB_GRID) {
        val y =
          if (z1 > x1) {
            // upper triangle
            y3 + x1 * dxu + (4 - z1) * dzu
          } else {
            // lower triangle
            y1 + (4 - x1) * dxl + z1 * dzl
          }
        outY[rowOff + x1] = clampY(y)
      }
    }
  }

  /** `CGround::flattenTile2` — shared diagonal along `(0,4) -> (4,0)` (UL and LR corners). */
  private fun flattenTile2(
    y0: Int,
    y1: Int,
    y2: Int,
    y3: Int,
    baseX: Int,
    baseZ: Int,
    strideX: Int,
    outY: IntArray,
  ) {
    val dxu = (y3 - y2) / 4
    val dzu = (y1 - y2) / 4
    val dxl = (y1 - y0) / 4
    val dzl = (y3 - y0) / 4
    for (z1 in 0 until SUB_GRID) {
      val rowOff = (baseZ + z1) * strideX + baseX
      for (x1 in 0 until SUB_GRID) {
        val y =
          if (z1 > 4 - x1) {
            // upper triangle
            y2 + (4 - x1) * dxu + (4 - z1) * dzu
          } else {
            // lower triangle
            y0 + x1 * dxl + z1 * dzl
          }
        outY[rowOff + x1] = clampY(y)
      }
    }
  }
}
