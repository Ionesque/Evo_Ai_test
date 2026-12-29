package com.example.parser

import com.example.model.EngineAspiration
import com.example.model.EvoTruckSpec
import com.example.model.SlipDiffType
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TransferCaseType
import com.example.model.TruckLightDef
import com.example.model.TruckPaintColor
import com.example.model.TruckWheelMount
import com.example.model.Vec3

/**
 * Parses 4x4 Evolution Build 5 paired-line truck definition files (.TRK).
 */
object TrackAndTruckParser {

  fun parseTruckSpec(fileName: String, text: String): EvoTruckSpec {
    val lines =
      text
        .removePrefix("\uFEFF")
        .lineSequence()
        .map { it.substringBefore("//").substringBefore(";").trim() }
        .filter { it.isNotEmpty() }
        .toList()

    return parsePairedTrk(fileName, lines)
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
    var frontMaxCompressionFt = 1.25f
    var rearMaxCompressionFt = 1.25f
    var frontMaxAngleRad = 0.50f
    var rearMaxAngleRad = 0.50f
    var frontRightSpringArm = 5.0f
    var frontLeftSpringArm = -5.0f
    var rearRightSpringArm = 5.0f
    var rearLeftSpringArm = -5.0f
    var tireCorneringGrip = 1.75f
    var frontRightTireCF = 1.75f
    var frontLeftTireCF = 1.75f
    var rearRightTireCF = 1.75f
    var rearLeftTireCF = 1.75f
    var frontAxleBias = 1.0f
    var rearAxleBias = 1.0f
    var drivetrainPctLoss = 0.0f
    var engineFrictionCf = 0.0f
    var redlineTimer = 30.0f
    var fuelWeightLbs = 0.0f
    var finalDriveRatio = 4.10f
    var axleRatio = 1.0f
    var lowRangeRatio = 2.12f
    var maxHpRpm = 4800f
    var maxTorqueRpm = 2800f
    var redlineRpm = 5600f
    var upshiftRpm = 4600f
    var downshiftRpm = 2000f
    val gearRatios = mutableListOf<Float>()
    val gearInertias = mutableListOf<Float>()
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
    var ixx = 2500f
    var iyy = 2500f
    var izz = 3750f
    var refAreaSide = 125f
    var refAreaPlanform = 150f
    var refAreaFrontal = 75f
    var liftCoeffCL = 1.5f
    var sideForceCoeffCY = 5.0f
    var clp = -0.2f
    var cmq = -0.2f
    var cnr = -0.4f
    var cgModifier = Vec3(0f, 0f, 0f)
    var brakeBalance = 0.5f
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
          val vals = lines.subList((i + 1).coerceAtMost(lines.size), (i + 1 + maxGear).coerceAtMost(lines.size))
          gearInertias.clear()
          vals.mapNotNullTo(gearInertias) { it.toFloatOrNull() }
          i += 1 + vals.size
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
            "faxle.maxcompr" -> {
              frontMaxCompressionFt = value.toFloatOrNull() ?: frontMaxCompressionFt
              maxCompressionFt = frontMaxCompressionFt
            }
            "raxle.maxcompr" -> {
              rearMaxCompressionFt = value.toFloatOrNull() ?: rearMaxCompressionFt
              maxCompressionFt = (frontMaxCompressionFt + rearMaxCompressionFt) * 0.5f
            }
            "faxle.maxangle" -> frontMaxAngleRad = value.toFloatOrNull() ?: frontMaxAngleRad
            "raxle.maxangle" -> rearMaxAngleRad = value.toFloatOrNull() ?: rearMaxAngleRad
            "faxle.rtire.spring_arm" -> frontRightSpringArm = value.toFloatOrNull() ?: frontRightSpringArm
            "faxle.ltire.spring_arm" -> frontLeftSpringArm = value.toFloatOrNull() ?: frontLeftSpringArm
            "raxle.rtire.spring_arm" -> rearRightSpringArm = value.toFloatOrNull() ?: rearRightSpringArm
            "raxle.ltire.spring_arm" -> rearLeftSpringArm = value.toFloatOrNull() ?: rearLeftSpringArm
            "faxle.rtire.cf" -> {
              val v = value.toFloatOrNull() ?: frontRightTireCF
              frontRightTireCF = v
              tireCorneringGrip = v
            }
            "faxle.ltire.cf" -> frontLeftTireCF = value.toFloatOrNull() ?: frontLeftTireCF
            "raxle.rtire.cf" -> rearRightTireCF = value.toFloatOrNull() ?: rearRightTireCF
            "raxle.ltire.cf" -> rearLeftTireCF = value.toFloatOrNull() ?: rearLeftTireCF
            "faxle.axlebias" -> frontAxleBias = value.toFloatOrNull() ?: frontAxleBias
            "raxle.axlebias" -> rearAxleBias = value.toFloatOrNull() ?: rearAxleBias
            "xm.pct_loss" -> drivetrainPctLoss = value.toFloatOrNull() ?: drivetrainPctLoss
            "xm.final_drive" -> finalDriveRatio = value.toFloatOrNull() ?: finalDriveRatio
            "xm.axle_ratio" -> axleRatio = value.toFloatOrNull() ?: axleRatio
            "xm.xfrlowratio", "xm.lowxferratio" -> lowRangeRatio = value.toFloatOrNull() ?: lowRangeRatio
            "eng.maxhprpm" -> maxHpRpm = value.toFloatOrNull() ?: maxHpRpm
            "eng.maxtorquerpm" -> maxTorqueRpm = value.toFloatOrNull() ?: maxTorqueRpm
            "eng.redline" -> redlineRpm = value.toFloatOrNull() ?: redlineRpm
            "eng.redlinetimer" -> redlineTimer = value.toFloatOrNull() ?: redlineTimer
            "eng.friction_cf" -> engineFrictionCf = value.toFloatOrNull() ?: engineFrictionCf
            "fuel.weight" -> fuelWeightLbs = value.toFloatOrNull() ?: fuelWeightLbs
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
            "ixx,iyy,izz" -> {
              val nums = parseFloatList(value)
              if (nums.size >= 3) {
                ixx = nums[0]
                iyy = nums[1]
                izz = nums[2]
              }
            }
            "refarea" -> {
              val nums = parseFloatList(value)
              if (nums.size >= 3) {
                refAreaSide = nums[0]
                refAreaPlanform = nums[1]
                refAreaFrontal = nums[2]
              }
            }
            "cl" -> liftCoeffCL = value.toFloatOrNull() ?: liftCoeffCL
            "cy" -> sideForceCoeffCY = value.toFloatOrNull() ?: sideForceCoeffCY
            "clp,cmq,cnr" -> {
              val nums = parseFloatList(value)
              if (nums.size >= 3) {
                clp = nums[0]
                cmq = nums[1]
                cnr = nums[2]
              }
            }
            "cgmodifier" -> {
              val nums = parseFloatList(value)
              if (nums.size >= 3) {
                cgModifier = Vec3(nums[0], nums[1], nums[2])
              } else if (nums.size == 1) {
                cgModifier = Vec3(0f, nums[0], 0f)
              }
            }
            "brakebalance" -> brakeBalance = value.toFloatOrNull() ?: brakeBalance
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
      frontMaxCompressionFt = frontMaxCompressionFt,
      rearMaxCompressionFt = rearMaxCompressionFt,
      frontMaxAngleRad = frontMaxAngleRad,
      rearMaxAngleRad = rearMaxAngleRad,
      frontRightSpringArm = frontRightSpringArm,
      frontLeftSpringArm = frontLeftSpringArm,
      rearRightSpringArm = rearRightSpringArm,
      rearLeftSpringArm = rearLeftSpringArm,
      tireCorneringGrip = tireCorneringGrip,
      frontRightTireCF = frontRightTireCF,
      frontLeftTireCF = frontLeftTireCF,
      rearRightTireCF = rearRightTireCF,
      rearLeftTireCF = rearLeftTireCF,
      frontAxleBias = frontAxleBias,
      rearAxleBias = rearAxleBias,
      drivetrainPctLoss = drivetrainPctLoss,
      engineFrictionCf = engineFrictionCf,
      redlineTimer = redlineTimer,
      fuelWeightLbs = fuelWeightLbs,
      gearRatios = gearRatios,
      gearInertias = gearInertias,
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
      ixx = ixx,
      iyy = iyy,
      izz = izz,
      refAreaSideSqFt = refAreaSide,
      refAreaPlanformSqFt = refAreaPlanform,
      refAreaFrontalSqFt = refAreaFrontal,
      liftCoeffCL = liftCoeffCL,
      sideForceCoeffCY = sideForceCoeffCY,
      clp = clp,
      cmq = cmq,
      cnr = cnr,
      cgModifier = cgModifier,
      brakeBalance = brakeBalance,
      axlebarOffset = axlebarOffset,
      driveshaftPos = driveshaftPos,
      driverHeadPos = driverHeadPos,
      whipAntennaPos = whipAntennaPos,
      lights = parsedLights,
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
}
