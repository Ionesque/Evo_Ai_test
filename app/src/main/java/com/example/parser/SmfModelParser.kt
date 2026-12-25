package com.example.parser

import com.example.model.EvoFace
import com.example.model.EvoModel3D
import com.example.model.EvoSubMesh
import com.example.model.EvoVertex
import com.example.model.Vec3
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Parses 4x4 Evolution plain-text 3D models (.SMF - Simple Model Format),
 * TRI plain-text geometry blocks, and standard Wavefront .OBJ fallbacks.
 */
object SmfModelParser {

  fun parse(fileName: String, text: String): EvoModel3D {
    val cleanedLines =
      text
        .lineSequence()
        .map { stripComments(it).trim() }
        .filter { it.isNotEmpty() }
        .toList()

    if (cleanedLines.isEmpty()) {
      return emptyModel(fileName, "Empty plain-text model")
    }

    val isObj =
      fileName.endsWith(".obj", ignoreCase = true) ||
        cleanedLines.any { it.startsWith("v ") || it.startsWith("vn ") || it.startsWith("f ") }

    val parsed =
      if (isObj && !containsSmfKeywords(cleanedLines)) {
        parseObj(fileName, cleanedLines)
      } else {
        parseSmf(fileName, cleanedLines)
      }

    return finalizeBoundsAndNormals(parsed)
  }

  private fun containsSmfKeywords(lines: List<String>): Boolean {
    return lines.any { line ->
      val lower = line.lowercase()
      lower.startsWith("numverts") ||
        lower.startsWith("verts") ||
        lower.startsWith("vertexcount") ||
        lower.startsWith("numfaces") ||
        lower.startsWith("tris") ||
        lower.startsWith("faces") ||
        lower.startsWith("smf") ||
        lower.startsWith("part ") ||
        lower.startsWith("submodel")
    }
  }

  private fun parseSmf(fileName: String, lines: List<String>): EvoModel3D {
    val subMeshes = mutableListOf<EvoSubMesh>()
    val textureRefs = mutableListOf<String>()

    var currentPartName = fileName.substringBeforeLast('.')
    var currentTexture: String? = null
    var expectedVerts = -1
    var expectedFaces = -1

    var mode = ParseMode.HEADER
    var currentVerts = mutableListOf<EvoVertex>()
    var currentFaces = mutableListOf<EvoFace>()
    val summaryNotes = mutableListOf<String>()

    fun flushSubMeshIfReady() {
      if (currentVerts.isNotEmpty() && currentFaces.isNotEmpty()) {
        subMeshes +=
          EvoSubMesh(
            name = currentPartName,
            textureName = currentTexture ?: textureRefs.firstOrNull(),
            vertices = currentVerts.toList(),
            faces = currentFaces.toList(),
          )
        currentVerts = mutableListOf()
        currentFaces = mutableListOf()
      }
    }

    for (line in lines) {
      val tokens = splitTokens(line)
      if (tokens.isEmpty()) continue
      val key = tokens[0].lowercase().trimEnd(':', '=')

      // Check section/header switches first
      when (key) {
        "smf",
        "version",
        "frames",
        "numframes" -> {
          summaryNotes += line
          continue
        }
        "texture",
        "tex",
        "texturename",
        "diffuse",
        "bitmap",
        "raw" -> {
          val tex = tokens.drop(1).joinToString(" ").trim('"', '\'')
          if (tex.isNotEmpty() && !tex.equals("none", ignoreCase = true)) {
            currentTexture = tex
            if (tex !in textureRefs) textureRefs += tex
          }
          continue
        }
        "textures",
        "texturecount",
        "numtextures" -> {
          val count = tokens.getOrNull(1)?.toIntOrNull()
          if (count != null) {
            mode = ParseMode.TEXTURES
            summaryNotes += "Texture slots: $count"
          }
          continue
        }
        "part",
        "submodel",
        "group",
        "mesh",
        "object" -> {
          flushSubMeshIfReady()
          currentPartName = tokens.drop(1).joinToString(" ").trim('"', '\'').ifEmpty { "Part ${subMeshes.size + 1}" }
          mode = ParseMode.HEADER
          continue
        }
        "numverts",
        "verts",
        "vertices",
        "vertexcount",
        "numvertices" -> {
          if (currentFaces.isNotEmpty() && currentVerts.isNotEmpty()) {
            flushSubMeshIfReady()
          }
          expectedVerts = tokens.getOrNull(1)?.toIntOrNull() ?: -1
          mode = ParseMode.VERTICES
          continue
        }
        "numfaces",
        "tris",
        "faces",
        "facecount",
        "numtris",
        "triangles" -> {
          expectedFaces = tokens.getOrNull(1)?.toIntOrNull() ?: -1
          mode = ParseMode.FACES
          continue
        }
      }

      // If in TEXTURES block and line looks like a filename
      if (mode == ParseMode.TEXTURES) {
        val maybeTex = line.trim('"', '\'')
        if (maybeTex.contains('.')) {
          if (currentTexture == null) currentTexture = maybeTex
          if (maybeTex !in textureRefs) textureRefs += maybeTex
          continue
        }
      }

      // Handle explicit prefixed lines like "v x y z ..." or "f i0 i1 i2"
      if (key == "v" || key == "vert" || key == "vertex") {
        parseVertexTokens(tokens.drop(1))?.let { currentVerts += it }
        continue
      }
      if (key == "f" || key == "tri" || key == "face") {
        parseFaceTokens(tokens.drop(1), currentVerts.size)?.let { currentFaces += it }
        continue
      }

      // Positional parsing inside VERTICES or FACES blocks
      when (mode) {
        ParseMode.VERTICES -> {
          val v = parseVertexTokens(tokens)
          if (v != null) {
            currentVerts += v
            if (expectedVerts > 0 && currentVerts.size >= expectedVerts) {
              mode = ParseMode.HEADER
            }
          } else {
            // Could be a face count line without label
            val intTokens = tokens.mapNotNull { it.toIntOrNull() }
            if (intTokens.size == 1 && currentVerts.isNotEmpty()) {
              expectedFaces = intTokens[0]
              mode = ParseMode.FACES
            }
          }
        }
        ParseMode.FACES -> {
          val f = parseFaceTokens(tokens, currentVerts.size)
          if (f != null) {
            currentFaces += f
            if (expectedFaces > 0 && currentFaces.size >= expectedFaces) {
              mode = ParseMode.HEADER
            }
          }
        }
        ParseMode.HEADER,
        ParseMode.TEXTURES -> {
          // Heuristic: 5..8 floats in a row -> vertex; 3..4 ints -> face
          val floats = tokens.mapNotNull { it.toFloatOrNull() }
          val ints = tokens.mapNotNull { it.toIntOrNull() }
          if (floats.size >= 5 && tokens.size == floats.size) {
            parseVertexTokens(tokens)?.let {
              mode = ParseMode.VERTICES
              currentVerts += it
            }
          } else if (ints.size in 3..4 && tokens.size == ints.size && currentVerts.isNotEmpty()) {
            parseFaceTokens(tokens, currentVerts.size)?.let {
              mode = ParseMode.FACES
              currentFaces += it
            }
          } else if (line.contains('.') && (line.endsWith(".raw", true) || line.endsWith(".tga", true) || line.endsWith(".bmp", true))) {
            val tex = line.trim('"', '\'')
            if (currentTexture == null) currentTexture = tex
            if (tex !in textureRefs) textureRefs += tex
          }
        }
      }
    }

    flushSubMeshIfReady()

    val formatLabel =
      if (subMeshes.isNotEmpty()) "TRI Plain-Text SMF (${subMeshes.size} mesh${if (subMeshes.size > 1) "es" else ""})"
      else "Unrecognized Mesh Layout"

    return EvoModel3D(
      name = fileName,
      formatLabel = formatLabel,
      subMeshes = subMeshes,
      textureRefs = textureRefs,
      minBounds = Vec3(0f, 0f, 0f),
      maxBounds = Vec3(0f, 0f, 0f),
      rawSummary = summaryNotes.joinToString(" • ").ifEmpty { "Plain-text SMF geometry" },
    )
  }

  private fun parseObj(fileName: String, lines: List<String>): EvoModel3D {
    val positions = mutableListOf<Vec3>()
    val normals = mutableListOf<Vec3>()
    val uvs = mutableListOf<Pair<Float, Float>>()
    val outVerts = mutableListOf<EvoVertex>()
    val outFaces = mutableListOf<EvoFace>()
    val textureRefs = mutableListOf<String>()
    val vertLookup = HashMap<String, Int>()

    for (line in lines) {
      val tokens = line.split(Regex("\\s+"))
      when (tokens[0]) {
        "v" -> {
          if (tokens.size >= 4) {
            positions += Vec3(
              tokens[1].toFloatOrNull() ?: 0f,
              tokens[2].toFloatOrNull() ?: 0f,
              tokens[3].toFloatOrNull() ?: 0f,
            )
          }
        }
        "vn" -> {
          if (tokens.size >= 4) {
            normals += Vec3(
              tokens[1].toFloatOrNull() ?: 0f,
              tokens[2].toFloatOrNull() ?: 1f,
              tokens[3].toFloatOrNull() ?: 0f,
            )
          }
        }
        "vt" -> {
          if (tokens.size >= 3) {
            uvs += (tokens[1].toFloatOrNull() ?: 0f) to (tokens[2].toFloatOrNull() ?: 0f)
          }
        }
        "usemtl" -> {
          val mat = tokens.drop(1).joinToString(" ")
          if (mat.isNotEmpty() && mat !in textureRefs) textureRefs += mat
        }
        "f" -> {
          val indices =
            tokens.drop(1).mapNotNull { tok ->
              vertLookup.getOrPut(tok) {
                val parts = tok.split('/')
                val vi = (parts.getOrNull(0)?.toIntOrNull() ?: 1).let { if (it < 0) positions.size + it else it - 1 }
                val ti = parts.getOrNull(1)?.toIntOrNull()?.let { if (it < 0) uvs.size + it else it - 1 }
                val ni = parts.getOrNull(2)?.toIntOrNull()?.let { if (it < 0) normals.size + it else it - 1 }
                val p = positions.getOrElse(vi) { Vec3(0f, 0f, 0f) }
                val uv = if (ti != null) uvs.getOrElse(ti) { 0f to 0f } else (0f to 0f)
                val n = if (ni != null) normals.getOrElse(ni) { Vec3(0f, 0f, 0f) } else Vec3(0f, 0f, 0f)
                outVerts += EvoVertex(p.x, p.y, p.z, n.x, n.y, n.z, uv.first, uv.second)
                outVerts.size - 1
              }
            }
          for (k in 1 until indices.size - 1) {
            outFaces += EvoFace(indices[0], indices[k], indices[k + 1])
          }
        }
      }
    }

    val subMesh =
      if (outVerts.isNotEmpty() && outFaces.isNotEmpty()) {
        listOf(
          EvoSubMesh(
            name = fileName.substringBeforeLast('.'),
            textureName = textureRefs.firstOrNull(),
            vertices = outVerts,
            faces = outFaces,
          )
        )
      } else {
        emptyList()
      }

    return EvoModel3D(
      name = fileName,
      formatLabel = "Wavefront OBJ",
      subMeshes = subMesh,
      textureRefs = textureRefs,
      minBounds = Vec3(0f, 0f, 0f),
      maxBounds = Vec3(0f, 0f, 0f),
      rawSummary = "OBJ plain-text mesh",
    )
  }

  private fun parseVertexTokens(tokens: List<String>): EvoVertex? {
    val nums = tokens.mapNotNull { it.toFloatOrNull() }
    return when {
      nums.size >= 8 ->
        EvoVertex(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5], nums[6], nums[7])
      nums.size >= 5 ->
        EvoVertex(nums[0], nums[1], nums[2], 0f, 0f, 0f, nums[3], nums[4])
      nums.size >= 3 ->
        EvoVertex(nums[0], nums[1], nums[2], 0f, 0f, 0f, 0f, 0f)
      else -> null
    }
  }

  private fun parseFaceTokens(tokens: List<String>, vertexCount: Int): EvoFace? {
    val ints =
      tokens.mapNotNull { tok ->
        tok.substringBefore('/').toIntOrNull()
      }
    if (ints.size < 3) return null

    // Support "3 i0 i1 i2" polygon count prefix if present
    val (i0, i1, i2, texIdx) =
      if (ints.size >= 4 && ints[0] == 3 && ints.drop(1).all { it in 0 until vertexCount }) {
        listOf(ints[1], ints[2], ints[3], ints.getOrElse(4) { 0 })
      } else {
        listOf(ints[0], ints[1], ints[2], ints.getOrElse(3) { 0 })
      }

    if (i0 !in 0 until vertexCount || i1 !in 0 until vertexCount || i2 !in 0 until vertexCount) {
      return null
    }
    return EvoFace(i0, i1, i2, texIdx)
  }

  private fun finalizeBoundsAndNormals(model: EvoModel3D): EvoModel3D {
    if (model.subMeshes.isEmpty()) return model

    var minX = Float.POSITIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var minZ = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    var maxZ = Float.NEGATIVE_INFINITY

    val updatedSubMeshes =
      model.subMeshes.map { mesh ->
        for (v in mesh.vertices) {
          minX = min(minX, v.x)
          minY = min(minY, v.y)
          minZ = min(minZ, v.z)
          maxX = max(maxX, v.x)
          maxY = max(maxY, v.y)
          maxZ = max(maxZ, v.z)
        }

        val hasNormals =
          mesh.vertices.any { v ->
            (v.nx * v.nx + v.ny * v.ny + v.nz * v.nz) > 0.0001f
          }

        if (hasNormals) {
          mesh
        } else {
          // Compute smooth vertex normals
          val nxAcc = FloatArray(mesh.vertices.size)
          val nyAcc = FloatArray(mesh.vertices.size)
          val nzAcc = FloatArray(mesh.vertices.size)

          for (face in mesh.faces) {
            val v0 = mesh.vertices[face.i0]
            val v1 = mesh.vertices[face.i1]
            val v2 = mesh.vertices[face.i2]
            val ux = v1.x - v0.x
            val uy = v1.y - v0.y
            val uz = v1.z - v0.z
            val vx = v2.x - v0.x
            val vy = v2.y - v0.y
            val vz = v2.z - v0.z
            val cx = uy * vz - uz * vy
            val cy = uz * vx - ux * vz
            val cz = ux * vy - uy * vx
            nxAcc[face.i0] += cx
            nyAcc[face.i0] += cy
            nzAcc[face.i0] += cz
            nxAcc[face.i1] += cx
            nyAcc[face.i1] += cy
            nzAcc[face.i1] += cz
            nxAcc[face.i2] += cx
            nyAcc[face.i2] += cy
            nzAcc[face.i2] += cz
          }

          val normalizedVerts =
            mesh.vertices.mapIndexed { idx, v ->
              val len = sqrt(nxAcc[idx] * nxAcc[idx] + nyAcc[idx] * nyAcc[idx] + nzAcc[idx] * nzAcc[idx])
              if (len > 1e-5f) {
                v.copy(nx = nxAcc[idx] / len, ny = nyAcc[idx] / len, nz = nzAcc[idx] / len)
              } else {
                v.copy(nx = 0f, ny = 1f, nz = 0f)
              }
            }
          mesh.copy(vertices = normalizedVerts)
        }
      }

    return model.copy(
      subMeshes = updatedSubMeshes,
      minBounds = Vec3(minX, minY, minZ),
      maxBounds = Vec3(maxX, maxY, maxZ),
    )
  }

  private fun stripComments(line: String): String {
    val slashIdx = line.indexOf("//")
    val semiIdx = line.indexOf(';')
    val hashIdx = line.indexOf('#')
    val cut = listOf(slashIdx, semiIdx, hashIdx).filter { it >= 0 }.minOrNull() ?: line.length
    return line.substring(0, cut)
  }

  private fun splitTokens(line: String): List<String> {
    return line.split(Regex("[,\\s]+")).filter { it.isNotBlank() }
  }

  private fun emptyModel(fileName: String, summary: String): EvoModel3D {
    return EvoModel3D(
      name = fileName,
      formatLabel = "Empty / Unsupported",
      subMeshes = emptyList(),
      textureRefs = emptyList(),
      minBounds = Vec3(0f, 0f, 0f),
      maxBounds = Vec3(0f, 0f, 0f),
      rawSummary = summary,
    )
  }

  private enum class ParseMode {
    HEADER,
    TEXTURES,
    VERTICES,
    FACES,
  }
}
