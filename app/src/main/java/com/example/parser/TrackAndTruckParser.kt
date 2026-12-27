package com.example.parser

import com.example.model.EngineAspiration
import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.SlipDiffType
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TrackPlacedObject
import com.example.model.TrackWaypoint
import com.example.model.TransferCaseType
import com.example.model.TruckLightDef
import com.example.model.TruckPaintColor
import com.example.model.TruckWheelMount
import com.example.model.Vec3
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
    val lines =
      text
        .removePrefix("\uFEFF")
        .lineSequence()
        .map { it.substringBefore("//").substringBefore(";").trim() }
        .filter { it.isNotEmpty() && !(it.startsWith("[") && it.endsWith("]")) }
        .toList()

    // Detect whether this is a TRI paired-line .TRK file (key on line N, value on line N+1)
    // vs a legacy single-line key=value / key value file.
    val isPairedLineTrk =
      lines.any {
        val lower = it.lowercase()
        lower == "truckmodelbasename" ||
          lower == "tiremodelbasename" ||
          lower == "truckname" ||
          lower == "version" ||
          lower == "faxle.rtire.static_bpos" ||
          lower == "whipantenna.bpos" ||
          lower == "faxle.slipdifftype" ||
          lower == "xm.lowxferratio" ||
          lower == "xm.xfrlowratio" ||
          lower == "xm.type" ||
          lower == "eng.aspiration" ||
          lower == "colorlist[]"
      }

    return if (isPairedLineTrk) {
      parsePairedTrk(fileName, lines)
    } else {
      parseLegacySingleLineTrk(fileName, lines)
    }
  }

  private fun parsePairedTrk(fileName: String, lines: List<String>): EvoTruckSpec {
    var truckName = fileName.substringBeforeLast('.')
    var make = ""
    var model = ""
    var truckClass = ""
    var year = ""
    var cost: Int? = null
    var quickClass: Int? = null
    var hp: Float? = null
    var torque: Float? = null
    var dryWeight: Float? = null
    var lengthFt = 14.8f
    var widthFt = 5.8f
    var heightFt = 5.8f
    var wheelbaseFt = 8.7f
    var frontTrackFt = 5.0f
    var rearTrackFt = 5.0f
    var accelRating: Float? = null
    var topSpeedHint: Float? = null
    var handlingRating: Float? = null
    var driveTypeCode = 1
    var xmTypeOverride: TransferCaseType? = null
    var frontSlipDiffType = SlipDiffType.OPEN
    var rearSlipDiffType = SlipDiffType.OPEN
    var aspiration = EngineAspiration.NATURALLY_ASPIRATED
    var dragCoeff = 0.40f
    var steeringScaler = 0.45f
    var maxBrakeForcePct = 1.0f
    var frontTorquePct = 0.45f
    var rearTorquePct = 0.55f
    var frontSpringRate = 1050f
    var rearSpringRate = 1120f
    var maxCompressionFt = 1.25f
    var tireCorneringGrip = 1.75f
    var finalDriveRatio = 4.10f
    var axleRatio = 1.0f
    var lowRangeRatio = 2.12f
    var maxHpRpm = 4800f
    var maxTorqueRpm = 2800f
    var redlineRpm = 5600f
    var upshiftRpm = 4600f
    var downshiftRpm = 2000f
    val gearRatios = mutableListOf<Float>()
    val torqueTable = mutableListOf<Float>()

    var modelRef: String? = null
    var tireRef: String? = null
    var axleRef: String? = null
    var shockTexRef: String? = null
    var barTexRef: String? = null
    var frontSuspType = SuspensionType.INDEPENDENT
    var rearSuspType = SuspensionType.INDEPENDENT
    var frontSpringType = SpringType.COIL_OVER_SHOCK
    var rearSpringType = SpringType.COIL_OVER_SHOCK
    var axlebarOffset = Vec3(0f, 0f, 0f)
    var driveshaftPos = Vec3(0f, 0f, 0f)
    var driverHeadPos: Vec3? = null
    var whipAntennaPos: Vec3? = null

    val wheelMounts = mutableListOf<TruckWheelMount>()
    val stockParts = mutableListOf<String>()
    val paintColors = mutableListOf<TruckPaintColor>()
    val collisionPoints = mutableListOf<Vec3>()
    val specs = mutableListOf<Pair<String, String>>()

    var maxGear = 8
    var torqueTableCount = 13
    var numLights = 0
    var numStockParts = 0
    var numColors = 1
    val lightBuilders = LinkedHashMap<Int, MutableLightBuilder>()

    var i = 0
    while (i < lines.size) {
      val key = lines[i]
      val lower = key.lowercase()

      // Check inline "key = value" just in case
      val eqIdx = key.indexOf('=')
      if (eqIdx > 0) {
        val k = key.substring(0, eqIdx).trim()
        val v = key.substring(eqIdx + 1).trim().trim('"', '\'')
        specs += k to v
        i++
        continue
      }

      when {
        lower.startsWith("xm.gear_ratio[]") -> {
          val vals = lines.subList((i + 1).coerceAtMost(lines.size), (i + 1 + maxGear).coerceAtMost(lines.size))
          gearRatios.clear()
          vals.mapNotNullTo(gearRatios) { it.toFloatOrNull() }
          specs += "Gear Ratios" to vals.joinToString(", ")
          i += 1 + vals.size
        }
        lower.startsWith("xm.gearinertia[]") -> {
          val count = minOf(maxGear, lines.size - i - 1)
          i += 1 + count.coerceAtLeast(0)
        }
        lower.startsWith("eng.torquetable[]") -> {
          val count = minOf(torqueTableCount, lines.size - i - 1).coerceAtLeast(0)
          torqueTable.clear()
          for (k in 1..count) {
            lines[i + k].toFloatOrNull()?.let { torqueTable += it }
          }
          i += 1 + count
        }
        lower == "sc[].pt" -> {
          var j = i + 1
          while (j < lines.size && isFloatTuple(lines[j], 3)) {
            val nums = parseFloatList(lines[j])
            collisionPoints += Vec3(nums[0], nums[1], nums[2])
            j++
          }
          specs += "Collision Hull Points" to "${collisionPoints.size}"
          i = j
        }
        lower == "wave file" -> {
          var j = i + 1
          val waves = mutableListOf<String>()
          while (j < lines.size && waves.size < 3 && lines[j].contains(".wav", ignoreCase = true)) {
            waves += lines[j]
            j++
          }
          if (waves.isNotEmpty()) specs += "Wave Files" to waves.distinct().joinToString(", ")
          i = j
        }
        lower == "stockpartlist[]" -> {
          val count = minOf(numStockParts, lines.size - i - 1).coerceAtLeast(0)
          for (k in 1..count) {
            stockParts += lines[i + k]
          }
          if (stockParts.isNotEmpty()) specs += "Stock Parts ($count)" to stockParts.joinToString(", ")
          i += 1 + count
        }
        lower == "colorlist[]" -> {
          var j = i + 1
          var read = 0
          while (j < lines.size && read < numColors) {
            val parts = lines[j].split(',').map { it.trim() }
            val floats = parts.take(3).mapNotNull { it.toFloatOrNull() }
            val rgb = parts.drop(3).take(3).mapNotNull { it.toIntOrNull() }
            if (floats.size == 3 && rgb.size == 3) {
              val altTex = parts.getOrNull(6)?.takeIf { it.isNotEmpty() && !it.equals("NULL", ignoreCase = true) }
              paintColors +=
                TruckPaintColor(
                  hueShift = floats[0],
                  satShift = floats[1],
                  valShift = floats[2],
                  r = rgb[0].coerceIn(0, 255),
                  g = rgb[1].coerceIn(0, 255),
                  b = rgb[2].coerceIn(0, 255),
                  altTextureName = altTex,
                )
              read++
              j++
            } else {
              break
            }
          }
          i = j
        }
        else -> {
          val value = lines.getOrNull(i + 1) ?: ""
          when (lower) {
            "truckname" -> truckName = value
            "truckmake" -> make = value
            "truckmodel" -> model = value
            "truckclass" -> truckClass = value
            "truckmodelyear" -> year = value
            "truckcost" -> cost = value.toIntOrNull()
            "truckquickclass" -> quickClass = value.toIntOrNull()
            "trucklength" -> lengthFt = value.toFloatOrNull() ?: lengthFt
            "truckwidth" -> widthFt = value.toFloatOrNull() ?: widthFt
            "truckheight" -> heightFt = value.toFloatOrNull() ?: heightFt
            "truckwheelbase" -> wheelbaseFt = value.toFloatOrNull() ?: wheelbaseFt
            "truckfronttrack" -> frontTrackFt = value.toFloatOrNull() ?: frontTrackFt
            "truckreartrack" -> rearTrackFt = value.toFloatOrNull() ?: rearTrackFt
            "truckacceleration" -> accelRating = value.toFloatOrNull()
            "trucktopspeed" -> topSpeedHint = value.toFloatOrNull()
            "truckhandling" -> handlingRating = value.toFloatOrNull()
            "drive_type" -> driveTypeCode = value.toIntOrNull() ?: driveTypeCode
            "xm.type" -> xmTypeOverride = TransferCaseType.fromCode(value.toIntOrNull())
            "faxle.slipdifftype" -> frontSlipDiffType = SlipDiffType.fromCode(value.toIntOrNull())
            "raxle.slipdifftype" -> rearSlipDiffType = SlipDiffType.fromCode(value.toIntOrNull())
            "eng.aspiration" -> aspiration = EngineAspiration.fromCode(value.toIntOrNull())
            "cd" -> dragCoeff = value.toFloatOrNull() ?: dragCoeff
            "steering_scaler" -> steeringScaler = value.toFloatOrNull() ?: steeringScaler
            "max_brake_force_pct" -> maxBrakeForcePct = value.toFloatOrNull() ?: maxBrakeForcePct
            "faxle.torque_pct" -> frontTorquePct = value.toFloatOrNull() ?: frontTorquePct
            "raxle.torque_pct" -> rearTorquePct = value.toFloatOrNull() ?: rearTorquePct
            "faxle.spring_rate" -> frontSpringRate = value.toFloatOrNull() ?: frontSpringRate
            "raxle.spring_rate" -> rearSpringRate = value.toFloatOrNull() ?: rearSpringRate
            "faxle.maxcompr" -> maxCompressionFt = value.toFloatOrNull() ?: maxCompressionFt
            "raxle.maxcompr" -> maxCompressionFt = ((maxCompressionFt + (value.toFloatOrNull() ?: maxCompressionFt)) * 0.5f)
            "faxle.rtire.cf" -> tireCorneringGrip = value.toFloatOrNull() ?: tireCorneringGrip
            "xm.final_drive" -> finalDriveRatio = value.toFloatOrNull() ?: finalDriveRatio
            "xm.axle_ratio" -> axleRatio = value.toFloatOrNull() ?: axleRatio
            "xm.xfrlowratio", "xm.lowxferratio" -> lowRangeRatio = value.toFloatOrNull() ?: lowRangeRatio
            "eng.maxhprpm" -> maxHpRpm = value.toFloatOrNull() ?: maxHpRpm
            "eng.maxtorquerpm" -> maxTorqueRpm = value.toFloatOrNull() ?: maxTorqueRpm
            "eng.redline" -> redlineRpm = value.toFloatOrNull() ?: redlineRpm
            "eng.upshift_rpm" -> upshiftRpm = value.toFloatOrNull() ?: upshiftRpm
            "eng.dnshift_rpm" -> downshiftRpm = value.toFloatOrNull() ?: downshiftRpm
            "truckmodelbasename" -> modelRef = value.takeIf { it.isNotEmpty() && !it.equals("NULL", ignoreCase = true) }
            "tiremodelbasename" -> tireRef = value.takeIf { it.isNotEmpty() && !it.equals("NULL", ignoreCase = true) }
            "axlemodelname" -> axleRef = value.takeIf { it.isNotEmpty() && !it.equals("NULL", ignoreCase = true) && !it.equals("NULL.BIN", ignoreCase = true) }
            "shocktexturename" -> shockTexRef = value.takeIf { it.isNotEmpty() && !it.equals("NULL.RAW", ignoreCase = true) }
            "bartexturename" -> barTexRef = value.takeIf { it.isNotEmpty() && !it.equals("NULL.RAW", ignoreCase = true) }
            "axlebaroffset" -> parseFloatTupleVec(value)?.let { axlebarOffset = it }
            "driveshaftpos" -> parseFloatTupleVec(value)?.let { driveshaftPos = it }
            "driverhead.initbpos" -> parseFloatTupleVec(value)?.let { driverHeadPos = it }
            "whipantenna.bpos" -> parseFloatTupleVec(value)?.let { whipAntennaPos = it }
            "frontsusptype" -> frontSuspType = SuspensionType.fromCode(value.toIntOrNull())
            "rearsusptype" -> rearSuspType = SuspensionType.fromCode(value.toIntOrNull())
            "frontsuspspringtype" -> frontSpringType = SpringType.fromCode(value.toIntOrNull())
            "rearsuspspringtype" -> rearSpringType = SpringType.fromCode(value.toIntOrNull())
            "xm.maxgear" -> maxGear = value.toIntOrNull() ?: maxGear
            "eng.torquetablecount" -> torqueTableCount = value.toIntOrNull() ?: torqueTableCount
            "eng.maxhp" -> hp = value.toFloatOrNull()
            "eng.maxtorque" -> torque = value.toFloatOrNull()
            "dry_weight" -> dryWeight = value.toFloatOrNull()
            "number of lights" -> numLights = value.toIntOrNull() ?: numLights
            "numstockparts" -> numStockParts = value.toIntOrNull() ?: 0
            "numcolors" -> numColors = value.toIntOrNull() ?: 1
            "faxle.rtire.static_bpos" -> parseFloatTupleVec(value)?.let { wheelMounts += TruckWheelMount("Front Right", it.x, it.y, it.z) }
            "faxle.ltire.static_bpos" -> parseFloatTupleVec(value)?.let { wheelMounts += TruckWheelMount("Front Left", it.x, it.y, it.z) }
            "raxle.rtire.static_bpos" -> parseFloatTupleVec(value)?.let { wheelMounts += TruckWheelMount("Rear Right", it.x, it.y, it.z) }
            "raxle.ltire.static_bpos" -> parseFloatTupleVec(value)?.let { wheelMounts += TruckWheelMount("Rear Left", it.x, it.y, it.z) }
            else -> {
              val match = LIGHT_FIELD_REGEX.matchEntire(lower)
              if (match != null) {
                val lightIdx = match.groupValues[1].toIntOrNull()
                val fieldDesc = match.groupValues[2]
                if (lightIdx != null) {
                  val builder = lightBuilders.getOrPut(lightIdx) { MutableLightBuilder(lightIdx) }
                  applyLightField(builder, fieldDesc, value)
                }
              }
            }
          }
          if (value.isNotEmpty()) {
            specs += key to value
          }
          i += 2
        }
      }
    }

    val resolvedTransferCase =
      xmTypeOverride ?: if (driveTypeCode == 0) TransferCaseType.TWO_WD else TransferCaseType.PART_TIME_4WD

    val parsedLights =
      lightBuilders.entries
        .sortedBy { it.key }
        .take(if (numLights > 0) numLights else Int.MAX_VALUE)
        .map { it.value.build() }

    return EvoTruckSpec(
      name = truckName,
      make = make,
      model = model,
      truckClass = truckClass,
      year = year,
      cost = cost,
      quickClass = quickClass,
      horsepower = hp,
      torque = torque,
      dryWeight = dryWeight,
      lengthFt = lengthFt,
      widthFt = widthFt,
      heightFt = heightFt,
      wheelbaseFt = wheelbaseFt,
      frontTrackFt = frontTrackFt,
      rearTrackFt = rearTrackFt,
      truckAccelerationRating = accelRating,
      truckTopSpeedHint = topSpeedHint,
      truckHandlingRating = handlingRating,
      driveTypeCode = driveTypeCode,
      transferCaseType = resolvedTransferCase,
      frontSlipDiffType = frontSlipDiffType,
      rearSlipDiffType = rearSlipDiffType,
      aspiration = aspiration,
      dragCoeff = dragCoeff,
      steeringScaler = steeringScaler,
      maxBrakeForcePct = maxBrakeForcePct,
      frontTorquePct = frontTorquePct,
      rearTorquePct = rearTorquePct,
      frontSpringRate = frontSpringRate,
      rearSpringRate = rearSpringRate,
      maxCompressionFt = maxCompressionFt,
      tireCorneringGrip = tireCorneringGrip,
      gearRatios = gearRatios,
      finalDriveRatio = finalDriveRatio,
      axleRatio = axleRatio,
      lowRangeRatio = lowRangeRatio,
      maxHpRpm = maxHpRpm,
      maxTorqueRpm = maxTorqueRpm,
      redlineRpm = redlineRpm,
      upshiftRpm = upshiftRpm,
      downshiftRpm = downshiftRpm,
      torqueTable = torqueTable,
      modelRef = modelRef,
      tireModelRef = tireRef,
      axleModelRef = axleRef,
      shockTextureRef = shockTexRef,
      barTextureRef = barTexRef,
      wheelMounts = wheelMounts,
      stockParts = stockParts,
      paintColors = paintColors,
      collisionPoints = collisionPoints,
      frontSuspType = frontSuspType,
      rearSuspType = rearSuspType,
      frontSuspSpringType = frontSpringType,
      rearSuspSpringType = rearSpringType,
      axlebarOffset = axlebarOffset,
      driveshaftPos = driveshaftPos,
      driverHeadPos = driverHeadPos,
      whipAntennaPos = whipAntennaPos,
      lights = parsedLights,
      specs = specs,
    )
  }

  private fun parseLegacySingleLineTrk(fileName: String, lines: List<String>): EvoTruckSpec {
    var truckName = fileName.substringBeforeLast('.')
    var hp: Float? = null
    var torque: Float? = null
    var dryWeight: Float? = null
    var redlineRpm = 5800f
    var finalDrive = 4.10f
    var springRate = 420f
    var suspTravelFt = 1.2f
    var driveTypeCode = 1
    var xmTypeOverride: TransferCaseType? = null
    var frontSlipDiffType = SlipDiffType.OPEN
    var rearSlipDiffType = SlipDiffType.OPEN
    var aspiration = EngineAspiration.NATURALLY_ASPIRATED
    var lowRangeRatio = 2.12f
    var gearRatios: List<Float> = emptyList()
    var modelRef: String? = null
    var tireRef: String? = null
    var frontSuspType = SuspensionType.INDEPENDENT
    var rearSuspType = SuspensionType.INDEPENDENT
    var frontSpringType = SpringType.COIL_OVER_SHOCK
    var rearSpringType = SpringType.COIL_OVER_SHOCK
    var driverHeadPos: Vec3? = null
    var whipAntennaPos: Vec3? = null
    val specs = mutableListOf<Pair<String, String>>()

    lines.forEach { line ->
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
      when (lower) {
        "truckname", "name", "vehicle_name" -> truckName = value
        "bodymodel", "model", "chassismodel", "truckmodelbasename" -> modelRef = value
        "tiremodel", "wheelmodel", "tiremodelbasename" -> tireRef = value
        "horsepower", "maxhp", "eng.maxhp" -> hp = value.toFloatOrNull() ?: hp
        "torqueftlbs", "torque", "maxtorque", "eng.maxtorque" -> torque = value.toFloatOrNull() ?: torque
        "dryweight", "dry_weight", "weight" -> dryWeight = value.toFloatOrNull() ?: dryWeight
        "redlinerpm", "redline", "eng.redline" -> redlineRpm = value.toFloatOrNull() ?: redlineRpm
        "finaldrive", "xm.final_drive" -> finalDrive = value.toFloatOrNull() ?: finalDrive
        "xm.lowxferratio", "xm.xfrlowratio", "lowxferratio", "lowrangeratio" ->
          lowRangeRatio = value.toFloatOrNull() ?: lowRangeRatio
        "springrate", "spring_rate" -> springRate = value.toFloatOrNull() ?: springRate
        "suspensiontravel" -> {
          val raw = value.toFloatOrNull()
          if (raw != null) suspTravelFt = if (raw > 4f) raw / 12f else raw
        }
        "drivetype", "drive_type" -> {
          driveTypeCode = value.toIntOrNull()
            ?: if (value.contains("2WD", ignoreCase = true) || value.contains("RWD", ignoreCase = true)) 0 else 1
        }
        "xm.type" -> xmTypeOverride = TransferCaseType.fromCode(value.toIntOrNull())
        "faxle.slipdifftype" -> frontSlipDiffType = SlipDiffType.fromCode(value.toIntOrNull())
        "raxle.slipdifftype" -> rearSlipDiffType = SlipDiffType.fromCode(value.toIntOrNull())
        "eng.aspiration" -> aspiration = EngineAspiration.fromCode(value.toIntOrNull())
        "gearratios", "gear_ratios" -> {
          val forward = parseFloatList(value)
          if (forward.isNotEmpty()) {
            // Normalize into TRI layout [P, R, N, 1, 2, ...]
            gearRatios = listOf(0f, -(forward.first() * 1.02f), 0f) + forward
          }
        }
        "frontsusptype" -> frontSuspType = SuspensionType.fromCode(value.toIntOrNull())
        "rearsusptype" -> rearSuspType = SuspensionType.fromCode(value.toIntOrNull())
        "frontsuspspringtype" -> frontSpringType = SpringType.fromCode(value.toIntOrNull())
        "rearsuspspringtype" -> rearSpringType = SpringType.fromCode(value.toIntOrNull())
        "driverhead.initbpos" -> parseFloatTupleVec(value)?.let { driverHeadPos = it }
        "whipantenna.bpos" -> parseFloatTupleVec(value)?.let { whipAntennaPos = it }
      }
      specs += key to value
    }

    val resolvedTransferCase =
      xmTypeOverride ?: if (driveTypeCode == 0) TransferCaseType.TWO_WD else TransferCaseType.PART_TIME_4WD

    return EvoTruckSpec(
      name = truckName,
      horsepower = hp,
      torque = torque,
      dryWeight = dryWeight,
      driveTypeCode = driveTypeCode,
      transferCaseType = resolvedTransferCase,
      frontSlipDiffType = frontSlipDiffType,
      rearSlipDiffType = rearSlipDiffType,
      aspiration = aspiration,
      gearRatios = gearRatios,
      finalDriveRatio = finalDrive,
      lowRangeRatio = lowRangeRatio,
      frontSpringRate = springRate,
      rearSpringRate = springRate,
      maxCompressionFt = suspTravelFt,
      redlineRpm = redlineRpm,
      upshiftRpm = (redlineRpm * 0.84f).coerceAtLeast(3200f),
      downshiftRpm = (redlineRpm * 0.36f).coerceAtLeast(1600f),
      modelRef = modelRef,
      tireModelRef = tireRef,
      frontSuspType = frontSuspType,
      rearSuspType = rearSuspType,
      frontSuspSpringType = frontSpringType,
      rearSuspSpringType = rearSpringType,
      driverHeadPos = driverHeadPos,
      whipAntennaPos = whipAntennaPos,
      specs = specs,
    )
  }

  private val LIGHT_FIELD_REGEX = Regex("^light\\s+(\\d+)\\s+(.+)$")

  private class MutableLightBuilder(val index: Int) {
    var type: Int = 0
    var pos: Vec3 = Vec3(0f, 0f, 0f)
    var bitmapRadiusFt: Float = 0f
    var headingRad: Float = 0f
    var pitchRad: Float = 0f
    var spinSpeedRadPerSec: Float = 0f
    var coneLengthFt: Float = 0f
    var coneBaseRadiusFt: Float = 0f
    var coneRimRadiusFt: Float = 0f
    var coneTextureName: String? = null
    var sourceBitmapName: String? = null
    var explicitTintRgb: Triple<Float, Float, Float>? = null
    var msOn: Int = 0
    var msOff: Int = 0

    fun build(): TruckLightDef {
      val rawSrc = sourceBitmapName?.trim()
      val isNullFallback =
        rawSrc.isNullOrBlank() ||
          rawSrc.equals("null", ignoreCase = true) ||
          rawSrc.equals("null.raw", ignoreCase = true)
      val resolvedSprite = if (isNullFallback) "flare.raw" else rawSrc!!
      return TruckLightDef(
        index = index,
        type = type,
        pos = pos,
        bitmapRadiusFt = bitmapRadiusFt,
        headingRad = headingRad,
        pitchRad = pitchRad,
        spinSpeedRadPerSec = spinSpeedRadPerSec,
        coneLengthFt = coneLengthFt,
        coneBaseRadiusFt = coneBaseRadiusFt,
        coneRimRadiusFt = coneRimRadiusFt,
        coneTextureName = coneTextureName,
        sourceBitmapName = rawSrc,
        resolvedSpriteTextureName = resolvedSprite,
        isNullSpriteFallback = isNullFallback,
        tintRgb = explicitTintRgb ?: TruckLightDef.defaultTintForType(type),
        msOn = msOn,
        msOff = msOff,
      )
    }
  }

  private fun applyLightField(
    builder: MutableLightBuilder,
    fieldDesc: String,
    value: String,
  ) {
    when {
      fieldDesc == "type" -> builder.type = value.toIntOrNull() ?: builder.type
      fieldDesc.contains("pos") -> {
        val nums = parseFloatList(value)
        if (nums.size >= 3) {
          builder.pos = Vec3(nums[0], nums[1], nums[2])
          if (nums.size >= 4) builder.bitmapRadiusFt = nums[3]
        }
      }
      fieldDesc.contains("heading") -> {
        val nums = parseFloatList(value)
        if (nums.isNotEmpty()) builder.headingRad = nums[0]
        if (nums.size >= 2) builder.pitchRad = nums[1]
        if (nums.size >= 3) builder.spinSpeedRadPerSec = nums[2]
      }
      fieldDesc.contains("cone") -> {
        val parts = value.split(',').map { it.trim() }
        parts.getOrNull(0)?.toFloatOrNull()?.let { builder.coneLengthFt = it }
        parts.getOrNull(1)?.toFloatOrNull()?.let { builder.coneBaseRadiusFt = it }
        parts.getOrNull(2)?.toFloatOrNull()?.let { builder.coneRimRadiusFt = it }
        parts.getOrNull(3)?.takeIf {
          it.isNotEmpty() && !it.equals("null", ignoreCase = true) && !it.equals("null.raw", ignoreCase = true)
        }?.let { builder.coneTextureName = it }
      }
      fieldDesc.contains("source") || fieldDesc.contains("bitmap") -> {
        builder.sourceBitmapName = value.trim()
      }
      fieldDesc.contains("color") || fieldDesc.contains("tint") -> {
        val nums = parseFloatList(value)
        if (nums.size >= 3) {
          val maxVal = maxOf(nums[0], nums[1], nums[2])
          val norm = if (maxVal > 1.001f) 255f else 1f
          builder.explicitTintRgb =
            Triple(
              (nums[0] / norm).coerceIn(0f, 1f),
              (nums[1] / norm).coerceIn(0f, 1f),
              (nums[2] / norm).coerceIn(0f, 1f),
            )
        }
      }
      fieldDesc.contains("ms on") -> {
        val nums = parseFloatList(value)
        if (nums.isNotEmpty()) builder.msOn = nums[0].toInt()
        if (nums.size >= 2) builder.msOff = nums[1].toInt()
      }
    }
  }

  private fun isFloatTuple(line: String, minCount: Int): Boolean {
    val parts = line.split(',').map { it.trim() }
    return parts.size >= minCount && parts.all { it.toFloatOrNull() != null }
  }

  private fun parseFloatList(line: String): List<Float> =
    line.split(',').mapNotNull { it.trim().toFloatOrNull() }

  private fun parseFloatTupleVec(line: String): Vec3? {
    val nums = parseFloatList(line)
    return if (nums.size >= 3) Vec3(nums[0], nums[1], nums[2]) else null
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
