package com.example.render

import com.example.model.DecodedTexture
import com.example.model.EvoTrackData
import com.example.model.TrackPropAssets
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class PropDrawBatch(
  val textureKey: String?,
  val solidColorRgb: Triple<Float, Float, Float>?,
  val startVertex: Int,
  val vertexCount: Int,
)

data class TrackPropGeometry(
  val triFloats: FloatArray,
  val triVertexCount: Int,
  val batches: List<PropDrawBatch>,
  val missingMarkerFloats: FloatArray,
  val missingMarkerVertexCount: Int,
  val renderedInstanceCount: Int,
  val missingInstanceCount: Int,
)

data class CollisionBoxGeometry(
  val triFloats: FloatArray,
  val triVertexCount: Int,
  val wireFloats: FloatArray,
  val wireVertexCount: Int,
  val boxCount: Int,
)

/**
 * Builds GPU-ready geometry for 4x4 Evolution `.SIT` track objects:
 * - Mounted `.SMF`/`.BIN` prop models grouped into texture draw batches (with marker pin fallback
 *   when a model file is not present in the workspace).
 * - Invisible collision boxes rendered with a procedural translucent HSV rainbow texture and crisp
 *   wireframe edges so volume extents and rotations are clearly legible against terrain.
 */
object TrackOverlayBuilders {

  const val FLOATS_PER_VERTEX = EndlessTerrainBuilder.FLOATS_PER_VERTEX

  fun createRainbowTexturePixels(width: Int = 128, height: Int = 64): IntArray {
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
      val vNorm = y.toFloat() / (height - 1).coerceAtLeast(1)
      val isBorderY = y <= 1 || y >= height - 2
      val gridY = y % 16 == 0
      for (x in 0 until width) {
        val uNorm = x.toFloat() / (width - 1).coerceAtLeast(1)
        val isBorderX = x <= 1 || x >= width - 2
        val gridX = x % 16 == 0
        val stripe = ((x + y * 2) % 16) < 2

        val hue = (uNorm * 360f + vNorm * 65f) % 360f
        val sat = 0.92f
        val valLum =
          when {
            isBorderX || isBorderY -> 1.0f
            gridX || gridY -> 0.96f
            stripe -> 0.92f
            else -> 0.86f
          }
        val alpha =
          when {
            isBorderX || isBorderY -> 0xB8
            gridX || gridY -> 0x8C
            stripe -> 0x7E
            else -> 0x6A
          }
        val (r, g, b) = hsvToRgb(hue, sat, valLum)
        pixels[y * width + x] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
      }
    }
    return pixels
  }

  fun createRainbowTexture(width: Int = 128, height: Int = 64): DecodedTexture {
    return DecodedTexture(
      name = "collision_rainbow_procedural",
      formatLabel = "Translucent Rainbow (Procedural RGBA)",
      width = width,
      height = height,
      argbPixels = createRainbowTexturePixels(width, height),
      hasPalette = false,
      paletteName = null,
      paletteColors = null,
      hasAlphaChannel = true,
    )
  }

  fun buildCollisionBoxGeometry(
    track: EvoTrackData,
    centerX: Float,
    centerZ: Float,
    renderRadius: Int,
    refHeightFt: Float,
  ): CollisionBoxGeometry {
    val terrain = track.terrainData
    val boxes = track.collisionBoxes
    if (terrain == null || boxes.isEmpty()) {
      return CollisionBoxGeometry(FloatArray(0), 0, FloatArray(0), 0, 0)
    }

    val grid = terrain.gridSize
    val propWorldScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrain.tileSizeFt
    val maxDist = renderRadius + 8f

    val visibleBoxes =
      boxes.filter { box ->
        val dx = wrappedDeltaTile(box.x / terrain.tileSizeFt, centerX, grid)
        val dz = wrappedDeltaTile(box.z / terrain.tileSizeFt, centerZ, grid)
        abs(dx) <= maxDist && abs(dz) <= maxDist
      }

    if (visibleBoxes.isEmpty()) {
      return CollisionBoxGeometry(FloatArray(0), 0, FloatArray(0), 0, 0)
    }

    // 6 faces * 2 tris * 3 verts = 36 verts per box; 12 edges * 2 verts = 24 line verts per box
    val triFloats = FloatArray(visibleBoxes.size * 36 * FLOATS_PER_VERTEX)
    val wireFloats = FloatArray(visibleBoxes.size * 24 * 3)
    var tIdx = 0
    var wIdx = 0

    // 8 canonical unit box corners indexed by bit flags (x: 1, y: 2, z: 4)
    val cx = FloatArray(8)
    val cy = FloatArray(8)
    val cz = FloatArray(8)

    val faces =
      arrayOf(
        // (i0, i1, i2, i3, nx, ny, nz)
        intArrayOf(4, 5, 7, 6), // +Z front
        intArrayOf(1, 0, 2, 3), // -Z back
        intArrayOf(5, 1, 3, 7), // +X right
        intArrayOf(0, 4, 6, 2), // -X left
        intArrayOf(6, 7, 3, 2), // +Y top
        intArrayOf(0, 1, 5, 4), // -Y bottom
      )
    val faceNormals =
      arrayOf(
        Triple(0f, 0f, 1f),
        Triple(0f, 0f, -1f),
        Triple(1f, 0f, 0f),
        Triple(-1f, 0f, 0f),
        Triple(0f, 1f, 0f),
        Triple(0f, -1f, 0f),
      )
    val edges =
      arrayOf(
        0 to 1, 1 to 3, 3 to 2, 2 to 0,
        4 to 5, 5 to 7, 7 to 6, 6 to 4,
        0 to 4, 1 to 5, 2 to 6, 3 to 7,
      )

    for (box in visibleBoxes) {
      val dx = wrappedDeltaTile(box.x / terrain.tileSizeFt, centerX, grid)
      val dz = wrappedDeltaTile(box.z / terrain.tileSizeFt, centerZ, grid)
      val ox = dx * EndlessTerrainBuilder.TILE_WORLD_SIZE
      val oy = (box.y - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
      val oz = dz * EndlessTerrainBuilder.TILE_WORLD_SIZE

      val hx = (box.widthFt * 0.5f * propWorldScale).coerceAtLeast(0.01f)
      val hy = (box.heightFt * 0.5f * propWorldScale).coerceAtLeast(0.01f)
      val hz = (box.lengthFt * 0.5f * propWorldScale).coerceAtLeast(0.01f)

      val rot = EulerMatrix.fromDeg(box.pitchDeg, box.rollDeg, box.yawDeg)

      for (c in 0 until 8) {
        val lx = if ((c and 1) != 0) hx else -hx
        val ly = if ((c and 2) != 0) hy else -hy
        val lz = if ((c and 4) != 0) hz else -hz
        val rx = rot.x(lx, ly, lz)
        val ry = rot.y(lx, ly, lz)
        val rz = rot.z(lx, ly, lz)
        cx[c] = ox + rx
        cy[c] = oy + ry
        cz[c] = oz + rz
      }

      val uShift = ((box.index % 7) / 7f)

      for (fi in faces.indices) {
        val f = faces[fi]
        val fn = faceNormals[fi]
        val rnx = rot.x(fn.first, fn.second, fn.third)
        val rny = rot.y(fn.first, fn.second, fn.third)
        val rnz = rot.z(fn.first, fn.second, fn.third)
        val nLen = sqrt(rnx * rnx + rny * rny + rnz * rnz).coerceAtLeast(1e-4f)
        val nx = rnx / nLen
        val ny = rny / nLen
        val nz = rnz / nLen

        val i0 = f[0]
        val i1 = f[1]
        val i2 = f[2]
        val i3 = f[3]

        val u0 = uShift
        val u1 = uShift + 1f
        val v0 = 0f
        val v1 = 1f

        // Tri 1: i0, i1, i2
        tIdx = writeVert(triFloats, tIdx, cx[i0], cy[i0], cz[i0], nx, ny, nz, u0, v0)
        tIdx = writeVert(triFloats, tIdx, cx[i1], cy[i1], cz[i1], nx, ny, nz, u1, v0)
        tIdx = writeVert(triFloats, tIdx, cx[i2], cy[i2], cz[i2], nx, ny, nz, u1, v1)

        // Tri 2: i0, i2, i3
        tIdx = writeVert(triFloats, tIdx, cx[i0], cy[i0], cz[i0], nx, ny, nz, u0, v0)
        tIdx = writeVert(triFloats, tIdx, cx[i2], cy[i2], cz[i2], nx, ny, nz, u1, v1)
        tIdx = writeVert(triFloats, tIdx, cx[i3], cy[i3], cz[i3], nx, ny, nz, u0, v1)
      }

      for ((a, b) in edges) {
        wireFloats[wIdx++] = cx[a]
        wireFloats[wIdx++] = cy[a]
        wireFloats[wIdx++] = cz[a]
        wireFloats[wIdx++] = cx[b]
        wireFloats[wIdx++] = cy[b]
        wireFloats[wIdx++] = cz[b]
      }
    }

    return CollisionBoxGeometry(
      triFloats = triFloats,
      triVertexCount = tIdx / FLOATS_PER_VERTEX,
      wireFloats = wireFloats,
      wireVertexCount = wIdx / 3,
      boxCount = visibleBoxes.size,
    )
  }

  fun buildTrackPropBatches(
    track: EvoTrackData,
    propAssets: TrackPropAssets,
    centerX: Float,
    centerZ: Float,
    renderRadius: Int,
    refHeightFt: Float,
    includeMissingMarkers: Boolean = true,
  ): TrackPropGeometry {
    val terrain = track.terrainData
    val placed = track.placedObjects
    if (terrain == null || placed.isEmpty()) {
      return TrackPropGeometry(FloatArray(0), 0, emptyList(), FloatArray(0), 0, 0, 0)
    }

    val grid = terrain.gridSize
    val propWorldScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrain.tileSizeFt
    val maxDist = renderRadius + 4f

    val groupedVerts = LinkedHashMap<BatchKey, MutableFloatList>()
    val missingMarkers = mutableListOf<Float>()
    var renderedInstances = 0
    var missingInstances = 0

    for (obj in placed) {
      val dx = wrappedDeltaTile(obj.x / terrain.tileSizeFt, centerX, grid)
      val dz = wrappedDeltaTile(obj.z / terrain.tileSizeFt, centerZ, grid)
      if (abs(dx) > maxDist || abs(dz) > maxDist) continue

      val ox = dx * EndlessTerrainBuilder.TILE_WORLD_SIZE
      val oy = (obj.y - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
      val oz = dz * EndlessTerrainBuilder.TILE_WORLD_SIZE
      val model = propAssets.modelsByName[obj.modelName.lowercase()]

      if (model == null) {
        missingInstances++
        if (includeMissingMarkers) {
          missingMarkers += ox; missingMarkers += oy; missingMarkers += oz
          missingMarkers += ox; missingMarkers += oy + 0.22f; missingMarkers += oz
          val s = 0.05f
          val yawRad = Math.toRadians(obj.yawDeg.toDouble()).toFloat()
          val rx = cos(yawRad) * s
          val rz = sin(yawRad) * s
          missingMarkers += ox - rx; missingMarkers += oy + 0.22f; missingMarkers += oz - rz
          missingMarkers += ox + rx; missingMarkers += oy + 0.22f; missingMarkers += oz + rz
        }
        continue
      }

      renderedInstances++
      val rot = EulerMatrix.fromDeg(obj.pitchDeg, obj.rollDeg, obj.yawDeg)
      val scale = propWorldScale * obj.scale

      for (sub in model.subMeshes) {
        if (sub.faces.isEmpty()) continue
        val texKey = sub.textureName?.lowercase()?.takeIf { it.isNotBlank() && it != "null" && it != "null.raw" }
        val key = BatchKey(texKey, sub.solidColorRgb)
        val bucket = groupedVerts.getOrPut(key) { MutableFloatList(sub.faces.size * 3 * FLOATS_PER_VERTEX) }

        for (face in sub.faces) {
          val i0 = face.i0
          val i1 = face.i1
          val i2 = face.i2
          if (i0 !in sub.vertices.indices || i1 !in sub.vertices.indices || i2 !in sub.vertices.indices) continue
          val verts = arrayOf(sub.vertices[i0], sub.vertices[i1], sub.vertices[i2])
          for (v in verts) {
            val sx = v.x * scale
            val sy = v.y * scale
            val sz = v.z * scale
            val wx = ox + rot.x(sx, sy, sz)
            val wy = oy + rot.y(sx, sy, sz)
            val wz = oz + rot.z(sx, sy, sz)
            val nx = rot.x(v.nx, v.ny, v.nz)
            val ny = rot.y(v.nx, v.ny, v.nz)
            val nz = rot.z(v.nx, v.ny, v.nz)
            val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-4f)
            bucket.addVertex(wx, wy, wz, nx / nLen, ny / nLen, nz / nLen, v.u, v.v, 1f, 1f, 1f)
          }
        }
      }
    }

    val totalFloats = groupedVerts.values.sumOf { it.size }
    val triFloats = FloatArray(totalFloats)
    val batches = ArrayList<PropDrawBatch>(groupedVerts.size)
    var floatCursor = 0
    var vertCursor = 0

    for ((key, bucket) in groupedVerts) {
      if (bucket.size == 0) continue
      System.arraycopy(bucket.data, 0, triFloats, floatCursor, bucket.size)
      val vertCount = bucket.size / FLOATS_PER_VERTEX
      batches +=
        PropDrawBatch(
          textureKey = key.textureKey,
          solidColorRgb = key.solidColorRgb,
          startVertex = vertCursor,
          vertexCount = vertCount,
        )
      floatCursor += bucket.size
      vertCursor += vertCount
    }

    return TrackPropGeometry(
      triFloats = triFloats,
      triVertexCount = vertCursor,
      batches = batches,
      missingMarkerFloats = missingMarkers.toFloatArray(),
      missingMarkerVertexCount = missingMarkers.size / 3,
      renderedInstanceCount = renderedInstances,
      missingInstanceCount = missingInstances,
    )
  }

  private data class BatchKey(
    val textureKey: String?,
    val solidColorRgb: Triple<Float, Float, Float>?,
  )

  private class MutableFloatList(initialCapacity: Int) {
    var data = FloatArray(initialCapacity.coerceAtLeast(64))
    var size = 0

    fun addVertex(
      x: Float,
      y: Float,
      z: Float,
      nx: Float,
      ny: Float,
      nz: Float,
      u: Float,
      v: Float,
      r: Float,
      g: Float,
      b: Float,
    ) {
      if (size + FLOATS_PER_VERTEX > data.size) {
        data = data.copyOf(data.size * 2)
      }
      var i = size
      data[i++] = x
      data[i++] = y
      data[i++] = z
      data[i++] = nx
      data[i++] = ny
      data[i++] = nz
      data[i++] = u
      data[i++] = v
      data[i++] = r
      data[i++] = g
      data[i++] = b
      size = i
    }
  }

  /**
   * Rotation matrix for R = Ry(yaw) * Rx(pitch) * Rz(roll) in radians/degrees.
   */
  private class EulerMatrix(
    val m00: Float,
    val m01: Float,
    val m02: Float,
    val m10: Float,
    val m11: Float,
    val m12: Float,
    val m20: Float,
    val m21: Float,
    val m22: Float,
  ) {
    fun x(px: Float, py: Float, pz: Float): Float = m00 * px + m01 * py + m02 * pz
    fun y(px: Float, py: Float, pz: Float): Float = m10 * px + m11 * py + m12 * pz
    fun z(px: Float, py: Float, pz: Float): Float = m20 * px + m21 * py + m22 * pz

    companion object {
      fun fromDeg(pitchDeg: Float, rollDeg: Float, yawDeg: Float): EulerMatrix {
        val cp = cos(Math.toRadians(pitchDeg.toDouble())).toFloat()
        val sp = sin(Math.toRadians(pitchDeg.toDouble())).toFloat()
        val cr = cos(Math.toRadians(rollDeg.toDouble())).toFloat()
        val sr = sin(Math.toRadians(rollDeg.toDouble())).toFloat()
        val cy = cos(Math.toRadians(yawDeg.toDouble())).toFloat()
        val sy = sin(Math.toRadians(yawDeg.toDouble())).toFloat()
        return EulerMatrix(
          m00 = cy * cr + sy * sp * sr,
          m01 = -cy * sr + sy * sp * cr,
          m02 = sy * cp,
          m10 = cp * sr,
          m11 = cp * cr,
          m12 = -sp,
          m20 = -sy * cr + cy * sp * sr,
          m21 = sy * sr + cy * sp * cr,
          m22 = cy * cp,
        )
      }
    }
  }

  private fun wrappedDeltaTile(targetTile: Float, centerTile: Float, grid: Int): Float {
    var d = targetTile - centerTile
    val half = grid * 0.5f
    while (d > half) d -= grid
    while (d < -half) d += grid
    return d
  }

  private fun writeVert(
    arr: FloatArray,
    startIdx: Int,
    x: Float,
    y: Float,
    z: Float,
    nx: Float,
    ny: Float,
    nz: Float,
    u: Float,
    v: Float,
  ): Int {
    var i = startIdx
    arr[i++] = x
    arr[i++] = y
    arr[i++] = z
    arr[i++] = nx
    arr[i++] = ny
    arr[i++] = nz
    arr[i++] = u
    arr[i++] = v
    arr[i++] = 1f
    arr[i++] = 1f
    arr[i++] = 1f
    return i
  }

  private fun hsvToRgb(h: Float, s: Float, v: Float): Triple<Int, Int, Int> {
    val c = v * s
    val hPrime = ((h % 360f) + 360f) % 360f / 60f
    val x = c * (1f - abs((hPrime % 2f) - 1f))
    val m = v - c
    val (rp, gp, bp) =
      when {
        hPrime < 1f -> Triple(c, x, 0f)
        hPrime < 2f -> Triple(x, c, 0f)
        hPrime < 3f -> Triple(0f, c, x)
        hPrime < 4f -> Triple(0f, x, c)
        hPrime < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
      }
    val r = ((rp + m) * 255f).toInt().coerceIn(0, 255)
    val g = ((gp + m) * 255f).toInt().coerceIn(0, 255)
    val b = ((bp + m) * 255f).toInt().coerceIn(0, 255)
    return Triple(r, g, b)
  }
}
