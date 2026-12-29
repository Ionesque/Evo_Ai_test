package com.example.parser

import com.example.model.EvoTrackData
import com.example.model.TrackCollisionBox
import com.example.model.TrackPlacedObject
import com.example.model.TrackTerrainData
import com.example.model.TrackTileTexEntry
import com.example.model.TrackWaypoint
import com.example.model.Vec3
import kotlin.math.sqrt

data class SitTrackInfo(
  val trackStem: String,
  val trackName: String,
  val locale: String?,
  val levelFileName: String?,
  val descriptionFileName: String?,
  val logoBmpName: String?,
  val mapBmpName: String?,
  val backdropModelName: String?,
  val startWorldPos: Vec3?,
  val placedObjects: List<TrackPlacedObject>,
  val collisionBoxes: List<TrackCollisionBox> = emptyList(),
  val waypoints: List<TrackWaypoint>,
  val metadataPairs: List<Pair<String, String>>,
  val sitVersion: Int = 3,
)

data class LvlTrackRefs(
  val descriptionFileName: String?,
  val heightmapRawName: String?,
  val clrFileName: String?,
  val paletteActName: String?,
  val texListName: String?,
  val skyRawName: String?,
  val skyActName: String?,
  val waterHeight: Float?,
  val waterOpacity: Int = 0,
  val waterColorRgb: Triple<Int, Int, Int>? = null,
  val vegTextureName: String?,
)

data class TexTableResult(
  val baseTextureCount: Int,
  val shadowTextureCount: Int,
  val entries: List<TrackTileTexEntry>,
)

/**
 * Parses 4x4 Evolution `.SIT` track descriptors (from `world/`), `.LVL` level configs
 * (from `levels/`), `.TEX` tile texture tables (from `data/`), and `256×256` 16-bit LE
 * `.RAW` / `.CLR` / `.SDW` terrain grids.
 */
object EvoSitTrackParser {

  const val TILE_SIZE_FT = 32.0f
  const val HEIGHT_UNIT_SCALE = 1.0f / 32.0f

  fun isSitFormat(fileName: String, text: String): Boolean {
    if (fileName.endsWith(".sit", ignoreCase = true)) return true
    return text.contains("!Race Track Name", ignoreCase = true) ||
      text.contains("*** Boxes ***", ignoreCase = true) ||
      text.contains("*** Course ***", ignoreCase = true)
  }

  fun parseSit(fileName: String, text: String): SitTrackInfo {
    val stem = fileName.substringBeforeLast('.')
    var trackName = stem
    var locale: String? = null
    var levelFile: String? = null
    var descFile: String? = null
    var logoBmp: String? = null
    var mapBmp: String? = null
    var backdropModel: String? = null
    var startPos: Vec3? = null

    val placedObjects = mutableListOf<TrackPlacedObject>()
    val collisionBoxes = mutableListOf<TrackCollisionBox>()
    val waypoints = mutableListOf<TrackWaypoint>()
    val metadata = mutableListOf<Pair<String, String>>()

    val rawLines = text.lineSequence().map { it.trim() }.toList()
    var sitVersion = 3
    // Find version line + level filename (e.g. "version 3" or "version" / "3" / "zona.lvl")
    for (i in 0 until minOf(12, rawLines.size)) {
      val ln = rawLines[i]
      if (ln.startsWith("version", ignoreCase = true)) {
        val inline = ln.substringAfter(' ', "").trim().toIntOrNull()
        val nextInt = rawLines.getOrNull(i + 1)?.toIntOrNull()
        if (inline != null) {
          sitVersion = inline
        } else if (nextInt != null) {
          sitVersion = nextInt
        }
      }
      if (ln.endsWith(".lvl", ignoreCase = true)) {
        levelFile = ln
        break
      }
    }
    metadata += "SIT Version" to "$sitVersion"

    var section = "header"
    var inBox = false
    var boxIndex = 0
    var boxPos: Vec3? = null
    var boxOrient: Vec3? = null
    var boxModel: String? = null
    var boxDims: Vec3? = null
    var boxType = 0
    var boxFlags = 0
    var inCourseMain = false

    fun flushBox() {
      val p = boxPos
      val m = boxModel
      val d = boxDims
      val yawDeg = Math.toDegrees((boxOrient?.z ?: 0f).toDouble()).toFloat()
      val pitchDeg = Math.toDegrees((boxOrient?.x ?: 0f).toDouble()).toFloat()
      val rollDeg = Math.toDegrees((boxOrient?.y ?: 0f).toDouble()).toFloat()
      if (p != null) {
        if (!m.isNullOrBlank() && !m.equals("null", ignoreCase = true) && !m.equals("none", ignoreCase = true)) {
          placedObjects += TrackPlacedObject(m, p.x, p.y, p.z, yawDeg, pitchDeg, rollDeg, 1f)
        } else if (d != null && (d.x > 0f || d.y > 0f || d.z > 0f)) {
          collisionBoxes +=
            TrackCollisionBox(
              index = boxIndex,
              x = p.x,
              y = p.y,
              z = p.z,
              lengthFt = d.x,
              widthFt = d.y,
              heightFt = d.z,
              yawDeg = yawDeg,
              pitchDeg = pitchDeg,
              rollDeg = rollDeg,
              boxType = boxType,
              flags = boxFlags,
            )
        }
      }
      boxPos = null
      boxOrient = null
      boxModel = null
      boxDims = null
      boxType = 0
      boxFlags = 0
    }

    var i = 0
    while (i < rawLines.size) {
      val line = rawLines[i]
      val lower = line.lowercase()

      when {
        lower == "*** boxes ***" -> {
          if (inBox) flushBox()
          inBox = false
          section = "boxes"
          i++
          continue
        }
        lower == "*** ramps ***" || lower == "*** cylinders ***" || lower == "*** top crush ***" -> {
          if (inBox) flushBox()
          inBox = false
          section = "other_objects"
          i++
          continue
        }
        lower == "*** course ***" -> {
          if (inBox) flushBox()
          inBox = false
          section = "course"
          inCourseMain = true
          i++
          continue
        }
        lower.startsWith("@*********** extended course") || lower.startsWith("[course ") -> {
          inCourseMain = false
          section = "extended_course"
          i++
          continue
        }
        lower == "*** stadium ***" -> {
          if (inBox) flushBox()
          inBox = false
          section = "stadium"
          i++
          continue
        }
        lower == "*** backdrop ***" -> {
          if (inBox) flushBox()
          inBox = false
          section = "backdrop"
          i++
          continue
        }
        lower.startsWith("vehicle 1 of") && section == "header" -> {
          section = "vehicle1"
          i++
          continue
        }
        lower.startsWith("vehicle 2 of") && section == "vehicle1" -> {
          section = "vehicles"
          i++
          continue
        }
      }

      val next = rawLines.getOrNull(i + 1)?.takeIf { it.isNotEmpty() }

      when (section) {
        "header" -> {
          when (lower) {
            "!race track name", "race track name" -> if (next != null) {
              trackName = next
              metadata += "Track Name" to next
              i += 2
              continue
            }
            "race track locale" -> if (next != null) {
              locale = next
              metadata += "Locale" to next
              i += 2
              continue
            }
            "track description .txt file" -> if (next != null) {
              descFile = next
              metadata += "Description File" to next
              i += 2
              continue
            }
            "track logo .bmp file" -> if (next != null) {
              logoBmp = next
              metadata += "Logo BMP" to next
              i += 2
              continue
            }
            "track map .bmp file" -> if (next != null) {
              mapBmp = next
              metadata += "Map BMP" to next
              i += 2
              continue
            }
            "track race type" -> if (next != null) {
              metadata += "Race Type" to next
              i += 2
              continue
            }
            "!ambient sound,track length,weather mask" -> if (next != null) {
              metadata += "Ambient/Length/Weather" to next
              i += 2
              continue
            }
          }
        }
        "vehicle1" -> {
          if (lower == "wpos" && next != null && startPos == null) {
            parseVec3(next)?.let {
              startPos = it
              metadata += "Start wPos" to String.format("%.1f, %.1f, %.1f", it.x, it.y, it.z)
            }
            i += 2
            continue
          }
        }
        "boxes" -> {
          when {
            lower.startsWith("box ") && lower.contains(" of ") -> {
              if (inBox) flushBox()
              inBox = true
              boxIndex = lower.removePrefix("box ").substringBefore(" of ").trim().toIntOrNull() ?: (collisionBoxes.size + placedObjects.size + 1)
            }
            inBox && lower == "wpos" && next != null -> {
              boxPos = parseVec3(next)
              i += 2
              continue
            }
            inBox && lower == "worient" && next != null -> {
              boxOrient = parseVec3(next)
              i += 2
              continue
            }
            inBox && lower == "model" && next != null -> {
              boxModel = next
              i += 2
              continue
            }
            inBox && lower == "length,width,height" && next != null -> {
              boxDims = parseVec3(next)
              i += 2
              continue
            }
            inBox && (lower == "!type,flags" || lower == "type,flags") && next != null -> {
              val tf = next.split(',').mapNotNull { it.trim().toIntOrNull() }
              if (tf.isNotEmpty()) boxType = tf[0]
              if (tf.size > 1) boxFlags = tf[1]
              i += 2
              continue
            }
          }
        }
        "course" -> {
          if (inCourseMain && (lower == "cstart" || lower == "cend") && next != null) {
            parseVec3(next)?.let { v ->
              if (lower == "cstart" || waypoints.isEmpty()) {
                waypoints += TrackWaypoint(waypoints.size + 1, v.x, v.y, v.z)
              }
            }
            i += 2
            continue
          }
        }
        "backdrop" -> {
          if (lower == "backdropmodelname" && next != null) {
            backdropModel = next.takeIf { !it.equals("none", ignoreCase = true) && !it.equals("null", ignoreCase = true) }
            if (backdropModel != null) metadata += "Backdrop" to backdropModel!!
            i += 2
            continue
          }
        }
      }
      i++
    }
    if (inBox) flushBox()

    val effectiveStem = levelFile?.substringBeforeLast('.')?.trim()?.takeIf { it.isNotEmpty() } ?: stem
    if (levelFile != null) metadata += "Level File" to levelFile!!
    if (placedObjects.isNotEmpty()) metadata += "Placed Props" to "${placedObjects.size}"
    if (collisionBoxes.isNotEmpty()) metadata += "Collision Boxes" to "${collisionBoxes.size}"
    if (waypoints.isNotEmpty()) metadata += "Course Waypoints" to "${waypoints.size}"

    return SitTrackInfo(
      trackStem = effectiveStem,
      trackName = trackName,
      locale = locale,
      levelFileName = levelFile,
      descriptionFileName = descFile,
      logoBmpName = logoBmp,
      mapBmpName = mapBmp,
      backdropModelName = backdropModel,
      startWorldPos = startPos,
      placedObjects = placedObjects,
      collisionBoxes = collisionBoxes,
      waypoints = waypoints,
      metadataPairs = metadata,
      sitVersion = sitVersion,
    )
  }

  fun parseLvl(text: String): LvlTrackRefs {
    val lines = text.lineSequence().map { it.trim() }.toList()
    // Standard 4x4 Evo .LVL positional header (lines 1..17)
    // 1: flag, 2: desc.txt, 3: height.raw, 4: clr, 5: palette.act, 6: tex, ... 11: sky.raw, 12: sky.act
    fun at(idx: Int): String? =
      lines.getOrNull(idx)?.takeIf {
        it.isNotEmpty() && !it.startsWith("!") && !it.startsWith("@") &&
          !it.startsWith("#") && !it.startsWith("$") && !it.startsWith("%")
      }

    var waterHeight: Float? = null
    var waterOpacity = 0
    var waterColorRgb: Triple<Int, Int, Int>? = null
    var vegTexture: String? = null
    for (i in lines.indices) {
      val lower = lines[i].lowercase()
      val next = lines.getOrNull(i + 1)?.trim()
      when {
        lower.startsWith("!waterheight") && next != null -> {
          waterHeight = next.substringBefore(',').trim().toFloatOrNull()
        }
        lower.startsWith("@waterr") && next != null -> {
          val parts = next.split(',').mapNotNull { it.trim().toIntOrNull() }
          if (parts.size >= 3) {
            waterColorRgb = Triple(parts[0].coerceIn(0, 255), parts[1].coerceIn(0, 255), parts[2].coerceIn(0, 255))
          }
          if (parts.size >= 4) {
            waterOpacity = parts[3].coerceIn(0, 255)
          }
        }
        lower.startsWith("%vegtexture") && next != null -> {
          vegTexture = next.takeIf { it.isNotEmpty() && !it.equals("NULL.RAW", ignoreCase = true) }
        }
      }
    }

    return LvlTrackRefs(
      descriptionFileName = at(1),
      heightmapRawName = at(2),
      clrFileName = at(3),
      paletteActName = at(4),
      texListName = at(5),
      skyRawName = at(10),
      skyActName = at(11),
      waterHeight = waterHeight,
      waterOpacity = waterOpacity,
      waterColorRgb = waterColorRgb,
      vegTextureName = vegTexture,
    )
  }

  fun parseTexTable(text: String): TexTableResult {
    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    var baseCount = 0
    var shadowCount = 0
    val entries = mutableListOf<TrackTileTexEntry>()

    var i = 0
    while (i < lines.size) {
      val line = lines[i]
      val lower = line.lowercase()
      if (lower == "version") {
        i += 2
        continue
      }
      if (lower.startsWith("texturecount")) {
        val counts = lines.getOrNull(i + 1)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
        if (counts.isNotEmpty()) baseCount = counts[0]
        if (counts.size > 1) shadowCount = counts[1]
        i += 2
        continue
      }
      val parts = line.split(',').map { it.trim() }
      if (parts.size >= 3) {
        val flags = parts[0].toIntOrNull() ?: 0
        val rot = (parts[1].toIntOrNull() ?: 0) and 3
        val fileName = parts[2]
        if (fileName.isNotEmpty()) {
          val idx = entries.size
          val isShadow = baseCount > 0 && idx >= baseCount
          entries +=
            TrackTileTexEntry(
              index = idx,
              flags = flags,
              rotation = rot,
              fileName = fileName,
              isShadowVariant = isShadow,
            )
        }
      }
      i++
    }
    if (baseCount == 0) baseCount = entries.size
    return TexTableResult(baseCount, shadowCount, entries)
  }

  fun buildTerrainData(
    rawBytes: ByteArray?,
    clrBytes: ByteArray?,
    sdwBytes: ByteArray?,
    texTable: TexTableResult?,
    sitVersion: Int = 3,
  ): TrackTerrainData? {
    if (rawBytes == null || rawBytes.size < 128) return null
    val sampleCount = rawBytes.size / 2
    val side16 = sqrt(sampleCount.toDouble()).toInt()
    val is16Bit = side16 * side16 == sampleCount && side16 >= 16

    val gridSize: Int
    val heightMapFt: FloatArray
    var minH = Float.POSITIVE_INFINITY
    var maxH = Float.NEGATIVE_INFINITY

    if (is16Bit) {
      gridSize = side16
      heightMapFt = FloatArray(gridSize * gridSize)
      for (i in heightMapFt.indices) {
        val lo = rawBytes[i * 2].toInt() and 0xFF
        val hi = rawBytes[i * 2 + 1].toInt() and 0xFF
        val rawU16 = (hi shl 8) or lo
        val hFt = rawU16 * HEIGHT_UNIT_SCALE
        heightMapFt[i] = hFt
        if (hFt < minH) minH = hFt
        if (hFt > maxH) maxH = hFt
      }
    } else {
      val side8 = sqrt(rawBytes.size.toDouble()).toInt()
      if (side8 * side8 != rawBytes.size || side8 < 16) return null
      gridSize = side8
      heightMapFt = FloatArray(gridSize * gridSize)
      for (i in heightMapFt.indices) {
        // GROUND.CPP::load() line 1730: groundArrayY0(z,x) = f.getChar() * 2 * ALT_SCALE -> byte * 2.0 ft
        val hFt = (rawBytes[i].toInt() and 0xFF) * 2.0f
        heightMapFt[i] = hFt
        if (hFt < minH) minH = hFt
        if (hFt > maxH) maxH = hFt
      }
    }

    val expectedBytes16 = gridSize * gridSize * 2
    val clrMask = if (sitVersion >= 3) 0x0FFF else 0xFFFF
    val clrIndices =
      if (clrBytes != null && clrBytes.size >= expectedBytes16) {
        IntArray(gridSize * gridSize) { i ->
          val lo = clrBytes[i * 2].toInt() and 0xFF
          val hi = clrBytes[i * 2 + 1].toInt() and 0xFF
          ((hi shl 8) or lo) and clrMask
        }
      } else {
        null
      }

    val sdwIndices =
      if (sdwBytes != null && sdwBytes.size >= expectedBytes16) {
        IntArray(gridSize * gridSize) { i ->
          val lo = sdwBytes[i * 2].toInt() and 0xFF
          val hi = sdwBytes[i * 2 + 1].toInt() and 0xFF
          (hi shl 8) or lo
        }
      } else {
        null
      }

    return TrackTerrainData(
      gridSize = gridSize,
      tileSizeFt = TILE_SIZE_FT,
      heightMapFt = heightMapFt,
      minHeightFt = if (minH.isFinite()) minH else 0f,
      maxHeightFt = if (maxH.isFinite()) maxH else 0f,
      clrIndices = clrIndices,
      sdwIndices = sdwIndices,
      texEntries = texTable?.entries.orEmpty(),
      baseTextureCount = texTable?.baseTextureCount ?: 0,
      shadowTextureCount = texTable?.shadowTextureCount ?: 0,
    )
  }

  fun buildEvoTrackData(
    sitFileName: String,
    sitInfo: SitTrackInfo,
    lvlRefs: LvlTrackRefs?,
    descriptionText: String?,
    rawBytes: ByteArray?,
    clrBytes: ByteArray?,
    sdwBytes: ByteArray?,
    texTable: TexTableResult?,
  ): EvoTrackData {
    val terrainData = buildTerrainData(rawBytes, clrBytes, sdwBytes, texTable, sitInfo.sitVersion)
    val metadata = sitInfo.metadataPairs.toMutableList()
    if (terrainData != null) {
      metadata += "Terrain Grid" to "${terrainData.gridSize}×${terrainData.gridSize} (endless loop)"
      metadata +=
        "Elevation Range" to String.format("%.1f – %.1f ft", terrainData.minHeightFt, terrainData.maxHeightFt)
      metadata += "Tile Textures (.TEX)" to "${terrainData.baseTextureCount} base + ${terrainData.shadowTextureCount} shadow"
      metadata += "Tile Index (.CLR)" to if (terrainData.clrIndices != null) "Loaded" else "Missing"
      metadata += "Shadow Map (.SDW)" to if (terrainData.sdwIndices != null) "Loaded" else "Missing"
    }

    // Legacy normalized preview grid for fallback compatibility
    val previewGrid =
      if (terrainData != null) {
        val target = minOf(terrainData.gridSize, 64)
        val step = (terrainData.gridSize / target).coerceAtLeast(1)
        val range = (terrainData.maxHeightFt - terrainData.minHeightFt).coerceAtLeast(1f)
        val arr = FloatArray(target * target)
        for (z in 0 until target) {
          for (x in 0 until target) {
            arr[z * target + x] = ((terrainData.heightAt(x * step, z * step) - terrainData.minHeightFt) / range).coerceIn(0f, 1f)
          }
        }
        target to arr
      } else {
        36 to FloatArray(36 * 36)
      }

    val rawName = lvlRefs?.heightmapRawName ?: "${sitInfo.trackStem}.raw"
    val clrName = lvlRefs?.clrFileName ?: "${sitInfo.trackStem}.clr"
    val texName = lvlRefs?.texListName ?: "${sitInfo.trackStem}.tex"
    val sdwName = "${sitInfo.trackStem}.sdw"
    val fmtLabel =
      if (terrainData != null) {
        "4x4 Evo Track • ${terrainData.gridSize}² Endless (${sitInfo.trackStem}.SIT)"
      } else {
        "4x4 Evo Track Definition (.${sitFileName.substringAfterLast('.', "SIT").uppercase()})"
      }

    return EvoTrackData(
      name = sitInfo.trackName,
      formatLabel = fmtLabel,
      heightmapName = rawName,
      groundTextureName = lvlRefs?.vegTextureName,
      skyboxName = lvlRefs?.skyRawName ?: sitInfo.backdropModelName,
      sunColor = null,
      fogColor = null,
      fogDistance = null,
      terrainGridSize = terrainData?.gridSize ?: previewGrid.first,
      terrainScaleXZ = TILE_SIZE_FT,
      terrainScaleY = 1.0f,
      heights = previewGrid.second,
      hasRealHeightmap = terrainData != null,
      placedObjects = sitInfo.placedObjects,
      waypoints = sitInfo.waypoints,
      metadataPairs = metadata,
      trackStem = sitInfo.trackStem,
      locale = sitInfo.locale,
      description = descriptionText?.trim()?.takeIf { it.isNotEmpty() },
      levelFileName = sitInfo.levelFileName,
      clrFileName = clrName,
      texFileName = texName,
      sdwFileName = sdwName,
      paletteFileName = lvlRefs?.paletteActName,
      backdropModelName = sitInfo.backdropModelName,
      startWorldPos = sitInfo.startWorldPos,
      terrainData = terrainData,
      totalTileTextureCount = terrainData?.baseTextureCount ?: 0,
      hasShadowMap = terrainData?.sdwIndices != null,
      hasClrMap = terrainData?.clrIndices != null,
      sitVersion = sitInfo.sitVersion,
      collisionBoxes = sitInfo.collisionBoxes,
      totalUniquePropModelCount = sitInfo.placedObjects.map { it.modelName.lowercase() }.distinct().size,
      waterHeightFt = lvlRefs?.waterHeight,
      waterOpacity = lvlRefs?.waterOpacity ?: 0,
      waterColorRgb = lvlRefs?.waterColorRgb,
      skyActName = lvlRefs?.skyActName,
    )
  }

  private fun parseVec3(raw: String): Vec3? {
    val nums = raw.split(',').mapNotNull { it.trim().toFloatOrNull() }
    return if (nums.size >= 3) Vec3(nums[0], nums[1], nums[2]) else null
  }
}
