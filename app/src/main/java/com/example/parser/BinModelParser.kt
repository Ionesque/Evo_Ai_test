package com.example.parser

import com.example.model.EvoBlendMode
import com.example.model.EvoFace
import com.example.model.EvoModel3D
import com.example.model.EvoSubMesh
import com.example.model.EvoVertex
import com.example.model.Vec3
import com.example.model.isRearBrakeLightPartName
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Parses Terminal Reality / Monster Truck Madness 1 & 2 / 4x4 Evolution binary .BIN models.
 *
 * Documented MTM/TRI binary chunk format (little-endian int32 stream):
 * - Header 0x14 (20): scale, unk1, unk2, numVerts, followed by numVerts * (x, y, z) int32 coordinates.
 * - Sub-blocks until 0x00:
 *   - 0x00: End of model
 *   - 0x03: Vertex normals (numVerts * 3 int32)
 *   - 0x0A: Solid RGB color (4 bytes)
 *   - 0x0D / 0x1D / 0x2D: Texture reference (int32 flags + 16-byte null-terminated texture name)
 *   - 0x18 / 0x19 / 0x12 / 0x13 / 0x1A / 0x1B / 0x33 / 0x34: Textured polygon (nVerts, nx, ny, nz, d, nVerts*(idx, u, v))
 *   - 0x05 / 0x0E / 0x0F / 0x11 / 0x29: Untextured polygon (nVerts, nx, ny, nz, d, nVerts*(idx))
 * - Header 0x20 (32): Animated BIN container referencing external frame .BIN files.
 */
object BinModelParser {

  private const val SCALE_TO_FEET = 256.0f
  private const val UV_FIXED_ONE = 16777216.0f // 256 * 65536 (0x01000000)

  fun parse(fileName: String, bytes: ByteArray): EvoModel3D {
    if (bytes.isEmpty()) {
      return emptyModel(fileName, "Empty .BIN file")
    }

    // Some Build 5 assets with .BIN extension or plain-text dumps start with ASCII keywords
    if (looksLikePlainTextModel(bytes)) {
      return SmfModelParser.parse(fileName, bytes.toString(Charsets.UTF_8))
    }

    if (bytes.size < 20) {
      return emptyModel(fileName, "Truncated or placeholder .BIN (${bytes.size} bytes)")
    }

    val magicId = i32(bytes, 0)
    if (magicId == 0x20) {
      return parseAnimatedBinHeader(fileName, bytes)
    }

    if (magicId != 0x14) {
      return emptyModel(
        fileName,
        "Unsupported .BIN header ID 0x${magicId.toString(16).uppercase()} (${bytes.size} bytes)",
      )
    }

    val scaleHint = i32(bytes, 4)
    val numVerts = i32(bytes, 16)
    if (numVerts <= 0) {
      return emptyModel(fileName, "Placeholder MTM/TRI .BIN (0 vertices)")
    }
    if (numVerts > 200_000 || 20L + numVerts.toLong() * 12L > bytes.size.toLong()) {
      return emptyModel(fileName, "Malformed .BIN vertex count ($numVerts) for ${bytes.size} bytes")
    }

    val positions = ArrayList<Vec3>(numVerts)
    var pos = 20
    for (i in 0 until numVerts) {
      val x = i32(bytes, pos).toFloat() / SCALE_TO_FEET
      val y = i32(bytes, pos + 4).toFloat() / SCALE_TO_FEET
      val z = i32(bytes, pos + 8).toFloat() / SCALE_TO_FEET
      positions += Vec3(x, y, z)
      pos += 12
    }

    val vertNormals = ArrayList<Vec3>()
    val textureRefs = mutableListOf<String>()
    val subMeshBuckets = LinkedHashMap<String, MutableSubMeshBuilder>()
    var currentTexture: String? = null
    var stopReason = "EOF"

    fun bucketFor(texName: String?): MutableSubMeshBuilder {
      val key = texName?.trim().orEmpty()
      return subMeshBuckets.getOrPut(key) {
        MutableSubMeshBuilder(
          name = if (key.isEmpty()) fileName.substringBeforeLast('.') else key.substringBeforeLast('.'),
          textureName = key.ifEmpty { null },
        )
      }
    }

    while (pos + 4 <= bytes.size) {
      val blockId = i32(bytes, pos)
      pos += 4

      if (blockId == 0x00) {
        stopReason = "Clean 0x00 end block"
        break
      }

      when (blockId) {
        0x03 -> {
          val needed = numVerts * 12
          if (pos + needed <= bytes.size) {
            vertNormals.clear()
            for (i in 0 until numVerts) {
              val nx = i32(bytes, pos).toFloat() / 65536.0f
              val ny = i32(bytes, pos + 4).toFloat() / 65536.0f
              val nz = i32(bytes, pos + 8).toFloat() / 65536.0f
              vertNormals += normalizeVec(nx, ny, nz)
              pos += 12
            }
          } else {
            stopReason = "Truncated normal block 0x03"
            break
          }
        }
        0x0D,
        0x1D,
        0x2D -> {
          if (pos + 20 > bytes.size) {
            stopReason = "Truncated texture block 0x${blockId.toString(16)}"
            break
          }
          val rawName = readCString(bytes, pos + 4, maxLen = min(32, bytes.size - (pos + 4)))
          val cleanTex = rawName.replace('\\', '/').substringAfterLast('/').trim()
          if (cleanTex.isNotEmpty() && !cleanTex.equals("null", ignoreCase = true) && !cleanTex.equals("null.raw", ignoreCase = true)) {
            currentTexture = cleanTex
            if (cleanTex !in textureRefs) textureRefs += cleanTex
          }
          // Standard MTM BIN texture block = 4B flags + 16B filename = 20B.
          // Some tool variants pad to 32B filename (4+32 = 36B); peek next blockId to stay aligned.
          pos +=
            if (pos + 36 <= bytes.size && !looksLikeValidBlockId(bytes, pos + 20) && looksLikeValidBlockId(bytes, pos + 36)) {
              36
            } else {
              20
            }
        }
        0x0A -> {
          // Solid RGB color block (4 bytes) or 3 int32s (12 bytes)
          pos +=
            if (pos + 12 <= bytes.size && !looksLikeValidBlockId(bytes, pos + 4) && looksLikeValidBlockId(bytes, pos + 12)) {
              12
            } else if (pos + 4 <= bytes.size) {
              4
            } else {
              break
            }
        }
        0x18,
        0x19,
        0x12,
        0x13,
        0x1A,
        0x1B,
        0x33,
        0x34 -> {
          if (pos + 20 > bytes.size) break
          val polyVerts = i32(bytes, pos)
          val fnx = i32(bytes, pos + 4).toFloat()
          val fny = i32(bytes, pos + 8).toFloat()
          val fnz = i32(bytes, pos + 12).toFloat()
          val faceNormal = normalizeVec(fnx, fny, fnz)
          pos += 20

          if (polyVerts !in 3..64 || pos + polyVerts * 12 > bytes.size) {
            stopReason = "Invalid textured poly count $polyVerts"
            break
          }

          val bucket = bucketFor(currentTexture)
          val cornerIndices = IntArray(polyVerts)
          var valid = true
          for (c in 0 until polyVerts) {
            val vIdx = i32(bytes, pos)
            val uRaw = i32(bytes, pos + 4)
            val vRaw = i32(bytes, pos + 8)
            pos += 12
            if (vIdx !in 0 until numVerts) {
              valid = false
              continue
            }
            val p = positions[vIdx]
            val n = vertNormals.getOrNull(vIdx) ?: faceNormal
            val u = decodeBinUv(uRaw)
            val v = decodeBinUv(vRaw)
            cornerIndices[c] = bucket.addVertex(EvoVertex(p.x, p.y, p.z, n.x, n.y, n.z, u, v))
          }
          if (valid) {
            for (k in 1 until polyVerts - 1) {
              bucket.faces += EvoFace(cornerIndices[0], cornerIndices[k], cornerIndices[k + 1], 0)
            }
          }
        }
        0x05,
        0x0E,
        0x0F,
        0x11,
        0x29 -> {
          if (pos + 20 > bytes.size) break
          val polyVerts = i32(bytes, pos)
          val fnx = i32(bytes, pos + 4).toFloat()
          val fny = i32(bytes, pos + 8).toFloat()
          val fnz = i32(bytes, pos + 12).toFloat()
          val faceNormal = normalizeVec(fnx, fny, fnz)
          pos += 20

          if (polyVerts !in 3..64 || pos + polyVerts * 4 > bytes.size) {
            stopReason = "Invalid untextured poly count $polyVerts"
            break
          }

          val bucket = bucketFor(currentTexture)
          val cornerIndices = IntArray(polyVerts)
          var valid = true
          for (c in 0 until polyVerts) {
            val vIdx = i32(bytes, pos)
            pos += 4
            if (vIdx !in 0 until numVerts) {
              valid = false
              continue
            }
            val p = positions[vIdx]
            val n = vertNormals.getOrNull(vIdx) ?: faceNormal
            cornerIndices[c] = bucket.addVertex(EvoVertex(p.x, p.y, p.z, n.x, n.y, n.z, 0f, 0f))
          }
          if (valid) {
            for (k in 1 until polyVerts - 1) {
              bucket.faces += EvoFace(cornerIndices[0], cornerIndices[k], cornerIndices[k + 1], 0)
            }
          }
        }
        else -> {
          // Unknown chunk: attempt minimal 4/8/16-byte probe to resync onto next known block ID
          val jump =
            listOf(4, 8, 12, 16, 20).firstOrNull { offset ->
              pos + offset <= bytes.size && looksLikeValidBlockId(bytes, pos + offset)
            }
          if (jump != null) {
            pos += jump
          } else {
            stopReason = "Stopped at block 0x${blockId.toString(16).uppercase()}"
            break
          }
        }
      }
    }

    val subMeshes =
      subMeshBuckets.values
        .filter { it.vertices.isNotEmpty() && it.faces.isNotEmpty() }
        .map {
          EvoSubMesh(
            name = it.name,
            textureName = it.textureName,
            vertices = it.vertices,
            faces = it.faces,
            blendMode = if (isRearBrakeLightPartName(it.name)) EvoBlendMode.ADDITIVE else EvoBlendMode.OPAQUE,
          )
        }

    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var minZ = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY

    val boundSource = if (subMeshes.isNotEmpty()) subMeshes.flatMap { it.vertices.map { v -> Vec3(v.x, v.y, v.z) } } else positions
    for (p in boundSource) {
      minX = min(minX, p.x)
      minY = min(minY, p.y)
      minZ = min(minZ, p.z)
      maxX = max(maxX, p.x)
      maxY = max(maxY, p.y)
      maxZ = max(maxZ, p.z)
    }
    if (!minX.isFinite()) {
      minX = 0f; minY = 0f; minZ = 0f; maxX = 0f; maxY = 0f; maxZ = 0f
    }

    val formatLabel =
      if (subMeshes.isNotEmpty()) {
        "MTM/TRI Binary .BIN (${subMeshes.size} mesh${if (subMeshes.size > 1) "es" else ""})"
      } else {
        "MTM/TRI Binary .BIN ($numVerts raw verts)"
      }

    return EvoModel3D(
      name = fileName,
      formatLabel = formatLabel,
      subMeshes = subMeshes,
      textureRefs = textureRefs,
      minBounds = Vec3(minX, minY, minZ),
      maxBounds = Vec3(maxX, maxY, maxZ),
      rawSummary = "MTM .BIN (ID 0x14, scaleHint=$scaleHint, $numVerts verts, $stopReason)",
    )
  }

  private fun parseAnimatedBinHeader(fileName: String, bytes: ByteArray): EvoModel3D {
    val frameCount = if (bytes.size >= 8) i32(bytes, 4).coerceIn(0, 512) else 0
    val delay = if (bytes.size >= 12) i32(bytes, 8) else 0
    val frameNames = mutableListOf<String>()
    var pos = 12
    for (i in 0 until frameCount) {
      if (pos + 16 > bytes.size) break
      val name = readCString(bytes, pos, 16).trim()
      if (name.isNotEmpty()) frameNames += name
      pos += 16
    }
    return EvoModel3D(
      name = fileName,
      formatLabel = "MTM Animated .BIN Wrapper ($frameCount frames)",
      subMeshes = emptyList(),
      textureRefs = frameNames,
      minBounds = Vec3(0f, 0f, 0f),
      maxBounds = Vec3(0f, 0f, 0f),
      rawSummary = "Animated .BIN (ID 0x20, delay=$delay, frames=${frameNames.joinToString(", ")})",
    )
  }

  private fun looksLikePlainTextModel(bytes: ByteArray): Boolean {
    val sampleLen = min(bytes.size, 64)
    val head = bytes.copyOf(sampleLen).toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
    if (head.startsWith("C3DModel", ignoreCase = true) || head.startsWith("//") || head.startsWith("version", ignoreCase = true)) {
      return true
    }
    return false
  }

  private fun looksLikeValidBlockId(bytes: ByteArray, offset: Int): Boolean {
    if (offset + 4 > bytes.size) return offset == bytes.size
    return when (i32(bytes, offset)) {
      0x00, 0x03, 0x05, 0x0A, 0x0D, 0x0E, 0x0F, 0x11, 0x12, 0x13, 0x18, 0x19, 0x1A, 0x1B, 0x1D, 0x29, 0x2D, 0x33, 0x34 -> true
      else -> false
    }
  }

  private fun decodeBinUv(raw: Int): Float {
    return when {
      raw == 0 -> 0f
      abs(raw) <= 256 -> raw.toFloat() / 256.0f
      abs(raw) <= 65536 -> raw.toFloat() / 65536.0f
      else -> (raw.toFloat() / UV_FIXED_ONE).coerceIn(-4f, 4f)
    }
  }

  private fun normalizeVec(x: Float, y: Float, z: Float): Vec3 {
    val len = sqrt(x * x + y * y + z * z)
    return if (len > 1e-5f && len.isFinite()) Vec3(x / len, y / len, z / len) else Vec3(0f, 1f, 0f)
  }

  private fun readCString(bytes: ByteArray, start: Int, maxLen: Int): String {
    val end = min(bytes.size, start + maxLen)
    var len = 0
    while (start + len < end && bytes[start + len] != 0.toByte()) {
      len++
    }
    return String(bytes, start, len, Charsets.US_ASCII)
  }

  private fun i32(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or
      ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
      ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
      ((bytes[offset + 3].toInt() and 0xFF) shl 24)
  }

  private fun emptyModel(fileName: String, summary: String): EvoModel3D {
    return EvoModel3D(
      name = fileName,
      formatLabel = "Empty / Unsupported .BIN",
      subMeshes = emptyList(),
      textureRefs = emptyList(),
      minBounds = Vec3(0f, 0f, 0f),
      maxBounds = Vec3(0f, 0f, 0f),
      rawSummary = summary,
    )
  }

  private class MutableSubMeshBuilder(
    val name: String,
    val textureName: String?,
  ) {
    val vertices = mutableListOf<EvoVertex>()
    val faces = mutableListOf<EvoFace>()
    private val vertMap = HashMap<Long, Int>()

    fun addVertex(v: EvoVertex): Int {
      // Quantize key so corners sharing exact pos+uv share index while differing UVs split cleanly
      val key =
        (v.x.toBits().toLong() * 31L) xor
          (v.u.toBits().toLong() * 131L) xor
          (v.v.toBits().toLong() * 997L) xor
          (v.y.toBits().toLong() * 17L) xor
          v.z.toBits().toLong()
      val existing = vertMap[key]
      if (existing != null) {
        val ev = vertices[existing]
        if (ev.x == v.x && ev.y == v.y && ev.z == v.z && ev.u == v.u && ev.v == v.v) {
          return existing
        }
      }
      val idx = vertices.size
      vertices += v
      vertMap.putIfAbsent(key, idx)
      return idx
    }
  }
}
