package com.example.data

import com.example.model.DecodedTexture
import com.example.model.EvoFace
import com.example.model.EvoSubMesh
import com.example.model.EvoVertex
import com.example.model.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates the static tapered 5-foot polygon whip antenna mesh anchored at `whipAntenna.bPos`
 * (animated efficiently in the vertex shader via cantilever bend uniforms) as well as a
 * soft radial `flare.raw` fallback sprite texture when `NULL.RAW` is specified in `.TRK`
 * light entries and no external `flare.raw` is mounted.
 */
object TruckWhipAntennaBuilder {

  const val WHIP_ANTENNA_SUBMESH_NAME = "whip_antenna_dynamic"
  const val WHIP_HEIGHT_FT = 5.0f
  private const val SEGMENTS = 10
  private const val SIDES = 4

  fun buildWhipAntennaSubMesh(anchor: Vec3): EvoSubMesh {
    val verts = ArrayList<EvoVertex>((SEGMENTS + 1) * SIDES + 1)
    val faces = ArrayList<EvoFace>(SEGMENTS * SIDES * 2 + SIDES)

    for (seg in 0..SEGMENTS) {
      val t = seg.toFloat() / SEGMENTS.toFloat()
      val y = anchor.y + t * WHIP_HEIGHT_FT
      // Base spring collar on lowest segment, then smooth taper from 0.032 ft to 0.010 ft tip
      val radius =
        if (seg == 0) {
          0.064f
        } else {
          0.032f * (1f - t) + 0.010f * t
        }
      for (side in 0 until SIDES) {
        val angle = (side.toFloat() / SIDES.toFloat()) * (2.0 * PI) + (PI * 0.25)
        val nx = cos(angle).toFloat()
        val nz = sin(angle).toFloat()
        verts +=
          EvoVertex(
            x = anchor.x + nx * radius,
            y = y,
            z = anchor.z + nz * radius,
            nx = nx,
            ny = 0.08f,
            nz = nz,
            u = side.toFloat() / SIDES.toFloat(),
            v = t,
          )
      }
    }

    // Tip apex vertex
    val tipIdx = verts.size
    verts +=
      EvoVertex(
        x = anchor.x,
        y = anchor.y + WHIP_HEIGHT_FT + 0.03f,
        z = anchor.z,
        nx = 0f,
        ny = 1f,
        nz = 0f,
        u = 0.5f,
        v = 1f,
      )

    for (seg in 0 until SEGMENTS) {
      val row0 = seg * SIDES
      val row1 = (seg + 1) * SIDES
      for (side in 0 until SIDES) {
        val nextSide = (side + 1) % SIDES
        val a = row0 + side
        val b = row0 + nextSide
        val c = row1 + nextSide
        val d = row1 + side
        faces += EvoFace(a, b, c)
        faces += EvoFace(a, c, d)
      }
    }

    val topRow = SEGMENTS * SIDES
    for (side in 0 until SIDES) {
      val nextSide = (side + 1) % SIDES
      faces += EvoFace(topRow + side, topRow + nextSide, tipIdx)
    }

    return EvoSubMesh(
      name = WHIP_ANTENNA_SUBMESH_NAME,
      textureName = null,
      vertices = verts,
      faces = faces,
      solidColorRgb = Triple(0.24f, 0.26f, 0.30f),
    )
  }

  /**
   * Generates a soft radial corona glow sprite (`flare.raw`) for additive `GL_SRC_ALPHA, GL_ONE`
   * light sprite rendering when a `.TRK` light entry specifies `NULL.RAW` and no `flare.raw`
   * file is present in the workspace catalog.
   */
  fun createProceduralFlareTexture(size: Int = 64): DecodedTexture {
    val pixels = IntArray(size * size)
    val half = (size - 1) * 0.5f
    for (y in 0 until size) {
      val dy = (y - half) / half
      for (x in 0 until size) {
        val dx = (x - half) / half
        val r = sqrt(dx * dx + dy * dy).coerceAtMost(1.5f)
        val halo = (1f - r).coerceIn(0f, 1f).pow(2.4f)
        val core = (1f - r * 2.2f).coerceIn(0f, 1f).pow(1.6f)
        val intensity = ((halo * 0.72f + core * 0.95f).coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        pixels[y * size + x] = (0xFF shl 24) or (intensity shl 16) or (intensity shl 8) or intensity
      }
    }
    return DecodedTexture(
      name = "flare.raw",
      formatLabel = "Procedural Radial Light Flare",
      width = size,
      height = size,
      argbPixels = pixels,
      hasPalette = false,
      paletteName = null,
      paletteColors = null,
      hasAlphaChannel = false,
    )
  }
}
