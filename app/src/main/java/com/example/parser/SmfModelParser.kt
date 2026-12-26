package com.example.parser

import com.example.model.EvoBlendMode
import com.example.model.EvoFace
import com.example.model.EvoModel3D
import com.example.model.EvoSubMesh
import com.example.model.EvoVertex
import com.example.model.Vec3
import com.example.model.isRearBrakeLightPartName
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Parses 4x4 Evolution plain-text 3D models (.SMF - Simple Model Format),
 * including Build 5 Demo / Nocturne / MTM2 plain-text SMF dialects
 * (per-face UVs, unlabeled vertex/face counts, indexed lines "0: ...", quads,
 * 1-based face indices, separate UV/normal lists), and Wavefront .OBJ fallbacks.
 */
object SmfModelParser {

  fun parse(fileName: String, text: String): EvoModel3D {
    val cleanedLines =
      text
        .removePrefix("\uFEFF")
        .lineSequence()
        .map { stripComments(it).trim() }
        .filter { it.isNotEmpty() }
        .toList()

    if (cleanedLines.isEmpty()) {
      return emptyModel(fileName, "Empty plain-text model")
    }

    val parsed =
      when {
        cleanedLines[0].equals("C3DModel", ignoreCase = true) ->
          parseC3DModel(fileName, cleanedLines)
        fileName.endsWith(".obj", ignoreCase = true) ||
          (cleanedLines.any { it.startsWith("v ") || it.startsWith("vn ") || it.startsWith("f ") } &&
            !containsSmfKeywords(cleanedLines)) ->
          parseObj(fileName, cleanedLines)
        else ->
          parseSmf(fileName, cleanedLines)
      }

    return finalizeBoundsAndNormals(parsed)
  }

  private fun containsSmfKeywords(lines: List<String>): Boolean {
    return lines.any { line ->
      val lower = line.lowercase()
      lower.startsWith("numverts") ||
        lower.startsWith("numvertices") ||
        lower.startsWith("verts") ||
        lower.startsWith("vertexcount") ||
        lower.startsWith("vertexlist") ||
        lower.startsWith("numfaces") ||
        lower.startsWith("numtris") ||
        lower.startsWith("numpolys") ||
        lower.startsWith("tris") ||
        lower.startsWith("faces") ||
        lower.startsWith("polys") ||
        lower.startsWith("trilist") ||
        lower.startsWith("smf") ||
        lower.startsWith("c3dmodel") ||
        lower.startsWith("part ") ||
        lower.startsWith("submodel")
    }
  }

  /**
   * Dedicated parser for Terminal Reality / 4x4 Evolution Build 5 "C3DModel" plain-text SMF files.
   *
   * Structure:
   *   C3DModel
   *   <version: 3|4|...>
   *   <lodCount>
   *   [<lodIndex>,<lodRange>  (version >= 4)]
   *   <blendMode: OPAQUE|TRANSPARENT|...>
   *   <numParts>
   *   <numMaterials>
   *   <numVerts>,<numFrames>,<numFaces>,<flags>
   *   <diffuse>,<specular>,<specPower>,<texIdx>,<flags>,<texture.raw>
   *   ... (numVerts * numFrames vertex lines: x,y,z,nx,ny,nz,u,v)
   *   ... (numFaces face lines: i0,i1,i2[,matIdx])
   */
  private fun parseC3DModel(fileName: String, lines: List<String>): EvoModel3D {
    val subMeshes = mutableListOf<EvoSubMesh>()
    val textureRefs = mutableListOf<String>()
    val summaryNotes = mutableListOf<String>()

    val version = lines.getOrNull(1)?.trim()?.toIntOrNull() ?: 3
    var blendMode = "OPAQUE"
    var expectedLodParts = -1
    var totalAnimFrames = 1

    var currentPartName: String? = null
    var currentTexture: String? = null
    var expectedVerts = 0
    var expectedFrames = 1
    var vertexLinesRemaining = 0
    var facesRemaining = 0
    var currentVerts = mutableListOf<EvoVertex>()
    var currentFrameVerts = mutableListOf<MutableList<EvoVertex>>()
    var currentFaces = mutableListOf<EvoFace>()
    var partIndex = 0
    val blendKeywords = setOf("OPAQUE", "TRANSPARENT", "TRANSLUCENT", "GLOSS", "ALPHA", "ADDITIVE", "CHROME", "NORMAL")

    var currentBlendMode = EvoBlendMode.OPAQUE
    fun flushPart() {
      val baseVerts = currentFrameVerts.firstOrNull() ?: currentVerts
      if (baseVerts.isNotEmpty() && currentFaces.isNotEmpty()) {
        partIndex++
        val partTitle =
          currentPartName?.takeIf { it.isNotBlank() }
            ?: if (partIndex == 1) fileName.substringBeforeLast('.') else "${fileName.substringBeforeLast('.')}_$partIndex"
        val normalizedFaces = normalizeFaceIndexBase(currentFaces, baseVerts.size)
        val completedFrames =
          if (currentFrameVerts.size > 1) {
            currentFrameVerts.filter { it.size == baseVerts.size }
          } else {
            emptyList()
          }
        subMeshes +=
          EvoSubMesh(
            name = partTitle,
            textureName = currentTexture ?: textureRefs.firstOrNull(),
            vertices = baseVerts,
            faces = normalizedFaces,
            animationFrames = completedFrames,
            blendMode = resolveSubMeshBlendMode(partTitle, currentBlendMode),
          )
      }
      currentVerts = mutableListOf()
      currentFrameVerts = mutableListOf()
      currentFaces = mutableListOf()
      currentPartName = null
      vertexLinesRemaining = 0
      facesRemaining = 0
    }

    // Start scanning from line 2 (after "C3DModel" and version)
    var seenFirstLodRange = false
    for (idx in 2 until lines.size) {
      val line = lines[idx]
      val tokens = splitTokens(line)
      if (tokens.isEmpty()) continue

      // Check for material/texture line first (e.g. "1.0,1.0,32.0,0,0,STEERINGWHE.RAW")
      val explicitTex = extractTextureFilename(tokens)
      if (explicitTex != null || (tokens.size >= 6 && tokens.last().toFloatOrNull() == null)) {
        val tex = (explicitTex ?: tokens.last()).trim('"', '\'', ',')
        if (tex.isNotEmpty() && !tex.equals("none", ignoreCase = true)) {
          currentTexture = tex
          if (tex !in textureRefs) textureRefs += tex
        }
        continue
      }

      // If currently consuming vertex lines (Frame 0 + subsequent animation frames)
      if (vertexLinesRemaining > 0) {
        val isPureIntFaceEarly =
          currentVerts.size >= expectedVerts &&
            tokens.size in 3..4 &&
            tokens.all { !it.contains('.') && it.toIntOrNull() != null }
        if (!isPureIntFaceEarly) {
          val v = parseVertexTokens(tokens)
          if (v != null) {
            if (currentVerts.size < expectedVerts) {
              currentVerts += v
            }
            if (expectedVerts > 0) {
              val activeFrame = currentFrameVerts.lastOrNull()
              if (activeFrame == null || activeFrame.size >= expectedVerts) {
                currentFrameVerts += mutableListOf(v)
              } else {
                activeFrame += v
              }
            }
            vertexLinesRemaining--
            continue
          }
        } else {
          // Fewer vertex lines than expected; transition cleanly to faces
          vertexLinesRemaining = 0
        }
      }

      // If currently consuming face lines for the active part
      if (facesRemaining > 0) {
        val ints = tokens.mapNotNull { it.substringBefore('/').toIntOrNull() }
        if (ints.size >= 3 && tokens.all { !it.contains('.') }) {
          val i0 = ints[0]
          val i1 = ints[1]
          val i2 = ints[2]
          val texIdx = ints.getOrElse(3) { 0 }
          if (i0 in 0..currentVerts.size && i1 in 0..currentVerts.size && i2 in 0..currentVerts.size) {
            currentFaces += EvoFace(i0, i1, i2, texIdx)
          }
          facesRemaining--
          if (facesRemaining == 0) {
            flushPart()
          }
          continue
        }
      }

      // Between parts / inside C3DModel headers:
      val firstLower = tokens[0].lowercase().trimEnd(':', '=')
      if (firstLower in setOf("part", "submesh", "submodel", "object", "group", "mesh") && tokens.size >= 2) {
        flushPart()
        currentPartName = tokens.drop(1).joinToString(" ").trim('"', '\'')
        continue
      }

      // 1) LOD header in v4+ e.g. "0,50.000000" -> stop after LOD 0 is complete so LOD 1 doesn't overlap
      if (tokens.size == 2 && tokens[0].toIntOrNull() != null && tokens[1].toFloatOrNull() != null && tokens[1].contains('.')) {
        if (seenFirstLodRange && subMeshes.isNotEmpty() && (expectedLodParts <= 0 || subMeshes.size >= expectedLodParts)) {
          break
        }
        seenFirstLodRange = true
        summaryNotes += "LOD ${tokens[0]} @ ${tokens[1]}"
        continue
      }

      // 2) Render/blend mode keyword (OPAQUE, TRANSPARENT, GLOSS, etc.) or explicit named part token (e.g. axlef / axler / LightBL / LightBR)
      if (tokens.size == 1 && tokens[0].toFloatOrNull() == null && tokens[0].toIntOrNull() == null) {
        val upper = tokens[0].uppercase()
        if (upper in blendKeywords) {
          flushPart()
          blendMode = upper
          currentBlendMode = blendModeFromKeyword(upper)
        } else {
          flushPart()
          currentPartName = tokens[0].trim('"', '\'')
        }
        continue
      }

      // 3) 4-integer part descriptor: "<numVerts>,<numFrames>,<numFaces>,<flags>"
      if (tokens.size == 4 && tokens.all { !it.contains('.') && it.toIntOrNull() != null }) {
        val savedName = currentPartName
        flushPart()
        currentPartName = savedName
        expectedVerts = tokens[0].toInt().coerceAtLeast(0)
        expectedFrames = tokens[1].toInt().coerceAtLeast(1)
        facesRemaining = tokens[2].toInt().coerceAtLeast(0)
        vertexLinesRemaining = expectedVerts * expectedFrames
        if (expectedFrames > totalAnimFrames) totalAnimFrames = expectedFrames
        continue
      }

      // 4) Track part count hint if single integer right after blend mode
      val singleInt = if (tokens.size == 1) tokens[0].toIntOrNull() else null
      if (singleInt != null && seenFirstLodRange && expectedLodParts < 0 && singleInt > 0) {
        expectedLodParts = singleInt
      }
    }

    flushPart()

    val frameNote = if (totalAnimFrames > 1) "$totalAnimFrames anim frames" else "Static mesh"
    val formatLabel =
      if (subMeshes.isNotEmpty()) {
        "TRI C3DModel v$version (${subMeshes.size} mesh${if (subMeshes.size > 1) "es" else ""})"
      } else {
        "Empty C3DModel v$version"
      }

    return EvoModel3D(
      name = fileName,
      formatLabel = formatLabel,
      subMeshes = subMeshes,
      textureRefs = textureRefs,
      minBounds = Vec3(0f, 0f, 0f),
      maxBounds = Vec3(0f, 0f, 0f),
      rawSummary = (listOf("C3DModel v$version", blendMode, frameNote) + summaryNotes).joinToString(" • "),
    )
  }

  private fun parseSmf(fileName: String, lines: List<String>): EvoModel3D {
    val subMeshes = mutableListOf<EvoSubMesh>()
    val textureRefs = mutableListOf<String>()

    var currentPartName = fileName.substringBeforeLast('.')
    var currentTexture: String? = null
    var currentBlendMode = EvoBlendMode.OPAQUE
    var expectedVerts = -1
    var expectedFaces = -1
    var expectedTextures = -1
    var expectedNormals = -1
    var expectedUvs = -1

    var mode = ParseMode.HEADER
    var currentVerts = mutableListOf<EvoVertex>()
    var currentFaces = mutableListOf<EvoFace>()
    val separateNormals = mutableListOf<Vec3>()
    val separateUvs = mutableListOf<Pair<Float, Float>>()
    val summaryNotes = mutableListOf<String>()

    fun flushSubMeshIfReady() {
      if (currentVerts.isNotEmpty() && currentFaces.isNotEmpty()) {
        val mergedVerts = mergeSeparateAttributes(currentVerts, separateNormals, separateUvs)
        val normalizedFaces = normalizeFaceIndexBase(currentFaces, mergedVerts.size)
        subMeshes +=
          EvoSubMesh(
            name = currentPartName,
            textureName = currentTexture ?: textureRefs.firstOrNull(),
            vertices = mergedVerts,
            faces = normalizedFaces,
            blendMode = resolveSubMeshBlendMode(currentPartName, currentBlendMode),
          )
        currentVerts = mutableListOf()
        currentFaces = mutableListOf()
        separateNormals.clear()
        separateUvs.clear()
      }
    }

    for (lineIdx in lines.indices) {
      val line = lines[lineIdx]
      val tokens = splitTokens(line)
      if (tokens.isEmpty()) continue
      val key = tokens[0].lowercase().trimEnd(':', '=')
      val nextLineTokens = lines.getOrNull(lineIdx + 1)?.let { splitTokens(it) }.orEmpty()

      when (key) {
        "smf",
        "version",
        "smfversion",
        "frames",
        "numframes",
        "framecount",
        "lod" -> {
          summaryNotes += line
          // Handle inline "numFrames 1" or "version 2"
          continue
        }
        "frame" -> {
          // If frame > 0 appears after frame 0 already produced geometry, stop overwriting frame 0
          val frameNum = tokens.getOrNull(1)?.toIntOrNull() ?: 0
          if (frameNum > 0 && currentVerts.isNotEmpty() && currentFaces.isNotEmpty()) {
            flushSubMeshIfReady()
            break
          }
          continue
        }
        "center",
        "pivot",
        "origin",
        "offset",
        "bounds",
        "bbox",
        "boundingbox",
        "radius",
        "sphere",
        "scale",
        "shadow",
        "flags" -> {
          summaryNotes += line
          continue
        }
        "texture",
        "tex",
        "texturename",
        "diffuse",
        "bitmap",
        "raw",
        "material" -> {
          val texFromExt = extractTextureFilename(tokens.drop(1))
          val texFallback =
            if (key != "diffuse" && key != "material") {
              tokens.drop(1).firstOrNull { tok -> tok.toFloatOrNull() == null }
            } else {
              null
            }
          val cleanTex = (texFromExt ?: texFallback).orEmpty().trim('"', '\'')
          if (cleanTex.isNotEmpty() && !cleanTex.equals("none", ignoreCase = true)) {
            currentTexture = cleanTex
            if (cleanTex !in textureRefs) textureRefs += cleanTex
          }
          continue
        }
        "textures",
        "texturecount",
        "numtextures",
        "texcount",
        "texturelist",
        "materials",
        "nummaterials" -> {
          expectedTextures = tokens.getOrNull(1)?.toIntOrNull() ?: -1
          mode = ParseMode.TEXTURES
          if (expectedTextures > 0) summaryNotes += "Textures: $expectedTextures"
          continue
        }
        "blend",
        "blendmode" -> {
          tokens.getOrNull(1)?.let { currentBlendMode = blendModeFromKeyword(it) }
          continue
        }
        "part",
        "submodel",
        "group",
        "mesh",
        "object",
        "submesh" -> {
          flushSubMeshIfReady()
          currentPartName =
            tokens.drop(1).joinToString(" ").trim('"', '\'').ifEmpty { "Part ${subMeshes.size + 1}" }
          mode = ParseMode.HEADER
          continue
        }
        "numverts",
        "verts",
        "vertices",
        "vertexcount",
        "numvertices",
        "numpoints",
        "points",
        "vertexlist",
        "vertlist" -> {
          if (currentFaces.isNotEmpty() && currentVerts.isNotEmpty()) {
            flushSubMeshIfReady()
          }
          expectedVerts = tokens.getOrNull(1)?.toIntOrNull() ?: -1
          mode = ParseMode.VERTICES
          continue
        }
        "numnormals",
        "normals",
        "normallist" -> {
          expectedNormals = tokens.getOrNull(1)?.toIntOrNull() ?: -1
          mode = ParseMode.NORMALS
          continue
        }
        "numuvs",
        "uvs",
        "texcoords",
        "uvlist" -> {
          expectedUvs = tokens.getOrNull(1)?.toIntOrNull() ?: -1
          mode = ParseMode.UVS
          continue
        }
        "numfaces",
        "tris",
        "faces",
        "facecount",
        "numtris",
        "triangles",
        "numpolys",
        "polys",
        "polycount",
        "polygons",
        "trilist",
        "facelist",
        "polylist" -> {
          expectedFaces = tokens.getOrNull(1)?.toIntOrNull() ?: -1
          mode = ParseMode.FACES
          continue
        }
      }

      // Explicit prefixed lines like "v x y z ..." or "vn ..." or "vt ..." or "f ..."
      if (key == "v" || key == "vert" || key == "vertex") {
        parseVertexTokens(tokens.drop(1))?.let { currentVerts += it }
        continue
      }
      if (key == "vn" || key == "normal") {
        val nums = tokens.drop(1).mapNotNull { it.toFloatOrNull() }
        if (nums.size >= 3) separateNormals += Vec3(nums[0], nums[1], nums[2])
        continue
      }
      if (key == "vt" || key == "uv" || key == "texcoord") {
        val nums = tokens.drop(1).mapNotNull { it.toFloatOrNull() }
        if (nums.size >= 2) separateUvs += nums[0] to nums[1]
        continue
      }
      if (key == "f" || key == "tri" || key == "face" || key == "poly") {
        parseFaceInto(tokens.drop(1), currentVerts, currentFaces)
        continue
      }

      // Check for bare single-integer count headers via 1-line lookahead
      val singleInt = if (tokens.size == 1) tokens[0].toIntOrNull() else null
      if (singleInt != null && singleInt > 0) {
        val lookaheadKind = classifyLookahead(nextLineTokens, currentVerts.isNotEmpty())
        when (lookaheadKind) {
          LookaheadKind.TEXTURE -> {
            expectedTextures = singleInt
            mode = ParseMode.TEXTURES
            continue
          }
          LookaheadKind.VERTEX -> {
            if (currentFaces.isNotEmpty() && currentVerts.isNotEmpty()) {
              flushSubMeshIfReady()
            }
            expectedVerts = singleInt
            mode = ParseMode.VERTICES
            continue
          }
          LookaheadKind.FACE -> {
            expectedFaces = singleInt
            mode = ParseMode.FACES
            continue
          }
          LookaheadKind.NONE -> Unit
        }
      }

      when (mode) {
        ParseMode.TEXTURES -> {
          val texToken = extractTextureFilename(tokens)
          if (texToken != null) {
            if (currentTexture == null) currentTexture = texToken
            if (texToken !in textureRefs) textureRefs += texToken
            if (expectedTextures > 0 && textureRefs.size >= expectedTextures) {
              mode = ParseMode.HEADER
            }
            continue
          }
        }
        ParseMode.VERTICES -> {
          val v = parseVertexTokens(stripOptionalIndexPrefix(tokens))
          if (v != null) {
            currentVerts += v
            if (expectedVerts > 0 && currentVerts.size >= expectedVerts) {
              mode = ParseMode.HEADER
            }
            continue
          }
        }
        ParseMode.NORMALS -> {
          val nums = stripOptionalIndexPrefix(tokens).mapNotNull { it.toFloatOrNull() }
          if (nums.size >= 3) {
            separateNormals += Vec3(nums[0], nums[1], nums[2])
            if (expectedNormals > 0 && separateNormals.size >= expectedNormals) {
              mode = ParseMode.HEADER
            }
            continue
          }
        }
        ParseMode.UVS -> {
          val nums = stripOptionalIndexPrefix(tokens).mapNotNull { it.toFloatOrNull() }
          if (nums.size >= 2) {
            separateUvs += nums[0] to nums[1]
            if (expectedUvs > 0 && separateUvs.size >= expectedUvs) {
              mode = ParseMode.HEADER
            }
            continue
          }
        }
        ParseMode.FACES -> {
          if (parseFaceInto(stripOptionalIndexPrefix(tokens), currentVerts, currentFaces)) {
            if (expectedFaces > 0 && currentFaces.size >= expectedFaces) {
              mode = ParseMode.HEADER
            }
            continue
          }
        }
        ParseMode.HEADER -> Unit
      }

      // Heuristic fallback when in HEADER or section transitioned implicitly
      val stripped = stripOptionalIndexPrefix(tokens)
      val texCandidate = extractTextureFilename(tokens)
      val floats = stripped.mapNotNull { it.toFloatOrNull() }
      val ints = stripped.mapNotNull { it.substringBefore('/').toIntOrNull() }

      when {
        texCandidate != null -> {
          if (currentTexture == null) currentTexture = texCandidate
          if (texCandidate !in textureRefs) textureRefs += texCandidate
        }
        currentVerts.isNotEmpty() && looksLikePerFaceUvLine(stripped) -> {
          if (parseFaceInto(stripped, currentVerts, currentFaces)) {
            mode = ParseMode.FACES
          }
        }
        floats.size >= 3 &&
          stripped.size == floats.size &&
          (stripped.any { it.contains('.') } || floats.size >= 5) -> {
          parseVertexTokens(stripped)?.let {
            mode = ParseMode.VERTICES
            currentVerts += it
          }
        }
        ints.size >= 3 && currentVerts.isNotEmpty() -> {
          if (parseFaceInto(stripped, currentVerts, currentFaces)) {
            mode = ParseMode.FACES
          }
        }
      }
    }

    flushSubMeshIfReady()

    val formatLabel =
      when {
        subMeshes.isNotEmpty() ->
          "TRI Plain-Text SMF (${subMeshes.size} mesh${if (subMeshes.size > 1) "es" else ""})"
        currentVerts.isNotEmpty() ->
          "Partial SMF (${currentVerts.size} vertices, ${currentFaces.size} faces)"
        else -> "Unrecognized Mesh Layout"
      }

    val finalSummary =
      if (subMeshes.isEmpty() && currentVerts.isNotEmpty()) {
        "Parsed ${currentVerts.size} vertices, ${currentFaces.size} faces — inspect Source tab"
      } else {
        summaryNotes.joinToString(" • ").ifEmpty { "Plain-text SMF geometry" }
      }

    return EvoModel3D(
      name = fileName,
      formatLabel = formatLabel,
      subMeshes = subMeshes,
      textureRefs = textureRefs,
      minBounds = Vec3(0f, 0f, 0f),
      maxBounds = Vec3(0f, 0f, 0f),
      rawSummary = finalSummary,
    )
  }

  private fun parseFaceInto(
    tokens: List<String>,
    verts: MutableList<EvoVertex>,
    faces: MutableList<EvoFace>,
  ): Boolean {
    if (tokens.size < 3) return false
    val vertCount = verts.size
    if (vertCount <= 0) return false

    // Case A: Face line contains per-face UVs (common in TRI Build 5 / MTM2 / Nocturne SMF):
    // e.g. "i0 i1 i2 u0 v0 u1 v1 u2 v2" (9 nums)
    // or   "texIdx i0 i1 i2 u0 v0 u1 v1 u2 v2" (10 nums)
    // or   "3 i0 i1 i2 u0 v0 u1 v1 u2 v2 [texIdx]" (10-11 nums)
    val floats = tokens.mapNotNull { it.toFloatOrNull() }
    val ints = tokens.mapNotNull { it.substringBefore('/').toIntOrNull() }

    if (floats.size >= 9 && tokens.size == floats.size) {
      val (i0, i1, i2, uvStart, texIdx) =
        when {
          // Leading polygon count "3 i0 i1 i2 u0 v0 u1 v1 u2 v2 [texIdx]"
          tokens[0].toIntOrNull() == 3 &&
            floats.size >= 10 &&
            tokens[1].toIntOrNull() != null &&
            tokens[2].toIntOrNull() != null &&
            tokens[3].toIntOrNull() != null ->
            FaceSpec(
              tokens[1].toInt(),
              tokens[2].toInt(),
              tokens[3].toInt(),
              4,
              tokens.getOrNull(10)?.toIntOrNull() ?: 0,
            )
          // Trailing UVs: first 3 tokens are integer vertex indices, next 6 are float UVs
          tokens[0].toIntOrNull() != null &&
            tokens[1].toIntOrNull() != null &&
            tokens[2].toIntOrNull() != null &&
            tokens.slice(3..8).any { it.contains('.') } ->
            FaceSpec(
              tokens[0].toInt(),
              tokens[1].toInt(),
              tokens[2].toInt(),
              3,
              tokens.getOrNull(9)?.toIntOrNull() ?: 0,
            )
          // Leading texture index: "texIdx i0 i1 i2 u0 v0 u1 v1 u2 v2"
          tokens.size >= 10 &&
            tokens[0].toIntOrNull() != null &&
            tokens[1].toIntOrNull() != null &&
            tokens[2].toIntOrNull() != null &&
            tokens[3].toIntOrNull() != null ->
            FaceSpec(
              tokens[1].toInt(),
              tokens[2].toInt(),
              tokens[3].toInt(),
              4,
              tokens[0].toInt(),
            )
          else -> return false
        }

      if (i0 in 0 until vertCount && i1 in 0 until vertCount && i2 in 0 until vertCount && uvStart + 5 < floats.size) {
        val baseIdx = verts.size
        val v0 = verts[i0].copy(u = floats[uvStart], v = floats[uvStart + 1])
        val v1 = verts[i1].copy(u = floats[uvStart + 2], v = floats[uvStart + 3])
        val v2 = verts[i2].copy(u = floats[uvStart + 4], v = floats[uvStart + 5])
        verts += v0
        verts += v1
        verts += v2
        faces += EvoFace(baseIdx, baseIdx + 1, baseIdx + 2, texIdx)
        return true
      }
    }

    if (ints.size < 3) return false

    // Case B: Quad with explicit count "4 i0 i1 i2 i3"
    if (ints.size >= 5 && ints[0] == 4 && ints.slice(1..4).all { it in 0 until vertCount }) {
      val texIdx = ints.getOrElse(5) { 0 }
      faces += EvoFace(ints[1], ints[2], ints[3], texIdx)
      faces += EvoFace(ints[1], ints[3], ints[4], texIdx)
      return true
    }

    // Case C: Triangle with explicit count "3 i0 i1 i2 [texIdx]"
    if (ints.size >= 4 && ints[0] == 3 && ints.slice(1..3).all { it in 0 until vertCount }) {
      val texIdx = ints.getOrElse(4) { 0 }
      faces += EvoFace(ints[1], ints[2], ints[3], texIdx)
      return true
    }

    // Case D: Standard "i0 i1 i2 [texIdx]" (allow up to vertCount for 1-based detection later)
    val i0 = ints[0]
    val i1 = ints[1]
    val i2 = ints[2]
    val texIdx = ints.getOrElse(3) { 0 }
    if (i0 in 0..vertCount && i1 in 0..vertCount && i2 in 0..vertCount) {
      faces += EvoFace(i0, i1, i2, texIdx)
      return true
    }
    return false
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
            positions +=
              Vec3(
                tokens[1].toFloatOrNull() ?: 0f,
                tokens[2].toFloatOrNull() ?: 0f,
                tokens[3].toFloatOrNull() ?: 0f,
              )
          }
        }
        "vn" -> {
          if (tokens.size >= 4) {
            normals +=
              Vec3(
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
    val nums = tokens.mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }
    return when {
      nums.size >= 8 ->
        EvoVertex(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5], nums[6], nums[7])
      nums.size >= 6 ->
        EvoVertex(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5], 0f, 0f)
      nums.size >= 5 ->
        EvoVertex(nums[0], nums[1], nums[2], 0f, 0f, 0f, nums[3], nums[4])
      nums.size >= 3 ->
        EvoVertex(nums[0], nums[1], nums[2], 0f, 0f, 0f, 0f, 0f)
      else -> null
    }
  }

  private fun mergeSeparateAttributes(
    verts: List<EvoVertex>,
    normals: List<Vec3>,
    uvs: List<Pair<Float, Float>>,
  ): List<EvoVertex> {
    if (normals.isEmpty() && uvs.isEmpty()) return verts
    return verts.mapIndexed { idx, v ->
      val n = normals.getOrNull(idx)
      val uv = uvs.getOrNull(idx)
      v.copy(
        nx = n?.x ?: v.nx,
        ny = n?.y ?: v.ny,
        nz = n?.z ?: v.nz,
        u = uv?.first ?: v.u,
        v = uv?.second ?: v.v,
      )
    }
  }

  private fun normalizeFaceIndexBase(faces: List<EvoFace>, vertCount: Int): List<EvoFace> {
    if (faces.isEmpty()) return faces
    val minIdx = faces.minOf { minOf(it.i0, it.i1, it.i2) }
    val maxIdx = faces.maxOf { maxOf(it.i0, it.i1, it.i2) }
    val isOneBased = minIdx >= 1 && maxIdx == vertCount
    val shifted =
      if (isOneBased) {
        faces.map { it.copy(i0 = it.i0 - 1, i1 = it.i1 - 1, i2 = it.i2 - 1) }
      } else {
        faces
      }
    return shifted.filter { it.i0 in 0 until vertCount && it.i1 in 0 until vertCount && it.i2 in 0 until vertCount }
  }

  private fun looksLikePerFaceUvLine(tokens: List<String>): Boolean {
    if (tokens.size < 9) return false
    val floats = tokens.mapNotNull { it.toFloatOrNull() }
    if (floats.size != tokens.size) return false
    val nineTokenUv =
      tokens[0].toIntOrNull() != null &&
        tokens[1].toIntOrNull() != null &&
        tokens[2].toIntOrNull() != null &&
        tokens.slice(3..8).any { it.contains('.') }
    val tenTokenUv =
      tokens.size >= 10 &&
        tokens[0].toIntOrNull() != null &&
        tokens[1].toIntOrNull() != null &&
        tokens[2].toIntOrNull() != null &&
        tokens[3].toIntOrNull() != null &&
        tokens.slice(4..9).any { it.contains('.') }
    return nineTokenUv || tenTokenUv
  }

  private fun classifyLookahead(nextTokens: List<String>, hasVertices: Boolean): LookaheadKind {
    if (nextTokens.isEmpty()) return LookaheadKind.NONE
    if (extractTextureFilename(nextTokens) != null) return LookaheadKind.TEXTURE
    val cleaned = stripOptionalIndexPrefix(nextTokens)
    val floats = cleaned.mapNotNull { it.toFloatOrNull()?.takeIf(Float::isFinite) }
    val ints = cleaned.mapNotNull { it.toIntOrNull() }
    // A 4-integer tuple without decimals (e.g. "19,1,20,0") is a header count descriptor, not a vertex
    if (cleaned.size == 4 && ints.size == 4 && cleaned.none { it.contains('.') }) {
      return LookaheadKind.NONE
    }
    return when {
      hasVertices && looksLikePerFaceUvLine(cleaned) -> LookaheadKind.FACE
      hasVertices && ints.size >= 3 && ints.size == cleaned.size -> LookaheadKind.FACE
      floats.size >= 3 && cleaned.any { it.contains('.') } -> LookaheadKind.VERTEX
      !hasVertices && floats.size in listOf(3, 5, 6, 8) -> LookaheadKind.VERTEX
      else -> LookaheadKind.NONE
    }
  }

  private fun stripOptionalIndexPrefix(tokens: List<String>): List<String> {
    if (tokens.size >= 2 && tokens[0].endsWith(":") && tokens[0].dropLast(1).toIntOrNull() != null) {
      return tokens.drop(1)
    }
    return tokens
  }

  private fun extractTextureFilename(tokens: List<String>): String? {
    for (tok in tokens) {
      val clean = tok.trim('"', '\'', ',')
      if (
        clean.endsWith(".raw", true) ||
          clean.endsWith(".tga", true) ||
          clean.endsWith(".bmp", true) ||
          clean.endsWith(".tif", true) ||
          clean.endsWith(".png", true) ||
          clean.endsWith(".jpg", true)
      ) {
        return clean
      }
    }
    return null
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
    return line.replace("(", " ").replace(")", " ").split(Regex("[,\\s]+")).filter { it.isNotBlank() }
  }

  private fun blendModeFromKeyword(keyword: String): EvoBlendMode =
    when (keyword.trim().uppercase()) {
      "ADDITIVE", "GLOW", "PLUS" -> EvoBlendMode.ADDITIVE
      "ALPHA", "TRANSPARENT", "TRANSLUCENT" -> EvoBlendMode.ALPHA
      else -> EvoBlendMode.OPAQUE
    }

  private fun resolveSubMeshBlendMode(partName: String, declaredMode: EvoBlendMode): EvoBlendMode =
    if (isRearBrakeLightPartName(partName)) EvoBlendMode.ADDITIVE else declaredMode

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

  private data class FaceSpec(
    val i0: Int,
    val i1: Int,
    val i2: Int,
    val uvStart: Int,
    val texIdx: Int,
  )

  private enum class LookaheadKind {
    NONE,
    TEXTURE,
    VERTEX,
    FACE,
  }

  private enum class ParseMode {
    HEADER,
    TEXTURES,
    VERTICES,
    NORMALS,
    UVS,
    FACES,
  }
}
