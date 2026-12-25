package com.example.parser

import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.TrackPlacedObject
import com.example.model.TrackWaypoint
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Parses 4x4 Evolution plain-text track/level files (.LVL, .SIT, .SCN)
 * and truck definition files (.TRK, .TXT).
 */
object TrackAndTruckParser {

  fun parseTrack(
    fileName: String,
    text: String,
    heightmapBytes: ByteArray? = null,
  ): EvoTrackData {
    var trackName = fileName.substringBeforeLast('.')
    var heightmapName: String? = null
    var groundTextureName: String? = null
    var skyboxName: String? = null
    var sunColor: String? = null
    var fogColor: String? = null
    var fogDistance: Float? = null
    var terrainScaleXZ = 4.0f
    var terrainScaleY = 1.0f

    val placedObjects = mutableListOf<TrackPlacedObject>()
    val waypoints = mutableListOf<TrackWaypoint>()
    val metadataPairs = mutableListOf<Pair<String, String>>()

    val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    var currentSection = ""

    for (rawLine in lines) {
      val line = rawLine.substringBefore("//").substringBefore(";").trim()
      if (line.isEmpty()) continue

      if (line.startsWith("[") && line.endsWith("]")) {
        currentSection = line.removePrefix("[").removeSuffix("]").trim().lowercase()
        continue
      }

      // Check key=value or key: value
      val eqIdx = line.indexOf('=')
      if (eqIdx > 0) {
        val key = line.substring(0, eqIdx).trim()
        val value = line.substring(eqIdx + 1).trim().trim('"', '\'')
        val lowerKey = key.lowercase()

        when (lowerKey) {
          "trackname",
          "name",
          "title" -> if (currentSection.isEmpty() || currentSection == "track" || currentSection == "level") trackName = value
          "heightmap",
          "heightfile",
          "terrainraw" -> heightmapName = value
          "groundtexture",
          "terraintexture",
          "basetexture" -> groundTextureName = value
          "skybox",
          "skydome",
          "skytexture" -> skyboxName = value
          "suncolor",
          "ambientcolor" -> sunColor = value
          "fogcolor" -> fogColor = value
          "fogdistance",
          "fogfar" -> fogDistance = value.toFloatOrNull()
          "terrainscalexz",
          "cellsize",
          "gridscale" -> terrainScaleXZ = value.toFloatOrNull() ?: terrainScaleXZ
          "terrainscaley",
          "heightscale",
          "maxelevation" -> terrainScaleY = value.toFloatOrNull() ?: terrainScaleY
          "addmodel",
          "object",
          "prop" -> parsePlacedObject(value)?.let { placedObjects += it }
          "waypoint",
          "checkpoint",
          "racepoint" -> {
            val nums = value.split(Regex("[,\\s]+")).mapNotNull { it.toFloatOrNull() }
            if (nums.size >= 3) {
              waypoints += TrackWaypoint(waypoints.size + 1, nums[0], nums[1], nums[2])
            }
          }
        }
        metadataPairs += key to value
        continue
      }

      // Space-separated TRI SIT/LVL directives
      val tokens = line.split(Regex("[,\\s]+")).filter { it.isNotBlank() }
      if (tokens.isEmpty()) continue
      val directive = tokens[0].lowercase()

      when (directive) {
        "trackname",
        "levelname" -> trackName = tokens.drop(1).joinToString(" ").trim('"', '\'')
        "heightmap",
        "heightfile" -> heightmapName = tokens.getOrNull(1)?.trim('"', '\'')
        "groundtexture",
        "terraintexture" -> groundTextureName = tokens.getOrNull(1)?.trim('"', '\'')
        "skybox",
        "skydome" -> skyboxName = tokens.getOrNull(1)?.trim('"', '\'')
        "addmodel",
        "model" -> {
          parsePlacedObject(tokens.drop(1).joinToString(" "))?.let { placedObjects += it }
        }
        "waypoint",
        "checkpoint",
        "wp" -> {
          val nums = tokens.drop(1).mapNotNull { it.toFloatOrNull() }
          if (nums.size >= 3) {
            waypoints += TrackWaypoint(waypoints.size + 1, nums[0], nums[1], nums[2])
          }
        }
        else -> {
          // If inside [WayPoints] or [ModelList]
          if (currentSection.contains("waypoint") || currentSection.contains("path")) {
            val nums = tokens.mapNotNull { it.toFloatOrNull() }
            if (nums.size >= 3) {
              waypoints += TrackWaypoint(waypoints.size + 1, nums[0], nums[1], nums[2])
            }
          } else if (currentSection.contains("model") || currentSection.contains("object")) {
            parsePlacedObject(line)?.let { placedObjects += it }
          }
        }
      }
    }

    val (gridSize, heights, hasRealHeightmap) = buildTerrainGrid(heightmapBytes, waypoints)

    return EvoTrackData(
      name = trackName,
      formatLabel = "4x4 Evo Track Definition (.${fileName.substringAfterLast('.', "LVL").uppercase()})",
      heightmapName = heightmapName,
      groundTextureName = groundTextureName,
      skyboxName = skyboxName,
      sunColor = sunColor,
      fogColor = fogColor,
      fogDistance = fogDistance,
      terrainGridSize = gridSize,
      terrainScaleXZ = terrainScaleXZ,
      terrainScaleY = terrainScaleY,
      heights = heights,
      hasRealHeightmap = hasRealHeightmap,
      placedObjects = placedObjects,
      waypoints = waypoints,
      metadataPairs = metadataPairs,
    )
  }

  fun parseTruckSpec(fileName: String, text: String): EvoTruckSpec {
    var truckName = fileName.substringBeforeLast('.')
    var modelRef: String? = null
    var tireRef: String? = null
    val specs = mutableListOf<Pair<String, String>>()

    text.lineSequence().forEach { raw ->
      val line = raw.substringBefore("//").substringBefore(";").trim()
      if (line.isEmpty() || (line.startsWith("[") && line.endsWith("]"))) return@forEach

      val eqIdx = line.indexOf('=')
      val key: String
      val value: String
      if (eqIdx > 0) {
        key = line.substring(0, eqIdx).trim()
        value = line.substring(eqIdx + 1).trim().trim('"', '\'')
      } else {
        val parts = line.split(Regex("\\s+"), limit = 2)
        if (parts.size < 2) return@forEach
        key = parts[0].trim()
        value = parts[1].trim().trim('"', '\'')
      }

      val lower = key.lowercase()
      if (lower == "truckname" || lower == "name" || lower == "vehicle_name") truckName = value
      if (lower == "bodymodel" || lower == "model" || lower == "chassismodel") modelRef = value
      if (lower == "tiremodel" || lower == "wheelmodel") tireRef = value
      specs += key to value
    }

    return EvoTruckSpec(
      name = truckName,
      modelRef = modelRef,
      tireModelRef = tireRef,
      specs = specs,
    )
  }

  private fun parsePlacedObject(spec: String): TrackPlacedObject? {
    val tokens = spec.split(Regex("[,\\s]+")).filter { it.isNotBlank() }
    if (tokens.size < 4) return null
    val modelName = tokens[0].trim('"', '\'')
    val nums = tokens.drop(1).mapNotNull { it.toFloatOrNull() }
    if (nums.size < 3) return null
    return TrackPlacedObject(
      modelName = modelName,
      x = nums[0],
      y = nums[1],
      z = nums[2],
      yawDeg = nums.getOrElse(3) { 0f },
      pitchDeg = nums.getOrElse(4) { 0f },
      rollDeg = nums.getOrElse(5) { 0f },
      scale = nums.getOrElse(6) { 1f },
    )
  }

  private fun buildTerrainGrid(
    heightmapBytes: ByteArray?,
    waypoints: List<TrackWaypoint>,
  ): Triple<Int, FloatArray, Boolean> {
    if (heightmapBytes != null && heightmapBytes.isNotEmpty()) {
      // Check 8-bit square or 16-bit square heightmap
      val len8 = heightmapBytes.size
      val side8 = sqrt(len8.toDouble()).toInt()
      if (side8 * side8 == len8 && side8 >= 8) {
        val targetSide = minOf(side8, 64)
        val step = side8 / targetSide
        val out = FloatArray(targetSide * targetSide)
        for (z in 0 until targetSide) {
          for (x in 0 until targetSide) {
            val rawByte = heightmapBytes[(z * step) * side8 + (x * step)].toInt() and 0xFF
            out[z * targetSide + x] = rawByte / 255f
          }
        }
        return Triple(targetSide, out, true)
      }
      val len16 = len8 / 2
      val side16 = sqrt(len16.toDouble()).toInt()
      if (side16 * side16 == len16 && side16 >= 8) {
        val targetSide = minOf(side16, 64)
        val step = side16 / targetSide
        val out = FloatArray(targetSide * targetSide)
        for (z in 0 until targetSide) {
          for (x in 0 until targetSide) {
            val idx = ((z * step) * side16 + (x * step)) * 2
            val lo = heightmapBytes[idx].toInt() and 0xFF
            val hi = heightmapBytes[idx + 1].toInt() and 0xFF
            val sample = (hi shl 8) or lo
            out[z * targetSide + x] = sample / 65535f
          }
        }
        return Triple(targetSide, out, true)
      }
    }

    // Fallback preview contour derived purely from track waypoints when .RAW heightmap isn't co-loaded
    val grid = 36
    val out = FloatArray(grid * grid)
    val maxX = waypoints.maxOfOrNull { kotlin.math.abs(it.x) }?.coerceAtLeast(10f) ?: 50f
    val maxZ = waypoints.maxOfOrNull { kotlin.math.abs(it.z) }?.coerceAtLeast(10f) ?: 50f
    val maxY = waypoints.maxOfOrNull { it.y }?.coerceAtLeast(1f) ?: 10f

    for (gz in 0 until grid) {
      for (gx in 0 until grid) {
        val nx = (gx / (grid - 1f)) * 2f - 1f
        val nz = (gz / (grid - 1f)) * 2f - 1f
        val wx = nx * maxX
        val wz = nz * maxZ
        var h = 0.18f + 0.12f * sin(nx * 3.1f) * cos(nz * 2.7f)
        for (wp in waypoints) {
          val dx = (wx - wp.x) / (maxX * 0.35f)
          val dz = (wz - wp.z) / (maxZ * 0.35f)
          val influence = exp(-(dx * dx + dz * dz))
          h += influence * (wp.y / maxY) * 0.55f
        }
        out[gz * grid + gx] = h.coerceIn(0f, 1f)
      }
    }
    return Triple(grid, out, false)
  }
}
