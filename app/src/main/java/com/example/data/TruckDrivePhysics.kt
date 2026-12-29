package com.example.data

import com.example.model.EngineAspiration
import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.SlipDiffType
import com.example.model.SuspensionType
import com.example.model.TerrainSurfaceMode
import com.example.model.TrackCollisionBox
import com.example.model.TrackTerrainData
import com.example.model.TransferCaseType
import com.example.model.Vec3
import com.example.model.WeatherType
import com.example.render.EndlessTerrainBuilder
import com.example.render.TerrainSplineProcessor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class TruckPhysicsProfile(
  val truckName: String,
  val horsepower: Float,
  val maxTorqueFtLbs: Float,
  val dryWeightLbs: Float,
  val wheelbaseFt: Float,
  val trackWidthFt: Float,
  val tireRadiusFt: Float,
  val isFourWheelDrive: Boolean,
  val driveTypeLabel: String,
  val dragCoeff: Float,
  val steeringScaler: Float,
  val maxBrakeForcePct: Float,
  val tireCorneringGrip: Float,
  val springRateAvg: Float,
  val maxCompressionFt: Float,
  val frontMaxCompressionFt: Float = 1.25f,
  val rearMaxCompressionFt: Float = 1.25f,
  val frontMaxAngleRad: Float = 0.50f,
  val rearMaxAngleRad: Float = 0.50f,
  val frontRightSpringArm: Float = 5.0f,
  val frontLeftSpringArm: Float = -5.0f,
  val rearRightSpringArm: Float = 5.0f,
  val rearLeftSpringArm: Float = -5.0f,
  val frontRightTireCF: Float = 1.75f,
  val frontLeftTireCF: Float = 1.75f,
  val rearRightTireCF: Float = 1.75f,
  val rearLeftTireCF: Float = 1.75f,
  val frontAxleBias: Float = 1.0f,
  val rearAxleBias: Float = 1.0f,
  val drivetrainPctLoss: Float = 0.0f,
  val engineFrictionCf: Float = 0.0f,
  val redlineTimer: Float = 30.0f,
  val fuelWeightLbs: Float = 0.0f,
  val tireWidthFt: Float = SimVehicleDefaults.TIRE_WIDTH_FT,
  val brakeBalance: Float = SimVehicleDefaults.BRAKE_BALANCE,
  val collisionPoints: List<Vec3> = emptyList(),
  val frontSuspType: SuspensionType = SuspensionType.INDEPENDENT,
  val rearSuspType: SuspensionType = SuspensionType.LIVE_AXLE,
  val reverseGearRatio: Float,
  val forwardGearRatios: List<Float>,
  val gearInertias: List<Float> = emptyList(),
  val effectiveFinalDrive: Float,
  val lowRangeMultiplier: Float,
  val redlineRpm: Float,
  val upshiftRpm: Float,
  val downshiftRpm: Float,
  val torqueTable: List<Float>,
  val estimatedTopMph: Float,
  val powerToWeightHpPerTon: Float,
  val transferCaseType: TransferCaseType = TransferCaseType.PART_TIME_4WD,
  val frontSlipDiffType: SlipDiffType = SlipDiffType.OPEN,
  val rearSlipDiffType: SlipDiffType = SlipDiffType.OPEN,
  val aspiration: EngineAspiration = EngineAspiration.NATURALLY_ASPIRATED,
  val hasLowRange: Boolean = true,
  // 6-DOF rigid-body parameters from VEHICLE.CPP / .TRK
  val frontSpringRate: Float = SimVehicleDefaults.DRY_WEIGHT_LBS * 0.35f,
  val rearSpringRate: Float = SimVehicleDefaults.DRY_WEIGHT_LBS * 0.37f,
  val frontDampingCf: Float = SimVehicleDefaults.dampingCoeffForSpringRate(1050f),
  val rearDampingCf: Float = SimVehicleDefaults.dampingCoeffForSpringRate(1120f),
  val frontAxleWeightLbs: Float = SimVehicleDefaults.FRONT_AXLE_WEIGHT_LBS,
  val rearAxleWeightLbs: Float = SimVehicleDefaults.REAR_AXLE_WEIGHT_LBS,
  val frontTorquePct: Float = 0.45f,
  val rearTorquePct: Float = 0.55f,
  val ixx: Float = SimVehicleDefaults.IXX,
  val iyy: Float = SimVehicleDefaults.IYY,
  val izz: Float = SimVehicleDefaults.IZZ,
  val frontAxleStaticYFt: Float = -0.70f,
  val rearAxleStaticYFt: Float = -0.70f,
  val cgOffsetXFt: Float = 0f,
  val cgOffsetYFt: Float = SimVehicleDefaults.CG_OFFSET_Y_FT,
  val cgOffsetZFt: Float = 0f,
  val refAreaSideSqFt: Float = SimVehicleDefaults.REF_AREA_SIDE_SQFT,
  val refAreaPlanformSqFt: Float = SimVehicleDefaults.REF_AREA_PLANFORM_SQFT,
  val refAreaFrontalSqFt: Float = SimVehicleDefaults.REF_AREA_FRONTAL_SQFT,
  val cl: Float = SimVehicleDefaults.CL,
  val cy: Float = SimVehicleDefaults.CY,
  val clp: Float = SimVehicleDefaults.CLP,
  val cmq: Float = SimVehicleDefaults.CMQ,
  val cnr: Float = SimVehicleDefaults.CNR,
) {
  companion object {
    private val DEFAULT_FORWARD_GEARS = listOf(3.58f, 2.08f, 1.36f, 1.00f, 0.81f)
    private const val EVO_DEFAULT_AXLE_Y_FT = -0.70f
    private const val EVO_DEFAULT_TIRE_RADIUS_FT = 1.375f
    private val TIRE_INCH_REGEX = Regex("(?:^|\\D)(2\\d|3\\d|4[0-6])(?:Tire|x\\d)", RegexOption.IGNORE_CASE)

    private fun parseTireRadiusFromPartName(name: String): Float? {
      val m = TIRE_INCH_REGEX.find(name) ?: return null
      val diaIn = m.groupValues[1].toFloatOrNull() ?: return null
      return (diaIn / 24.0f).takeIf { it in 0.9f..2.2f }
    }

    fun fromSpec(
      spec: EvoTruckSpec?,
      assembly: TruckAssemblyResult? = null,
    ): TruckPhysicsProfile {
      if (spec == null) {
        return fromSpec(
          EvoTruckSpec(
            name = "Default 4x4",
            horsepower = 220f,
            torque = 265f,
            dryWeight = 3400f,
            modelRef = null,
            tireModelRef = null,
            specs = emptyList(),
          ),
          assembly = null,
        )
      }

      val hp = (spec.horsepower ?: 220f).coerceIn(60f, 1400f)
      val torque = (spec.torque ?: (hp * 1.18f)).coerceIn(80f, 1600f)
      val weight = (spec.dryWeight ?: 3500f).coerceIn(1200f, 12000f)
      val wheelbase = spec.wheelbaseFt.coerceIn(5.0f, 18.0f)
      val trackW = ((spec.frontTrackFt + spec.rearTrackFt) * 0.5f).coerceIn(3.5f, 10.0f)

      val modelTireRadius =
        assembly?.resolvedTireRadiusFt
          ?: assembly?.model?.subMeshes
            ?.firstOrNull {
              (it.name.contains("tire", ignoreCase = true) ||
                it.name.contains("Front Right", ignoreCase = true) ||
                it.name.contains("Rear Right", ignoreCase = true)) &&
                it.vertices.isNotEmpty()
            }
            ?.let { tireMesh ->
              var minY = Float.POSITIVE_INFINITY
              var maxY = Float.NEGATIVE_INFINITY
              var minZ = Float.POSITIVE_INFINITY
              var maxZ = Float.NEGATIVE_INFINITY
              for (v in tireMesh.vertices) {
                if (v.y < minY) minY = v.y
                if (v.y > maxY) maxY = v.y
                if (v.z < minZ) minZ = v.z
                if (v.z > maxZ) maxZ = v.z
              }
              val dia = max(maxY - minY, maxZ - minZ)
              if (dia in 1.2f..7.5f) dia * 0.5f else null
            }
      val partTireRadius =
        assembly?.partsResolution?.activeTireModelOverride?.let { parseTireRadiusFromPartName(it) }
          ?: spec.stockParts.firstNotNullOfOrNull { parseTireRadiusFromPartName(it) }
      val tireRadius =
        (modelTireRadius ?: partTireRadius ?: EVO_DEFAULT_TIRE_RADIUS_FT).coerceIn(0.8f, 3.8f)

      val negGear = spec.gearRatios.firstOrNull { it < -0.1f }?.let { abs(it) }
      val revRatio = (negGear ?: 3.55f).coerceIn(1.5f, 8.0f)
      val posGears = spec.gearRatios.filter { it > 0.1f }
      val forwardGears =
        if (posGears.isNotEmpty()) posGears.sortedDescending() else DEFAULT_FORWARD_GEARS

      val finalDrive = (spec.finalDriveRatio * spec.axleRatio).coerceIn(1.8f, 8.5f)
      val hasLowRange = spec.lowRangeRatio > 1.05f
      val lowRange = if (hasLowRange) spec.lowRangeRatio.coerceIn(1.25f, 4.0f) else 1.0f
      val redline = spec.redlineRpm.coerceIn(3500f, 9500f)
      val upshift = spec.upshiftRpm.coerceIn(1800f, redline * 0.98f)
      val downshift = spec.downshiftRpm.coerceIn(900f, upshift * 0.85f)
      val is4wd = spec.transferCaseType.supportsFourWheelDrive && spec.driveTypeCode != 0
      val driveLabel =
        when (spec.transferCaseType) {
          TransferCaseType.TWO_WD -> "2WD"
          TransferCaseType.AWD_LSD -> "AWD"
          TransferCaseType.FULL_TIME_4WD -> "FT 4WD"
          TransferCaseType.PART_TIME_4WD -> if (is4wd) "4WD" else "2WD"
        }
      val cd = spec.dragCoeff.coerceIn(0.15f, 1.2f)
      val steerScaler = spec.steeringScaler.coerceIn(0.18f, 1.2f)
      val brakePct = spec.maxBrakeForcePct.coerceIn(0.35f, 2.0f)
      val grip = spec.tireCorneringGrip.coerceIn(0.6f, 3.8f)
      val springAvg = ((spec.frontSpringRate + spec.rearSpringRate) * 0.5f).coerceIn(250f, 3500f)
      val maxComp = spec.maxCompressionFt.coerceIn(0.35f, 3.0f)
      val fMaxComp = spec.frontMaxCompressionFt.coerceIn(0.35f, 3.0f)
      val rMaxComp = spec.rearMaxCompressionFt.coerceIn(0.35f, 3.0f)
      val fMaxAngle = spec.frontMaxAngleRad.coerceIn(0.05f, 1.25f)
      val rMaxAngle = spec.rearMaxAngleRad.coerceIn(0.05f, 1.25f)
      val fSusp = assembly?.activeFrontSuspType ?: spec.frontSuspType
      val rSusp = assembly?.activeRearSuspType ?: spec.rearSuspType

      // Estimate aerodynamic & gearing top speed in MPH
      val topGearRatio = (forwardGears.lastOrNull() ?: 0.81f) * finalDrive
      val wheelCircumferenceFt = (2.0 * PI * tireRadius).toFloat()
      val gearTopMph =
        ((redline / topGearRatio) * wheelCircumferenceFt * 60f) / 5280f
      val aeroTopMph = (42f * kotlin.math.cbrt((hp / cd).toDouble()).toFloat()).coerceIn(65f, 175f)
      val estTopMph = min(gearTopMph * 1.05f, aeroTopMph).coerceIn(55f, 165f)

      val fSpring = spec.frontSpringRate.coerceIn(250f, 3500f)
      val rSpring = spec.rearSpringRate.coerceIn(250f, 3500f)
      val weightScale = (weight / SimVehicleDefaults.DRY_WEIGHT_LBS).coerceIn(0.6f, 2.5f)
      val fDamp = SimVehicleDefaults.dampingCoeffForSpringRate(fSpring)
      val rDamp = SimVehicleDefaults.dampingCoeffForSpringRate(rSpring)
      val fTorqSum = (spec.frontTorquePct + spec.rearTorquePct).coerceAtLeast(0.01f)
      val fTorqPct = (spec.frontTorquePct / fTorqSum).coerceIn(0f, 1f)
      val rTorqPct = 1f - fTorqPct

      val frontMounts = spec.wheelMounts.filter { it.label.contains("Front", ignoreCase = true) }
      val rearMounts = spec.wheelMounts.filter { it.label.contains("Rear", ignoreCase = true) }
      val frontAxleStaticY =
        (frontMounts.takeIf { it.isNotEmpty() }?.map { it.y }?.average()?.toFloat() ?: EVO_DEFAULT_AXLE_Y_FT)
          .coerceIn(-4.2f, 0.2f)
      val rearAxleStaticY =
        (rearMounts.takeIf { it.isNotEmpty() }?.map { it.y }?.average()?.toFloat() ?: EVO_DEFAULT_AXLE_Y_FT)
          .coerceIn(-4.2f, 0.2f)
      val avgAxleStaticY = 0.5f * (frontAxleStaticY + rearAxleStaticY)
      val fuelWt = spec.fuelWeightLbs.coerceAtLeast(0f)
      val totalEstWeight = weight + fuelWt + SimVehicleDefaults.FRONT_AXLE_WEIGHT_LBS + SimVehicleDefaults.REAR_AXLE_WEIGHT_LBS
      val avgStaticSag =
        ((totalEstWeight * 0.25f) / (0.5f * (fSpring + rSpring))).coerceIn(0.25f, min(fMaxComp, rMaxComp))
      // VEHICLE.CPP::setSprings() line 1461: cgoffset.y = faxle.rtire.static_bpos.y + compression + cgModifier.y + 0.25f
      val resolvedCgOffsetY =
        (avgAxleStaticY + avgStaticSag + spec.cgModifier.y + 0.25f).coerceIn(avgAxleStaticY + 0.15f, 2.5f)

      return TruckPhysicsProfile(
        truckName = spec.name.ifBlank { "Truck" },
        horsepower = hp,
        maxTorqueFtLbs = torque,
        dryWeightLbs = weight,
        wheelbaseFt = wheelbase,
        trackWidthFt = trackW,
        tireRadiusFt = tireRadius,
        isFourWheelDrive = is4wd,
        driveTypeLabel = driveLabel,
        dragCoeff = cd,
        steeringScaler = steerScaler,
        maxBrakeForcePct = brakePct,
        tireCorneringGrip = grip,
        springRateAvg = springAvg,
        maxCompressionFt = maxComp,
        frontMaxCompressionFt = fMaxComp,
        rearMaxCompressionFt = rMaxComp,
        frontMaxAngleRad = fMaxAngle,
        rearMaxAngleRad = rMaxAngle,
        frontRightSpringArm = spec.frontRightSpringArm,
        frontLeftSpringArm = spec.frontLeftSpringArm,
        rearRightSpringArm = spec.rearRightSpringArm,
        rearLeftSpringArm = spec.rearLeftSpringArm,
        frontRightTireCF = spec.frontRightTireCF.coerceIn(0.4f, 4.0f),
        frontLeftTireCF = spec.frontLeftTireCF.coerceIn(0.4f, 4.0f),
        rearRightTireCF = spec.rearRightTireCF.coerceIn(0.4f, 4.0f),
        rearLeftTireCF = spec.rearLeftTireCF.coerceIn(0.4f, 4.0f),
        frontAxleBias = spec.frontAxleBias.coerceIn(0.25f, 2.5f),
        rearAxleBias = spec.rearAxleBias.coerceIn(0.25f, 2.5f),
        drivetrainPctLoss = spec.drivetrainPctLoss.coerceIn(0f, 0.85f),
        engineFrictionCf = spec.engineFrictionCf.coerceAtLeast(0f),
        redlineTimer = spec.redlineTimer.coerceAtLeast(0f),
        fuelWeightLbs = fuelWt,
        brakeBalance = spec.brakeBalance.coerceIn(0f, 1f),
        collisionPoints = spec.collisionPoints,
        frontSuspType = fSusp,
        rearSuspType = rSusp,
        reverseGearRatio = revRatio,
        forwardGearRatios = forwardGears,
        gearInertias = spec.gearInertias,
        effectiveFinalDrive = finalDrive,
        lowRangeMultiplier = lowRange,
        redlineRpm = redline,
        upshiftRpm = upshift,
        downshiftRpm = downshift,
        torqueTable = spec.torqueTable,
        estimatedTopMph = estTopMph,
        powerToWeightHpPerTon = hp / (weight / 2000f),
        transferCaseType = spec.transferCaseType,
        frontSlipDiffType = spec.frontSlipDiffType,
        rearSlipDiffType = spec.rearSlipDiffType,
        aspiration = spec.aspiration,
        hasLowRange = hasLowRange,
        frontSpringRate = fSpring,
        rearSpringRate = rSpring,
        frontDampingCf = fDamp,
        rearDampingCf = rDamp,
        frontAxleWeightLbs = SimVehicleDefaults.FRONT_AXLE_WEIGHT_LBS,
        rearAxleWeightLbs = SimVehicleDefaults.REAR_AXLE_WEIGHT_LBS,
        frontTorquePct = fTorqPct,
        rearTorquePct = rTorqPct,
        ixx = if (spec.ixx > 100f) spec.ixx else SimVehicleDefaults.IXX * weightScale,
        iyy = if (spec.iyy > 100f) spec.iyy else SimVehicleDefaults.IYY * weightScale,
        izz = if (spec.izz > 100f) spec.izz else SimVehicleDefaults.IZZ * weightScale,
        frontAxleStaticYFt = frontAxleStaticY,
        rearAxleStaticYFt = rearAxleStaticY,
        cgOffsetXFt = spec.cgModifier.x,
        cgOffsetYFt = resolvedCgOffsetY,
        cgOffsetZFt = spec.cgModifier.z,
        refAreaSideSqFt = spec.refAreaSideSqFt.coerceIn(30f, 400f),
        refAreaPlanformSqFt = spec.refAreaPlanformSqFt.coerceIn(40f, 500f),
        refAreaFrontalSqFt = spec.refAreaFrontalSqFt.coerceIn(20f, 250f),
        cl = spec.liftCoeffCL.coerceIn(0.01f, 5.0f),
        cy = spec.sideForceCoeffCY.coerceIn(0.5f, 15.0f),
        clp = spec.clp.coerceIn(-2.0f, -0.05f),
        cmq = spec.cmq.coerceIn(-2.0f, -0.05f),
        cnr = spec.cnr.coerceIn(-2.0f, -0.05f),
      )
    }
  }

  fun sampleEngineTorque(rpm: Float): Float {
    val baseTorque =
      if (torqueTable.isEmpty()) {
        // Smooth torque curve peaking near 60% redline
        val norm = (rpm / redlineRpm).coerceIn(0.15f, 1.0f)
        val factor = 0.72f + 0.28f * sin(norm * PI).toFloat()
        maxTorqueFtLbs * factor
      } else {
        val normIdx = ((rpm / redlineRpm).coerceIn(0f, 1f)) * (torqueTable.size - 1)
        val i0 = normIdx.toInt().coerceIn(0, torqueTable.size - 1)
        val i1 = (i0 + 1).coerceIn(0, torqueTable.size - 1)
        val frac = normIdx - i0
        val raw = torqueTable[i0] + (torqueTable[i1] - torqueTable[i0]) * frac
        if (raw > 10f) raw else maxTorqueFtLbs
      }
    // VEHICLE.H / VEHICLE.CPP: global TORQUE_BOOST = 1.5x applied when loading torque curve
    return baseTorque * SimVehicleDefaults.TORQUE_BOOST
  }
}

data class TruckDriveInput(
  val throttle: Float = 0f,
  val brakeReverse: Float = 0f,
  val steer: Float = 0f,
)

data class TruckDriveState(
  val tileX: Float = 128f,
  val tileZ: Float = 128f,
  val headingDeg: Float = 0f,
  val speedFtPerSec: Float = 0f,
  val mph: Float = 0f,
  val rpm: Float = SimTireModel.IDLE_RPM,
  val gearIndex: Int = 1, // -1 = Reverse, 1..N = Forward gears
  val lowRange: Boolean = false,
  val pitchDeg: Float = 0f,
  val rollDeg: Float = 0f,
  val slopeDeg: Float = 0f,
  val verticalPosFt: Float = 0f,
  val verticalVelFtPerSec: Float = 0f,
  val isAirborne: Boolean = false,
  val isColliding: Boolean = false,
  val wheelSteerDeg: Float = 0f,
  val wheelSpinDeg: Float = 0f,
  val wheelOffsetFlModel: Float = 0f,
  val wheelOffsetFrModel: Float = 0f,
  val wheelOffsetRlModel: Float = 0f,
  val wheelOffsetRrModel: Float = 0f,
  val frontAxleHeaveModel: Float = 0f,
  val frontAxleRollDeg: Float = 0f,
  val rearAxleHeaveModel: Float = 0f,
  val rearAxleRollDeg: Float = 0f,
  val isBraking: Boolean = false,
  val bodyVelX: Float = 0f,
  val bodyVelY: Float = 0f,
  val bodyVelZ: Float = 0f,
  val bodyAccX: Float = 0f,
  val bodyAccY: Float = 0f,
  val bodyAccZ: Float = 0f,
  val turboBoost: Float = 0f,
  val onGroundFL: Boolean = true,
  val onGroundFR: Boolean = true,
  val onGroundRL: Boolean = true,
  val onGroundRR: Boolean = true,
  val compFL: Float = 0f,
  val compFR: Float = 0f,
  val compRL: Float = 0f,
  val compRR: Float = 0f,
  val groundType: Int = GroundTypes.GROUND_DIRT,
  val groundActions: Int = GroundTypes.CAN_THROW_DIRT or GroundTypes.CAN_LEAVE_TRACKS,
  val antenna: SimAntennaState = SimAntennaState(),
  val driverHead: SimDriverHeadState = SimDriverHeadState(),
  val frontSlipRatio: Float = 0f,
  val rearSlipRatio: Float = 0f,
  val leftTorquePct: Float = 0.5f,
  val rightTorquePct: Float = 0.5f,
  val accumulatedDtSec: Float = 0f,
  val rigidBody: SimVehicleRigidBody.RigidBodyState? = null,
  val overlay: SimOverlayState = SimOverlayState(),
) {
  val gearLabel: String
    get() =
      when {
        gearIndex < 0 -> "R"
        gearIndex == 0 -> "N"
        else -> gearIndex.toString()
      }

  val yOffsetWorld: Float
    get() = verticalPosFt * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
}

data class TruckLightingState(
  val tailLightIntensity: Float = 0f,
  val headlightIntensity: Float = 0f,
  val fogLightIntensity: Float = 0f,
  val headlightTintRgb: Triple<Float, Float, Float> = YELLOW_HEADLIGHT_TINT,
  val fogLightTintRgb: Triple<Float, Float, Float> = FOG_LIGHT_TINT,
  val isBlueishHeadlightTint: Boolean = false,
) {
  companion object {
    // Exact ENVLGT.CPP RGB light colors (lines 865–872)
    val YELLOW_HEADLIGHT_TINT = Triple(1.0f, 192f / 255f, 180f / 255f)
    val BLUE_HEADLIGHT_TINT = Triple(192f / 255f, 192f / 255f, 1.0f)
    val FOG_LIGHT_TINT = Triple(1.0f, 1.0f, 1.0f)
  }
}

object TruckDrivePhysics {

  private const val GRAVITY_FT_S2 = SimMath.GRAVITY_FT_S2
  private const val FT_PER_SEC_TO_MPH = 0.681818f
  private const val IDLE_RPM = SimTireModel.IDLE_RPM
  private const val MAX_LIVE_AXLE_ROLL_DEG = 22f

  private fun SlipDiffType.toSimCode(): Int =
    when (this) {
      SlipDiffType.OPEN -> 1
      SlipDiffType.LIMITED_SLIP -> 2
      SlipDiffType.SPOOL,
      SlipDiffType.SELECTABLE,
      SlipDiffType.BRAKE_TRACTION_CONTROL -> 0
    }

  /**
   * Rearward red cone and LightBL/LightBR additive illumination intensity:
   * - 1.0 (full brightness) whenever brakes are applied
   * - 0.5 (half brightness) when headlights are on and brakes are not applied
   * - 0.0 when both are off
   */
  fun computeTailLightIntensity(isBraking: Boolean, headlightsEnabled: Boolean): Float =
    when {
      isBraking -> 1.0f
      headlightsEnabled -> 0.5f
      else -> 0.0f
    }

  /**
   * Computes full exterior vehicle lighting state:
   * - LightHL / LightHR illuminate when headlights are on
   * - LightB1 / LightB2 / LightB3 / LightB4 illuminate with headlights only if FogLights is installed
   * - Headlights take on a blueish tint when DrivingLights is installed, otherwise yellowish tint
   */
  fun computeLightingState(
    isBraking: Boolean,
    headlightsEnabled: Boolean,
    fogLightsInstalled: Boolean,
    drivingLightsInstalled: Boolean,
  ): TruckLightingState =
    TruckLightingState(
      tailLightIntensity = computeTailLightIntensity(isBraking, headlightsEnabled),
      headlightIntensity = if (headlightsEnabled) 1.0f else 0.0f,
      fogLightIntensity = if (headlightsEnabled && fogLightsInstalled) 1.0f else 0.0f,
      headlightTintRgb =
        if (drivingLightsInstalled) {
          TruckLightingState.BLUE_HEADLIGHT_TINT
        } else {
          TruckLightingState.YELLOW_HEADLIGHT_TINT
        },
      fogLightTintRgb = TruckLightingState.FOG_LIGHT_TINT,
      isBlueishHeadlightTint = drivingLightsInstalled,
    )

  fun effectiveGroundHeightFt(
    terrain: TrackTerrainData,
    track: EvoTrackData?,
    tileX: Float,
    tileZ: Float,
    weather: WeatherType = WeatherType.CLEAR,
    surfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    sitVersion: Int = 3,
    scratch25: IntArray = IntArray(25),
  ): Float {
    val hTerrain = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, tileX, tileZ, surfaceMode, sitVersion, scratch25)
    val waterH = track?.waterHeightFt
    return if (weather == WeatherType.SNOW && waterH != null && track.hasActiveWaterPlane) {
      max(hTerrain, waterH)
    } else {
      hTerrain
    }
  }

  fun isDrivingOnFrozenWater(
    terrain: TrackTerrainData,
    track: EvoTrackData?,
    tileX: Float,
    tileZ: Float,
    weather: WeatherType,
    surfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    sitVersion: Int = 3,
    scratch25: IntArray = IntArray(25),
  ): Boolean {
    if (weather != WeatherType.SNOW || track == null || !track.hasActiveWaterPlane) return false
    val waterH = track.waterHeightFt ?: return false
    val hTerrain = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, tileX, tileZ, surfaceMode, sitVersion, scratch25)
    return hTerrain <= waterH + 0.08f
  }

  fun initialStateForTrack(
    track: EvoTrackData?,
    surfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    weather: WeatherType = WeatherType.CLEAR,
  ): TruckDriveState {
    val terrain = track?.terrainData ?: return TruckDriveState()
    val sitVer = track.sitVersion
    val initX =
      track.startWorldPos?.let { wrapTile(it.x / terrain.tileSizeFt, terrain.gridSize) }
        ?: (terrain.gridSize * 0.5f)
    val initZ =
      track.startWorldPos?.let { wrapTile(it.z / terrain.tileSizeFt, terrain.gridSize) }
        ?: (terrain.gridSize * 0.5f)
    val attitude = sampleGroundAttitude(terrain, track, initX, initZ, 0f, 8.7f, 5.0f, weather, surfaceMode, sitVer)
    val initialOverlay = SimRaceOverlayEngine.initialOverlayState(track, initX, initZ, 0f)
    return TruckDriveState(
      tileX = initX,
      tileZ = initZ,
      headingDeg = 0f,
      pitchDeg = attitude.pitchDeg,
      rollDeg = attitude.rollDeg,
      slopeDeg = attitude.slopeDeg,
      overlay = initialOverlay,
    )
  }

  fun step(
    state: TruckDriveState,
    input: TruckDriveInput,
    profile: TruckPhysicsProfile,
    track: EvoTrackData?,
    dtSec: Float,
    surfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    weather: WeatherType = WeatherType.CLEAR,
  ): TruckDriveState {
    val terrain = track?.terrainData ?: return state
    val incomingDt = dtSec.coerceIn(0f, SimVehicleRigidBody.MAX_FRAME_DT_SEC)
    var acc = state.accumulatedDtSec + incomingDt

    val throttle = input.throttle.coerceIn(0f, 1f)
    val brakeRev = input.brakeReverse.coerceIn(0f, 1f)
    val instantIsBraking =
      (brakeRev > 0.05f && state.speedFtPerSec > 2.5f) ||
        (throttle > 0.05f && state.speedFtPerSec < -2.5f) ||
        (brakeRev > 0.05f && throttle < 0.05f && state.speedFtPerSec > -1.0f)

    // Between 30 Hz physics ticks: preserve exact 30 FPS physics integration cadence while keeping
    // brake-light feedback and passive solid-box overlap checks immediately responsive.
    if (acc < SimVehicleRigidBody.FIXED_DT_SEC) {
      val boxes = track.collisionBoxes
      var collided = state.isColliding
      if (!collided && boxes.isNotEmpty() && incomingDt > 0f) {
        val collisionRadiusFt = (profile.widthFtOrDefault() * 0.48f).coerceIn(2.2f, 4.5f)
        val probe =
          resolveCollisionBoxes(
            tileX = state.tileX,
            tileZ = state.tileZ,
            terrain = terrain,
            track = track,
            boxes = boxes,
            radiusFt = collisionRadiusFt,
            weather = weather,
            surfaceMode = surfaceMode,
            sitVersion = track.sitVersion,
          )
        collided = probe.collided
      }
      return state.copy(
        accumulatedDtSec = acc,
        isBraking = instantIsBraking,
        isColliding = collided,
      )
    }

    var cur = state
    var stepsRun = 0
    val accumEpsSec = 1e-5f
    while (acc + accumEpsSec >= SimVehicleRigidBody.FIXED_DT_SEC && stepsRun < SimVehicleRigidBody.MAX_STEPS_PER_FRAME) {
      cur =
        stepSingle30Hz(
          state = cur,
          input = input,
          profile = profile,
          track = track,
          terrain = terrain,
          dt = SimVehicleRigidBody.FIXED_DT_SEC,
          surfaceMode = surfaceMode,
          weather = weather,
        )
      acc = max(0f, acc - SimVehicleRigidBody.FIXED_DT_SEC)
      stepsRun++
    }
    // Cap leftover accumulator after a large frame stall so simulation stays smooth and never spirals
    if (acc >= SimVehicleRigidBody.FIXED_DT_SEC) {
      acc = 0f
    }
    return cur.copy(accumulatedDtSec = acc)
  }

  private fun stepSingle30Hz(
    state: TruckDriveState,
    input: TruckDriveInput,
    profile: TruckPhysicsProfile,
    track: EvoTrackData,
    terrain: TrackTerrainData,
    dt: Float,
    surfaceMode: TerrainSurfaceMode,
    weather: WeatherType,
  ): TruckDriveState {
    val sitVer = track.sitVersion
    val scratch25 = IntArray(25)

    // Terrain sampler closure supplying exact subdivided height, SIM.C normal, and GroundTypes surface friction
    val frozenWater =
      if (weather == WeatherType.SNOW && track.hasActiveWaterPlane) track.waterHeightFt else null
    val sampleGround: (Float, Float) -> SimVehicleRigidBody.GroundSample = { sx, sz ->
      val nh =
        TerrainSplineProcessor.sampleNormalAndHeight(
          terrain = terrain,
          tileX = sx,
          tileZ = sz,
          requestedMode = surfaceMode,
          sitVersion = sitVer,
          scratch25 = scratch25,
          frozenWaterHeightFt = frozenWater,
        )
      val info =
        GroundTypes.inferGroundTypeForTile(
          track = track,
          tileX = wrapTile(sx, terrain.gridSize).toInt(),
          tileZ = wrapTile(sz, terrain.gridSize).toInt(),
          terrainHeightFt = nh.heightFt,
          weather = weather,
        )
      SimVehicleRigidBody.GroundSample(
        heightFt = nh.heightFt,
        // SIM.C +Z = North = -tileZ, so invert TerrainSplineProcessor.nz
        normalSim = SimVehicleRigidBody.Vec3f(nh.nx, nh.ny, -nh.nz),
        gripScale = info.gripScale,
        rollingDragScale = info.rollingDragScale,
        groundType = info.groundType,
        actionFlags = info.actionFlags,
      )
    }

    val preAttitude =
      sampleGroundAttitude(
        terrain = terrain,
        track = track,
        tileX = state.tileX,
        tileZ = state.tileZ,
        headingDeg = state.headingDeg,
        wheelbaseFt = profile.wheelbaseFt,
        trackWidthFt = profile.trackWidthFt,
        weather = weather,
        surfaceMode = surfaceMode,
        sitVersion = sitVer,
        scratch25 = scratch25,
      )
    val onFrozenWater =
      isDrivingOnFrozenWater(terrain, track, state.tileX, state.tileZ, weather, surfaceMode, sitVer, scratch25)

    // Ensure rigid-body state exists and reflects externally overridden speed/heading when initialized from tests
    val prevBody =
      SimVehicleRigidBody.syncFromExternalState(
        existing = state.rigidBody,
        profile = profile,
        groundCenterFt = preAttitude.centerHeightFt,
        headingDeg = state.headingDeg,
        speedFtPerSec = state.speedFtPerSec,
        gearIndex = state.gearIndex,
        terrainPitchDeg = preAttitude.terrainPitchDeg,
        terrainRollDeg = preAttitude.terrainRollDeg,
        wheelSteerDeg = state.wheelSteerDeg,
        wheelSpinDeg = state.wheelSpinDeg,
      )

    // Execute one exact 30 Hz SIM.C 6-DOF rigid-body physics step
    val stepRes =
      SimVehicleRigidBody.step30Hz(
        prev = prevBody,
        profile = profile,
        tileX = state.tileX,
        tileZ = state.tileZ,
        tileSizeFt = terrain.tileSizeFt,
        throttleInput = input.throttle,
        brakeReverseInput = input.brakeReverse,
        steerInput = input.steer,
        lowRange = state.lowRange,
        prevTurboBoost = state.turboBoost,
        waterHeightFt = track.waterHeightFt,
        hasActiveWaterPlane = track.hasActiveWaterPlane,
        onFrozenWater = onFrozenWater,
        sampleGround = sampleGround,
        dt = dt,
      )

    var body = stepRes.body
    var nextTileX = wrapTile(state.tileX + stepRes.dTileX, terrain.gridSize)
    var nextTileZ = wrapTile(state.tileZ + stepRes.dTileZ, terrain.gridSize)

    // Check .SIT collision boxes in wrapped tile space and reflect velocity along the pushback normal
    var collided = false
    val collisionRadiusFt = (profile.widthFtOrDefault() * 0.48f).coerceIn(2.2f, 4.5f)
    val boxes = track.collisionBoxes
    if (boxes.isNotEmpty()) {
      val resolved =
        resolveCollisionBoxes(
          tileX = nextTileX,
          tileZ = nextTileZ,
          terrain = terrain,
          track = track,
          boxes = boxes,
          radiusFt = collisionRadiusFt,
          weather = weather,
          surfaceMode = surfaceMode,
          sitVersion = sitVer,
        )
      if (resolved.collided) {
        collided = true
        val pushWorldX = shortestWrappedDelta(resolved.tileX, nextTileX, terrain.gridSize) * terrain.tileSizeFt
        val pushWorldZ = shortestWrappedDelta(resolved.tileZ, nextTileZ, terrain.gridSize) * terrain.tileSizeFt
        nextTileX = resolved.tileX
        nextTileZ = resolved.tileZ

        val pushLen = sqrt((pushWorldX * pushWorldX + pushWorldZ * pushWorldZ).toDouble()).toFloat()
        if (pushLen > 1e-4f) {
          // Convert world push normal into SIM.C inertial frame (+X East, +Z = -worldZ North)
          val nSimX = pushWorldX / pushLen
          val nSimZ = -pushWorldZ / pushLen
          val sm = SimVehicleRigidBody.genMatrix(body.theta, body.phi, body.psi)
          val ivel = SimVehicleRigidBody.xformB2I(body.bvel, sm)
          val vn = ivel.x * nSimX + ivel.z * nSimZ
          if (vn < 0f) {
            val restitution = 0.28f
            val tangentDamp = 0.80f
            val newIx = (ivel.x - (1f + restitution) * vn * nSimX) * tangentDamp
            val newIz = (ivel.z - (1f + restitution) * vn * nSimZ) * tangentDamp
            val reflectedBvel = SimVehicleRigidBody.xformI2B(SimVehicleRigidBody.Vec3f(newIx, ivel.y, newIz), sm)
            body =
              body.copy(
                bvel = reflectedBvel,
                r = body.r * 0.4f,
              )
          }
        } else {
          body = body.copy(bvel = SimVehicleRigidBody.Vec3f(body.bvel.x * 0.35f, body.bvel.y, body.bvel.z * 0.35f))
        }
      }
    }

    // Re-sample post-move terrain attitude for visual mesh alignment & wheel offsets
    val postAttitude =
      sampleGroundAttitude(
        terrain = terrain,
        track = track,
        tileX = nextTileX,
        tileZ = nextTileZ,
        headingDeg = normalizeAngleDeg(body.psi * SimMath.RAD_TO_DEG),
        wheelbaseFt = profile.wheelbaseFt,
        trackWidthFt = profile.trackWidthFt,
        weather = weather,
        surfaceMode = surfaceMode,
        sitVersion = sitVer,
        scratch25 = scratch25,
      )

    val allAirborne =
      !body.fRtire.onGnd && !body.fLtire.onGnd && !body.rRtire.onGnd && !body.rLtire.onGnd
    // Anchor visual offset to postAttitude.hCenterFt (matching EvoGlViewport.centerGroundWorldY)
    val maxPhysicalCompr = max(profile.frontMaxCompressionFt, profile.rearMaxCompressionFt)
    var relVertPosFt = (body.wPosY - (postAttitude.hCenterFt + body.eqHeightAboveGroundFt))
      .coerceIn(-(maxPhysicalCompr + 0.5f), 120f)
    val airborne = allAirborne && (body.wPosY - (postAttitude.centerHeightFt + body.eqHeightAboveGroundFt)) > 0.12f

    // Heading directly from SIM.C Euler psi (clockwise right)
    val nextHeading = normalizeAngleDeg(body.psi * SimMath.RAD_TO_DEG)

    // Visual pitch & roll combine rendered terrain slope (so tires hug the 4×4 mesh triangles)
    // with the REAL 6-DOF dynamic squat / dive / body-roll deltas from SIM.C!
    val physPitchDeg = -body.theta * SimMath.RAD_TO_DEG
    val physRollDeg = body.phi * SimMath.RAD_TO_DEG
    val terrainPhysPitchDeg = -body.terrainTheta * SimMath.RAD_TO_DEG
    val terrainPhysRollDeg = body.terrainPhi * SimMath.RAD_TO_DEG
    val dynamicPitchDeg = (physPitchDeg - terrainPhysPitchDeg).coerceIn(-18f, 18f)
    val dynamicRollDeg = (physRollDeg - terrainPhysRollDeg).coerceIn(-18f, 18f)
    val nextPitch =
      (if (airborne) physPitchDeg else postAttitude.pitchDeg + dynamicPitchDeg).coerceIn(-55f, 55f)
    val nextRoll =
      (if (airborne) physRollDeg else postAttitude.rollDeg + dynamicRollDeg).coerceIn(-50f, 50f)

    // Compute per-wheel bump/droop offsets relative to the chassis plane (truck model units).
    // Under EvoGlViewport's Ry(180 - yaw) * Rx(-pitch) * Rz(-roll), model X=-halfTw (FL/RL) sits on world +right,
    // and model X=+halfTw (FR/RR) sits on world -right.
    val footScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrain.tileSizeFt
    val verticalScaleRatio = EndlessTerrainBuilder.HEIGHT_WORLD_SCALE / footScale
    val halfWb = profile.wheelbaseFt * 0.5f
    val halfTw = profile.trackWidthFt * 0.5f
    val pitchRad = Math.toRadians(nextPitch.toDouble())
    val rollRad = Math.toRadians(nextRoll.toDouble())
    val sinPitch = sin(pitchRad).toFloat()
    val cosPitch = cos(pitchRad).toFloat()
    val sinRoll = sin(rollRad).toFloat()
    val cosRoll = cos(rollRad).toFloat()
    val vertCos = (cosPitch * cosRoll).coerceAtLeast(0.35f)

    val planeFl = halfWb * sinPitch + halfTw * sinRoll * cosPitch
    val planeFr = halfWb * sinPitch - halfTw * sinRoll * cosPitch
    val planeRl = -halfWb * sinPitch + halfTw * sinRoll * cosPitch
    val planeRr = -halfWb * sinPitch - halfTw * sinRoll * cosPitch

    val frontMaxBumpModel = (profile.frontMaxCompressionFt * verticalScaleRatio).coerceIn(0.5f, 3.0f)
    val rearMaxBumpModel = (profile.rearMaxCompressionFt * verticalScaleRatio).coerceIn(0.5f, 3.0f)
    val frontMaxDroopModel = (profile.frontMaxCompressionFt * verticalScaleRatio).coerceIn(0.5f, 3.0f)
    val rearMaxDroopModel = (profile.rearMaxCompressionFt * verticalScaleRatio).coerceIn(0.5f, 3.0f)

    var rawFl: Float
    var rawFr: Float
    var rawRl: Float
    var rawRr: Float
    if (airborne) {
      rawFl = -frontMaxDroopModel
      rawFr = -frontMaxDroopModel
      rawRl = -rearMaxDroopModel
      rawRr = -rearMaxDroopModel
    } else {
      val chassisBaseFt = postAttitude.hCenterFt + relVertPosFt
      rawFl = ((postAttitude.hFlFt - chassisBaseFt) * verticalScaleRatio - planeFl) / vertCos
      rawFr = ((postAttitude.hFrFt - chassisBaseFt) * verticalScaleRatio - planeFr) / vertCos
      rawRl = ((postAttitude.hRlFt - chassisBaseFt) * verticalScaleRatio - planeRl) / vertCos
      rawRr = ((postAttitude.hRrFt - chassisBaseFt) * verticalScaleRatio - planeRr) / vertCos
      // If any corner still wants more upward travel than wheel-well maxBumpModel, raise chassis base so tires never clip terrain
      val maxFrontRaw = max(rawFl, rawFr)
      val maxRearRaw = max(rawRl, rawRr)
      val excessFront = max(0f, maxFrontRaw - frontMaxBumpModel)
      val excessRear = max(0f, maxRearRaw - rearMaxBumpModel)
      val maxExcess = max(excessFront, excessRear)
      if (maxExcess > 0f) {
        relVertPosFt += (maxExcess * vertCos) / verticalScaleRatio
        rawFl -= maxExcess
        rawFr -= maxExcess
        rawRl -= maxExcess
        rawRr -= maxExcess
      }
    }

    val frontArticulation =
      computeAxleArticulation(
        suspType = profile.frontSuspType,
        rawLeft = rawFl,
        rawRight = rawFr,
        prevLeft = state.wheelOffsetFlModel,
        prevRight = state.wheelOffsetFrModel,
        prevHeave = state.frontAxleHeaveModel,
        prevRollDeg = state.frontAxleRollDeg,
        halfTrackFt = halfTw,
        maxBump = frontMaxBumpModel,
        maxDroop = frontMaxDroopModel,
        maxAngleRad = profile.frontMaxAngleRad,
        dt = dt,
      )
    val rearArticulation =
      computeAxleArticulation(
        suspType = profile.rearSuspType,
        rawLeft = rawRl,
        rawRight = rawRr,
        prevLeft = state.wheelOffsetRlModel,
        prevRight = state.wheelOffsetRrModel,
        prevHeave = state.rearAxleHeaveModel,
        prevRollDeg = state.rearAxleRollDeg,
        halfTrackFt = halfTw,
        maxBump = rearMaxBumpModel,
        maxDroop = rearMaxDroopModel,
        maxAngleRad = profile.rearMaxAngleRad,
        dt = dt,
      )

    // Wheel steering & spin read directly from the 6-DOF rigid body
    val wheelSteerDeg = body.steeringAngleRad * SimMath.RAD_TO_DEG
    val avgWheelOmega =
      0.25f * (body.fRtire.rotationRate + body.fLtire.rotationRate + body.rRtire.rotationRate + body.rLtire.rotationRate)
    val nextWheelSpinDeg = (state.wheelSpinDeg + Math.toDegrees((avgWheelOmega * dt).toDouble()).toFloat()) % 360f

    // Advance 1999 SIMANTEN.CPP whip antenna and SIMHEAD.CPP driver head using REAL 6-DOF body velocity/accel
    val nextAntenna =
      SimAntenna.step(
        state = state.antenna,
        bvelX = body.bvel.x,
        bvelZ = body.bvel.z,
        baccX = body.bacc.x.coerceIn(-1000f, 1000f),
        baccZ = body.bacc.z.coerceIn(-1000f, 1000f),
        dtSec = dt,
      )
    val nextDriverHead =
      SimDriverHead.step(
        state = state.driverHead,
        bvelZ = body.bvel.z,
        baccX = body.bacc.x.coerceIn(-1000f, 1000f),
        compFl = body.fRtire.compression,
        compFr = body.fLtire.compression,
        compRl = body.rRtire.compression,
        compRr = body.rLtire.compression,
        steeringAngleRad = body.steeringAngleRad,
        dtSec = dt,
      )

    val frontSlipRatio = 0.5f * (body.fLtire.slipRatio + body.fRtire.slipRatio)
    val rearSlipRatio = 0.5f * (body.rLtire.slipRatio + body.rRtire.slipRatio)
    val forwardSpeed = body.bvel.z
    val nextOverlay =
      SimRaceOverlayEngine.step30Hz(
        prev = state.overlay,
        track = track,
        prevTileX = state.tileX,
        prevTileZ = state.tileZ,
        nextTileX = nextTileX,
        nextTileZ = nextTileZ,
        headingDeg = nextHeading,
        dt = dt,
      )

    return state.copy(
      tileX = nextTileX,
      tileZ = nextTileZ,
      headingDeg = nextHeading,
      speedFtPerSec = forwardSpeed,
      mph = abs(forwardSpeed) * FT_PER_SEC_TO_MPH,
      rpm = body.rpm,
      gearIndex = body.gear,
      pitchDeg = nextPitch,
      rollDeg = nextRoll,
      slopeDeg = postAttitude.slopeDeg,
      verticalPosFt = relVertPosFt,
      verticalVelFtPerSec = body.ivel.y,
      isAirborne = airborne,
      isColliding = collided,
      wheelSteerDeg = wheelSteerDeg,
      wheelSpinDeg = nextWheelSpinDeg,
      wheelOffsetFlModel = frontArticulation.leftOffset,
      wheelOffsetFrModel = frontArticulation.rightOffset,
      wheelOffsetRlModel = rearArticulation.leftOffset,
      wheelOffsetRrModel = rearArticulation.rightOffset,
      frontAxleHeaveModel = frontArticulation.axleHeave,
      frontAxleRollDeg = frontArticulation.axleRollDeg,
      rearAxleHeaveModel = rearArticulation.axleHeave,
      rearAxleRollDeg = rearArticulation.axleRollDeg,
      isBraking = stepRes.isBraking,
      bodyVelX = body.bvel.x,
      bodyVelY = body.bvel.y,
      bodyVelZ = body.bvel.z,
      bodyAccX = body.bacc.x.coerceIn(-1000f, 1000f),
      bodyAccY = body.bacc.y.coerceIn(-1000f, 1000f),
      bodyAccZ = body.bacc.z.coerceIn(-1000f, 1000f),
      turboBoost = stepRes.turboBoost,
      onGroundFL = body.fLtire.onGnd,
      onGroundFR = body.fRtire.onGnd,
      onGroundRL = body.rLtire.onGnd,
      onGroundRR = body.rRtire.onGnd,
      compFL = body.fLtire.compression,
      compFR = body.fRtire.compression,
      compRL = body.rLtire.compression,
      compRR = body.rRtire.compression,
      groundType = stepRes.centerGroundSample.groundType,
      groundActions = stepRes.centerGroundSample.actionFlags,
      antenna = nextAntenna,
      driverHead = nextDriverHead,
      frontSlipRatio = frontSlipRatio,
      rearSlipRatio = rearSlipRatio,
      leftTorquePct = body.rLeftTirePct,
      rightTorquePct = body.rRightTirePct,
      rigidBody = body,
      overlay = nextOverlay,
    )
  }

  private data class AxleArticulation(
    val leftOffset: Float,
    val rightOffset: Float,
    val axleHeave: Float,
    val axleRollDeg: Float,
  )

  private fun computeAxleArticulation(
    suspType: SuspensionType,
    rawLeft: Float,
    rawRight: Float,
    prevLeft: Float,
    prevRight: Float,
    prevHeave: Float,
    prevRollDeg: Float,
    halfTrackFt: Float,
    maxBump: Float,
    maxDroop: Float,
    maxAngleRad: Float,
    dt: Float,
  ): AxleArticulation {
    val suspBlend = (18f * dt).coerceIn(0.18f, 1f)
    val clampedLeft = rawLeft.coerceIn(-maxDroop, maxBump)
    val clampedRight = rawRight.coerceIn(-maxDroop, maxBump)
    val maxAxleRollDeg = (maxAngleRad * SimMath.RAD_TO_DEG).coerceIn(5f, MAX_LIVE_AXLE_ROLL_DEG)

    return when (suspType) {
      SuspensionType.INDEPENDENT -> {
        val nextLeft = prevLeft + (clampedLeft - prevLeft) * suspBlend
        val nextRight = prevRight + (clampedRight - prevRight) * suspBlend
        AxleArticulation(
          leftOffset = nextLeft,
          rightOffset = nextRight,
          axleHeave = 0f,
          axleRollDeg = 0f,
        )
      }
      SuspensionType.LIVE_AXLE,
      SuspensionType.LIVE_AXLE_NO_MODEL -> {
        val targetHeave = (0.5f * (clampedLeft + clampedRight)).coerceIn(-maxDroop, maxBump)
        val rawRollDeg =
          Math.toDegrees(atan2((clampedRight - clampedLeft).toDouble(), (2f * halfTrackFt).toDouble())).toFloat()
        val targetRollDeg = rawRollDeg.coerceIn(-maxAxleRollDeg, maxAxleRollDeg)

        val nextHeave = prevHeave + (targetHeave - prevHeave) * suspBlend
        val nextRollDeg = prevRollDeg + (targetRollDeg - prevRollDeg) * suspBlend
        val rollRad = Math.toRadians(nextRollDeg.toDouble()).toFloat()
        val sinR = sin(rollRad)
        val coupledLeft = (nextHeave - halfTrackFt * sinR).coerceIn(-maxDroop, maxBump)
        val coupledRight = (nextHeave + halfTrackFt * sinR).coerceIn(-maxDroop, maxBump)
        AxleArticulation(
          leftOffset = coupledLeft,
          rightOffset = coupledRight,
          axleHeave = nextHeave,
          axleRollDeg = nextRollDeg,
        )
      }
    }
  }

  private fun TruckPhysicsProfile.widthFtOrDefault(): Float = (trackWidthFt + 0.8f).coerceAtLeast(4.5f)

  private data class GroundAttitude(
    val hCenterFt: Float,
    val centerHeightFt: Float,
    val hFlFt: Float,
    val hFrFt: Float,
    val hRlFt: Float,
    val hRrFt: Float,
    val terrainPitchDeg: Float,
    val terrainRollDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val slopeDeg: Float,
  )

  private fun sampleGroundAttitude(
    terrain: TrackTerrainData,
    track: EvoTrackData?,
    tileX: Float,
    tileZ: Float,
    headingDeg: Float,
    wheelbaseFt: Float,
    trackWidthFt: Float,
    weather: WeatherType,
    surfaceMode: TerrainSurfaceMode,
    sitVersion: Int,
    scratch25: IntArray = IntArray(25),
  ): GroundAttitude {
    val headingRad = Math.toRadians(headingDeg.toDouble())
    val fwdX = sin(headingRad).toFloat()
    val fwdZ = -cos(headingRad).toFloat()
    val rightX = cos(headingRad).toFloat()
    val rightZ = sin(headingRad).toFloat()

    val halfWbTiles = (wheelbaseFt * 0.5f) / terrain.tileSizeFt
    val halfTwTiles = (trackWidthFt * 0.5f) / terrain.tileSizeFt

    val hC = effectiveGroundHeightFt(terrain, track, tileX, tileZ, weather, surfaceMode, sitVersion, scratch25)
    // FL/RL map to +right under Ry(180 - yaw); FR/RR map to -right.
    val hFl =
      effectiveGroundHeightFt(
        terrain,
        track,
        tileX + fwdX * halfWbTiles + rightX * halfTwTiles,
        tileZ + fwdZ * halfWbTiles + rightZ * halfTwTiles,
        weather,
        surfaceMode,
        sitVersion,
        scratch25,
      )
    val hFr =
      effectiveGroundHeightFt(
        terrain,
        track,
        tileX + fwdX * halfWbTiles - rightX * halfTwTiles,
        tileZ + fwdZ * halfWbTiles - rightZ * halfTwTiles,
        weather,
        surfaceMode,
        sitVersion,
        scratch25,
      )
    val hRl =
      effectiveGroundHeightFt(
        terrain,
        track,
        tileX - fwdX * halfWbTiles + rightX * halfTwTiles,
        tileZ - fwdZ * halfWbTiles + rightZ * halfTwTiles,
        weather,
        surfaceMode,
        sitVersion,
        scratch25,
      )
    val hRr =
      effectiveGroundHeightFt(
        terrain,
        track,
        tileX - fwdX * halfWbTiles - rightX * halfTwTiles,
        tileZ - fwdZ * halfWbTiles - rightZ * halfTwTiles,
        weather,
        surfaceMode,
        sitVersion,
        scratch25,
      )

    val hFront = 0.5f * (hFl + hFr)
    val hRear = 0.5f * (hRl + hRr)
    val hWorldRight = 0.5f * (hFl + hRl)
    val hWorldLeft = 0.5f * (hFr + hRr)
    val hWheelAvg = 0.25f * (hFl + hFr + hRl + hRr)
    val centerHeightFt = max(hC, hWheelAvg)

    // Physical slope in feet (used for hill-climb gravity and SIM.C resting orientation)
    val physPitchDeg = Math.toDegrees(atan2((hFront - hRear).toDouble(), wheelbaseFt.toDouble())).toFloat()
    val physRollDeg = Math.toDegrees(atan2((hWorldRight - hWorldLeft).toDouble(), trackWidthFt.toDouble())).toFloat()

    // Visual terrain slope (scaled by HEIGHT_WORLD_SCALE / footScale so tires match 4×4 mesh triangles)
    val footScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrain.tileSizeFt
    val verticalScaleRatio = EndlessTerrainBuilder.HEIGHT_WORLD_SCALE / footScale
    val visualPitchDeg =
      Math.toDegrees(atan2(((hFront - hRear) * verticalScaleRatio).toDouble(), wheelbaseFt.toDouble())).toFloat()
    val visualRollDeg =
      Math.toDegrees(atan2(((hWorldRight - hWorldLeft) * verticalScaleRatio).toDouble(), trackWidthFt.toDouble())).toFloat()
    val slopeMag = sqrt(physPitchDeg * physPitchDeg + visualRollDeg * visualRollDeg)

    return GroundAttitude(
      hCenterFt = hC,
      centerHeightFt = centerHeightFt,
      hFlFt = hFl,
      hFrFt = hFr,
      hRlFt = hRl,
      hRrFt = hRr,
      terrainPitchDeg = physPitchDeg,
      terrainRollDeg = physRollDeg,
      pitchDeg = visualPitchDeg,
      rollDeg = visualRollDeg,
      slopeDeg = slopeMag,
    )
  }

  fun sampleHeightFt(
    terrain: TrackTerrainData,
    tileX: Float,
    tileZ: Float,
    surfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
    sitVersion: Int = 3,
  ): Float {
    return TerrainSplineProcessor.sampleSubdividedHeightFt(
      terrain = terrain,
      tileX = tileX,
      tileZ = tileZ,
      requestedMode = surfaceMode,
      sitVersion = sitVersion,
    )
  }

  private data class CollisionResolution(
    val tileX: Float,
    val tileZ: Float,
    val collided: Boolean,
  )

  private fun resolveCollisionBoxes(
    tileX: Float,
    tileZ: Float,
    terrain: TrackTerrainData,
    track: EvoTrackData,
    boxes: List<TrackCollisionBox>,
    radiusFt: Float,
    weather: WeatherType,
    surfaceMode: TerrainSurfaceMode,
    sitVersion: Int,
  ): CollisionResolution {
    val grid = terrain.gridSize
    val tileSize = terrain.tileSizeFt
    var curX = tileX
    var curZ = tileZ
    var hit = false

    val posHeightFt = effectiveGroundHeightFt(terrain, track, curX, curZ, weather, surfaceMode, sitVersion)

    for (box in boxes) {
      if (!SimBoxTypes.isCollidable(box.boxType)) continue
      val halfX = (max(box.lengthFt, 1f) * 0.5f)
      val halfZ = (max(box.widthFt, 1f) * 0.5f)
      val maxExtentTiles = (max(halfX, halfZ) + radiusFt) / tileSize + 0.25f

      val boxTileX = box.x / tileSize
      val boxTileZ = box.z / tileSize
      val dxTiles = shortestWrappedDelta(curX, boxTileX, grid)
      val dzTiles = shortestWrappedDelta(curZ, boxTileZ, grid)

      if (abs(dxTiles) > maxExtentTiles || abs(dzTiles) > maxExtentTiles) continue

      // Check vertical overlap (boxes sit at box.y in ft with height box.heightFt)
      val boxH = max(box.heightFt, 2f)
      if (posHeightFt < box.y - 8f || posHeightFt > box.y + boxH + 6f) continue

      val dxFt = dxTiles * tileSize
      val dzFt = dzTiles * tileSize

      // Transform delta into box local XZ frame
      val yawRad = Math.toRadians((-box.yawDeg).toDouble())
      val cosY = cos(yawRad).toFloat()
      val sinY = sin(yawRad).toFloat()
      val localX = dxFt * cosY - dzFt * sinY
      val localZ = dxFt * sinY + dzFt * cosY

      val clampedX = localX.coerceIn(-halfX, halfX)
      val clampedZ = localZ.coerceIn(-halfZ, halfZ)
      val diffX = localX - clampedX
      val diffZ = localZ - clampedZ
      val distSq = diffX * diffX + diffZ * diffZ

      if (distSq < radiusFt * radiusFt) {
        hit = true
        val pushLocalX: Float
        val pushLocalZ: Float
        if (distSq > 0.0001f) {
          val d = sqrt(distSq)
          val overlap = radiusFt - d
          pushLocalX = (diffX / d) * overlap
          pushLocalZ = (diffZ / d) * overlap
        } else {
          // Center inside box: push out along nearest edge
          val penX = halfX - abs(localX)
          val penZ = halfZ - abs(localZ)
          if (penX < penZ) {
            pushLocalX = if (localX >= 0f) penX + radiusFt else -(penX + radiusFt)
            pushLocalZ = 0f
          } else {
            pushLocalX = 0f
            pushLocalZ = if (localZ >= 0f) penZ + radiusFt else -(penZ + radiusFt)
          }
        }
        // Rotate push back to world XZ
        val invCos = cos(-yawRad).toFloat()
        val invSin = sin(-yawRad).toFloat()
        val pushWorldX = pushLocalX * invCos - pushLocalZ * invSin
        val pushWorldZ = pushLocalX * invSin + pushLocalZ * invCos
        curX = wrapTile(curX + pushWorldX / tileSize, grid)
        curZ = wrapTile(curZ + pushWorldZ / tileSize, grid)
      }
    }

    return CollisionResolution(curX, curZ, hit)
  }

  private fun shortestWrappedDelta(pos: Float, target: Float, grid: Int): Float {
    val g = grid.toFloat()
    var d = (pos - target) % g
    if (d > g * 0.5f) d -= g
    if (d < -g * 0.5f) d += g
    return d
  }

  fun wrapTile(v: Float, grid: Int): Float {
    val g = grid.toFloat()
    val m = v % g
    return if (m < 0f) m + g else m
  }

  private fun normalizeAngleDeg(deg: Float): Float {
    val m = deg % 360f
    return if (m < 0f) m + 360f else m
  }
}
