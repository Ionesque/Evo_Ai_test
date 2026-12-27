package com.example.data

import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.SuspensionType
import com.example.model.TerrainSurfaceMode
import com.example.model.TrackCollisionBox
import com.example.model.TrackTerrainData
import com.example.model.WeatherType
import com.example.render.EndlessTerrainBuilder
import com.example.render.TerrainSplineProcessor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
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
  val frontSuspType: SuspensionType = SuspensionType.INDEPENDENT,
  val rearSuspType: SuspensionType = SuspensionType.LIVE_AXLE,
  val reverseGearRatio: Float,
  val forwardGearRatios: List<Float>,
  val effectiveFinalDrive: Float,
  val lowRangeMultiplier: Float,
  val redlineRpm: Float,
  val upshiftRpm: Float,
  val downshiftRpm: Float,
  val torqueTable: List<Float>,
  val estimatedTopMph: Float,
  val powerToWeightHpPerTon: Float,
) {
  companion object {
    private val DEFAULT_FORWARD_GEARS = listOf(3.58f, 2.08f, 1.36f, 1.00f, 0.81f)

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
        assembly?.model?.subMeshes
          ?.firstOrNull { it.name.contains("tire", ignoreCase = true) && it.vertices.isNotEmpty() }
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
      val tireRadius = (modelTireRadius ?: 1.62f).coerceIn(0.8f, 3.8f)

      val negGear = spec.gearRatios.firstOrNull { it < -0.1f }?.let { abs(it) }
      val revRatio = (negGear ?: 3.55f).coerceIn(1.5f, 8.0f)
      val posGears = spec.gearRatios.filter { it > 0.1f }
      val forwardGears =
        if (posGears.isNotEmpty()) posGears.sortedDescending() else DEFAULT_FORWARD_GEARS

      val finalDrive = (spec.finalDriveRatio * spec.axleRatio).coerceIn(1.8f, 8.5f)
      val lowRange = spec.lowRangeRatio.coerceIn(1.25f, 4.0f)
      val redline = spec.redlineRpm.coerceIn(3500f, 9500f)
      val upshift = spec.upshiftRpm.coerceIn(2800f, redline * 0.96f)
      val downshift = spec.downshiftRpm.coerceIn(1100f, upshift * 0.72f)
      val is4wd = spec.driveTypeCode != 0
      val cd = spec.dragCoeff.coerceIn(0.15f, 1.2f)
      val steerScaler = spec.steeringScaler.coerceIn(0.18f, 1.2f)
      val brakePct = spec.maxBrakeForcePct.coerceIn(0.35f, 2.0f)
      val grip = spec.tireCorneringGrip.coerceIn(0.6f, 3.8f)
      val springAvg = ((spec.frontSpringRate + spec.rearSpringRate) * 0.5f).coerceIn(250f, 3500f)
      val maxComp = spec.maxCompressionFt.coerceIn(0.35f, 3.0f)
      val fSusp = assembly?.activeFrontSuspType ?: spec.frontSuspType
      val rSusp = assembly?.activeRearSuspType ?: spec.rearSuspType

      // Estimate aerodynamic & gearing top speed in MPH
      val topGearRatio = (forwardGears.lastOrNull() ?: 0.81f) * finalDrive
      val wheelCircumferenceFt = (2.0 * PI * tireRadius).toFloat()
      val gearTopMph =
        ((redline / topGearRatio) * wheelCircumferenceFt * 60f) / 5280f
      val aeroTopMph = (42f * kotlin.math.cbrt((hp / cd).toDouble()).toFloat()).coerceIn(65f, 175f)
      val estTopMph = min(gearTopMph * 1.05f, aeroTopMph).coerceIn(55f, 165f)

      return TruckPhysicsProfile(
        truckName = spec.name.ifBlank { "Truck" },
        horsepower = hp,
        maxTorqueFtLbs = torque,
        dryWeightLbs = weight,
        wheelbaseFt = wheelbase,
        trackWidthFt = trackW,
        tireRadiusFt = tireRadius,
        isFourWheelDrive = is4wd,
        driveTypeLabel = if (is4wd) "4WD" else "2WD",
        dragCoeff = cd,
        steeringScaler = steerScaler,
        maxBrakeForcePct = brakePct,
        tireCorneringGrip = grip,
        springRateAvg = springAvg,
        maxCompressionFt = maxComp,
        frontSuspType = fSusp,
        rearSuspType = rSusp,
        reverseGearRatio = revRatio,
        forwardGearRatios = forwardGears,
        effectiveFinalDrive = finalDrive,
        lowRangeMultiplier = lowRange,
        redlineRpm = redline,
        upshiftRpm = upshift,
        downshiftRpm = downshift,
        torqueTable = spec.torqueTable,
        estimatedTopMph = estTopMph,
        powerToWeightHpPerTon = hp / (weight / 2000f),
      )
    }
  }

  fun sampleEngineTorque(rpm: Float): Float {
    if (torqueTable.isEmpty()) {
      // Smooth torque curve peaking near 60% redline
      val norm = (rpm / redlineRpm).coerceIn(0.15f, 1.0f)
      val factor = 0.72f + 0.28f * sin(norm * PI).toFloat()
      return maxTorqueFtLbs * factor
    }
    val normIdx = ((rpm / redlineRpm).coerceIn(0f, 1f)) * (torqueTable.size - 1)
    val i0 = normIdx.toInt().coerceIn(0, torqueTable.size - 1)
    val i1 = (i0 + 1).coerceIn(0, torqueTable.size - 1)
    val frac = normIdx - i0
    val raw = torqueTable[i0] + (torqueTable[i1] - torqueTable[i0]) * frac
    return if (raw > 10f) raw else maxTorqueFtLbs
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
  val rpm: Float = 850f,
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
    val YELLOW_HEADLIGHT_TINT = Triple(1.0f, 0.88f, 0.42f)
    val BLUE_HEADLIGHT_TINT = Triple(0.52f, 0.78f, 1.0f)
    val FOG_LIGHT_TINT = Triple(1.0f, 0.90f, 0.48f)
  }
}

object TruckDrivePhysics {

  private const val GRAVITY_FT_S2 = 32.174f
  private const val FT_PER_SEC_TO_MPH = 0.681818f
  private const val IDLE_RPM = 850f
  private const val MAX_LIVE_AXLE_ROLL_DEG = 22f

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
    return TruckDriveState(
      tileX = initX,
      tileZ = initZ,
      headingDeg = 0f,
      pitchDeg = attitude.pitchDeg,
      rollDeg = attitude.rollDeg,
      slopeDeg = attitude.slopeDeg,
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
    val dt = dtSec.coerceIn(0.001f, 0.05f)
    val terrain = track?.terrainData ?: return state
    val sitVer = track.sitVersion
    val scratch25 = IntArray(25)

    val throttle = input.throttle.coerceIn(0f, 1f)
    val brakeRev = input.brakeReverse.coerceIn(0f, 1f)
    val steer = input.steer.coerceIn(-1f, 1f)

    val massSlugs = (profile.dryWeightLbs / GRAVITY_FT_S2).coerceAtLeast(35f)
    val gearCount = profile.forwardGearRatios.size.coerceAtLeast(1)
    var gear = state.gearIndex
    if (gear > gearCount) gear = gearCount
    if (gear == 0) gear = 1

    val transferMult = if (state.lowRange) profile.lowRangeMultiplier else 1.0f
    val wheelCircumferenceFt = (2.0 * PI * profile.tireRadiusFt).toFloat()

    // Determine reverse vs forward automatic engagement
    val wantReverseDrive = brakeRev > 0.05f && throttle < 0.05f && state.speedFtPerSec <= 2.5f
    val brakingForward = brakeRev > 0.05f && state.speedFtPerSec > 2.5f
    val brakingReverse = throttle > 0.05f && state.speedFtPerSec < -2.5f
    val isBrakingNow =
      brakingForward ||
        brakingReverse ||
        (brakeRev > 0.05f && throttle < 0.05f && state.speedFtPerSec > -1.0f)

    if (wantReverseDrive) {
      gear = -1
    } else if (gear < 0 && throttle > 0.05f && state.speedFtPerSec >= -2.5f) {
      gear = 1
    }

    val activeGearRatio =
      if (gear < 0) {
        profile.reverseGearRatio
      } else {
        profile.forwardGearRatios[(gear - 1).coerceIn(0, gearCount - 1)]
      }
    val totalDriveRatio = activeGearRatio * profile.effectiveFinalDrive * transferMult

    // Compute current engine RPM from wheel speed
    val wheelRpm = (abs(state.speedFtPerSec) * 60f) / wheelCircumferenceFt
    val rawDrivetrainRpm = wheelRpm * totalDriveRatio
    val rpm =
      if (state.isAirborne && throttle > 0.05f) {
        (state.rpm + throttle * 3600f * dt).coerceAtMost(profile.redlineRpm * 0.96f)
      } else {
        max(IDLE_RPM + throttle * 550f, rawDrivetrainRpm).coerceAtMost(profile.redlineRpm)
      }

    // Auto-shift forward gears based on .TRK upshift/downshift RPM thresholds
    if (gear > 0 && !wantReverseDrive) {
      if (rpm >= profile.upshiftRpm && gear < gearCount && throttle > 0.1f && !state.isAirborne) {
        gear += 1
      } else if (rpm <= profile.downshiftRpm && gear > 1) {
        gear -= 1
      }
    }

    // Sample 4×4 collision terrain (or frozen water sheet during Snow) height & slope before moving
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
    val onFrozenWater = isDrivingOnFrozenWater(terrain, track, state.tileX, state.tileZ, weather, surfaceMode, sitVer, scratch25)
    val inOpenWater =
      !onFrozenWater &&
        track.hasActiveWaterPlane &&
        track.waterHeightFt != null &&
        preAttitude.centerHeightFt < track.waterHeightFt - 0.35f

    // Compute longitudinal forces (lb)
    val speedAbs = abs(state.speedFtPerSec)
    val surfaceGripScale = when {
      onFrozenWater -> 0.72f
      inOpenWater -> 0.84f
      else -> 1.0f
    }
    val driveForceLbs =
      if (!state.isAirborne) {
        val gripCapFactor = (if (profile.isFourWheelDrive) 0.98f else 0.72f) * surfaceGripScale
        val maxTractionLbs = profile.dryWeightLbs * gripCapFactor * (profile.tireCorneringGrip / 1.75f).coerceIn(0.8f, 1.35f)
        when {
          brakingForward -> -(profile.dryWeightLbs * 1.12f * profile.maxBrakeForcePct * surfaceGripScale)
          brakingReverse -> (profile.dryWeightLbs * 1.12f * profile.maxBrakeForcePct * surfaceGripScale)
          wantReverseDrive -> {
            val revTorque = profile.sampleEngineTorque(rpm) * (0.45f + 0.55f * brakeRev) * brakeRev
            val revWheelForce = (revTorque * profile.reverseGearRatio * profile.effectiveFinalDrive * transferMult * 0.85f) / profile.tireRadiusFt
            -revWheelForce.coerceAtMost(maxTractionLbs)
          }
          throttle > 0.02f -> {
            val revLimiter = if (rpm >= profile.redlineRpm * 0.99f) 0.15f else 1.0f
            val engineTorque = profile.sampleEngineTorque(rpm) * throttle * revLimiter
            // Effective driveline multiplier (scaled so real-world .TRK torque feels brisk on mobile scale)
            val rawWheelForce = (engineTorque * totalDriveRatio * 0.88f) / profile.tireRadiusFt
            rawWheelForce.coerceAtMost(maxTractionLbs)
          }
          else -> 0f
        }
      } else {
        0f
      }

    // Slope gravity along heading
    val slopeGrade = sin(Math.toRadians(preAttitude.terrainPitchDeg.toDouble())).toFloat()
    val gravityHillForceLbs = if (!state.isAirborne) -profile.dryWeightLbs * slopeGrade else 0f

    // Aerodynamic drag + rolling resistance
    val aeroDragLbs = 0.0012f * profile.dragCoeff * 38f * state.speedFtPerSec * speedAbs
    val rollingSign =
      when {
        state.speedFtPerSec > 0.15f -> 1f
        state.speedFtPerSec < -0.15f -> -1f
        else -> 0f
      }
    val rollingResistLbs =
      if (!state.isAirborne) {
        val baseRoll = profile.dryWeightLbs * 0.018f
        val coastDrag = if (throttle < 0.02f && brakeRev < 0.02f) profile.dryWeightLbs * 0.032f else 0f
        (baseRoll + coastDrag) * rollingSign
      } else {
        0f
      }

    val netForceLbs = driveForceLbs + gravityHillForceLbs - aeroDragLbs - rollingResistLbs
    var nextSpeed = state.speedFtPerSec + (netForceLbs / massSlugs) * dt

    // Prevent micro-creep when stopped on gentle ground with no pedal input
    if (throttle < 0.02f && brakeRev < 0.02f && abs(nextSpeed) < 0.4f && abs(preAttitude.terrainPitchDeg) < 6f) {
      nextSpeed = 0f
    }

    // Softly cap reverse and top forward speed to profile's geared/aero capability
    val maxFwdFtPerSec = (profile.estimatedTopMph / FT_PER_SEC_TO_MPH) / if (state.lowRange) 1.55f else 1.0f
    val maxRevFtPerSec = 36f / FT_PER_SEC_TO_MPH
    nextSpeed = nextSpeed.coerceIn(-maxRevFtPerSec, maxFwdFtPerSec)

    // Ackermann steering yaw rate from wheelbase, steering_scaler, and speed
    val maxSteerAngleDeg = (30f * (profile.steeringScaler / 0.40f).coerceIn(0.65f, 1.45f)).coerceIn(18f, 42f)
    val targetWheelSteerDeg = steer * maxSteerAngleDeg
    val steerBlend = (12f * dt).coerceIn(0.15f, 1f)
    val wheelSteerDeg = state.wheelSteerDeg + (targetWheelSteerDeg - state.wheelSteerDeg) * steerBlend
    val steerRad = Math.toRadians((wheelSteerDeg * 0.85f).toDouble()).toFloat()
    val gripReduction = (1f / (1f + (abs(nextSpeed) / 95f))).coerceIn(0.32f, 1f) *
      (profile.tireCorneringGrip / 1.75f).coerceIn(0.7f, 1.3f)
    val effectiveSpeedForTurn =
      if (abs(nextSpeed) > 0.2f) nextSpeed else 0f
    val yawRateRad =
      if (!state.isAirborne && abs(effectiveSpeedForTurn) > 0.2f) {
        (effectiveSpeedForTurn / profile.wheelbaseFt) * kotlin.math.tan(steerRad.toDouble()).toFloat() * gripReduction
      } else {
        0f
      }
    val nextHeading = normalizeAngleDeg(state.headingDeg + Math.toDegrees(yawRateRad.toDouble()).toFloat() * dt)

    // Integrate wrapped tile coordinates (heading 0° = North = -Z, 90° = East = +X)
    val headingRad = Math.toRadians(nextHeading.toDouble())
    val fwdX = sin(headingRad).toFloat()
    val fwdZ = -cos(headingRad).toFloat()
    val dDistFt = nextSpeed * dt
    var nextTileX = wrapTile(state.tileX + (fwdX * dDistFt) / terrain.tileSizeFt, terrain.gridSize)
    var nextTileZ = wrapTile(state.tileZ + (fwdZ * dDistFt) / terrain.tileSizeFt, terrain.gridSize)

    // Wheel rotation angle around axle X-axis
    val dSpinDeg = Math.toDegrees((dDistFt / profile.tireRadiusFt).toDouble()).toFloat()
    val nextWheelSpinDeg = (state.wheelSpinDeg + dSpinDeg) % 360f

    // Check .SIT collision boxes in wrapped tile space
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
        nextTileX = resolved.tileX
        nextTileZ = resolved.tileZ
        nextSpeed *= 0.35f
      }
    }

    // Sample post-move 4×4 ground collision attitude & 4-wheel contact heights
    val postAttitude =
      sampleGroundAttitude(
        terrain = terrain,
        track = track,
        tileX = nextTileX,
        tileZ = nextTileZ,
        headingDeg = nextHeading,
        wheelbaseFt = profile.wheelbaseFt,
        trackWidthFt = profile.trackWidthFt,
        weather = weather,
        surfaceMode = surfaceMode,
        sitVersion = sitVer,
        scratch25 = scratch25,
      )
    val groundDropFt = postAttitude.centerHeightFt - preAttitude.centerHeightFt

    // Relative vertical offset vs ground surface (feet): >0 means airborne, <0 means compressed into spring
    var nextVertPos = state.verticalPosFt - groundDropFt
    var nextVertVel = state.verticalVelFtPerSec
    var airborne = nextVertPos > 0.14f

    if (nextVertPos > 0f) {
      // Airborne or unloading: gravity pulls down
      nextVertVel -= GRAVITY_FT_S2 * dt
      nextVertPos += nextVertVel * dt
      if (nextVertPos <= 0f) {
        // Touchdown onto suspension spring
        airborne = false
      } else {
        airborne = nextVertPos > 0.12f
      }
    }
    if (nextVertPos <= 0f) {
      // Spring-damper suspension response driven by .TRK spring_rate & dry_weight
      val naturalOmega = sqrt((profile.springRateAvg * 2.0f) / massSlugs).coerceIn(4.5f, 16f)
      val springAccel = -naturalOmega * naturalOmega * nextVertPos - (1.75f * naturalOmega) * nextVertVel
      nextVertVel += springAccel * dt
      nextVertPos += nextVertVel * dt
      nextVertPos = nextVertPos.coerceAtLeast(-profile.maxCompressionFt * 0.65f)
      if (abs(nextVertPos) < 0.01f && abs(nextVertVel) < 0.1f) {
        nextVertPos = 0f
        nextVertVel = 0f
      }
    }

    // Smooth visual chassis pitch/roll toward terrain attitude (slower level-out while airborne)
    val blendRate = if (airborne) 2.5f * dt else 11f * dt
    val blend = blendRate.coerceIn(0.05f, 1f)
    val squatPitch =
      if (!airborne) {
        ((netForceLbs / profile.dryWeightLbs) * 3.5f).coerceIn(-3.5f, 3.5f)
      } else {
        0f
      }
    val targetPitch = (postAttitude.pitchDeg + squatPitch).coerceIn(-48f, 48f)
    val bodyRollFromTurn =
      if (!airborne) {
        val latAccelG = (nextSpeed * yawRateRad) / GRAVITY_FT_S2
        (latAccelG * 7.5f).coerceIn(-8f, 8f)
      } else {
        0f
      }
    val targetRoll = (postAttitude.rollDeg + bodyRollFromTurn).coerceIn(-45f, 45f)
    val nextPitch = state.pitchDeg + (targetPitch - state.pitchDeg) * blend
    val nextRoll = state.rollDeg + (targetRoll - state.rollDeg) * blend

    // Compute per-wheel target bump/droop relative to chassis plane (in truck model units)
    val footScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrain.tileSizeFt
    val verticalScaleRatio = EndlessTerrainBuilder.HEIGHT_WORLD_SCALE / footScale
    val halfWb = profile.wheelbaseFt * 0.5f
    val halfTw = profile.trackWidthFt * 0.5f
    val sinPitch = sin(Math.toRadians(nextPitch.toDouble())).toFloat()
    val sinRoll = sin(Math.toRadians(nextRoll.toDouble())).toFloat()

    // Under EvoGlViewport's Ry(180 - yaw), model X=-halfTw (FL/RL) sits on world +right,
    // and model X=+halfTw (FR/RR) sits on world -right.
    val planeFl = halfWb * sinPitch + halfTw * sinRoll
    val planeFr = halfWb * sinPitch - halfTw * sinRoll
    val planeRl = -halfWb * sinPitch + halfTw * sinRoll
    val planeRr = -halfWb * sinPitch - halfTw * sinRoll

    val maxBumpModel = (profile.maxCompressionFt * 0.85f).coerceIn(0.45f, 1.45f)
    val maxDroopModel = (profile.maxCompressionFt * 0.95f).coerceIn(0.55f, 1.65f)

    val rawFl =
      if (airborne) -maxDroopModel
      else (postAttitude.hFlFt - postAttitude.centerHeightFt - nextVertPos) * verticalScaleRatio - planeFl
    val rawFr =
      if (airborne) -maxDroopModel
      else (postAttitude.hFrFt - postAttitude.centerHeightFt - nextVertPos) * verticalScaleRatio - planeFr
    val rawRl =
      if (airborne) -maxDroopModel
      else (postAttitude.hRlFt - postAttitude.centerHeightFt - nextVertPos) * verticalScaleRatio - planeRl
    val rawRr =
      if (airborne) -maxDroopModel
      else (postAttitude.hRrFt - postAttitude.centerHeightFt - nextVertPos) * verticalScaleRatio - planeRr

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
        maxBump = maxBumpModel,
        maxDroop = maxDroopModel,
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
        maxBump = maxBumpModel,
        maxDroop = maxDroopModel,
        dt = dt,
      )

    val outRpm =
      if (gear < 0) {
        max(IDLE_RPM + brakeRev * 1100f, ((abs(nextSpeed) * 60f) / wheelCircumferenceFt) * totalDriveRatio)
      } else {
        max(IDLE_RPM + throttle * 650f, ((abs(nextSpeed) * 60f) / wheelCircumferenceFt) * totalDriveRatio)
      }.coerceIn(IDLE_RPM, profile.redlineRpm)

    return state.copy(
      tileX = nextTileX,
      tileZ = nextTileZ,
      headingDeg = nextHeading,
      speedFtPerSec = nextSpeed,
      mph = abs(nextSpeed) * FT_PER_SEC_TO_MPH,
      rpm = outRpm,
      gearIndex = gear,
      pitchDeg = nextPitch,
      rollDeg = nextRoll,
      slopeDeg = postAttitude.slopeDeg,
      verticalPosFt = nextVertPos,
      verticalVelFtPerSec = nextVertVel,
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
      isBraking = isBrakingNow,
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
    dt: Float,
  ): AxleArticulation {
    val suspBlend = (18f * dt).coerceIn(0.18f, 1f)
    val clampedLeft = rawLeft.coerceIn(-maxDroop, maxBump)
    val clampedRight = rawRight.coerceIn(-maxDroop, maxBump)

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
        val targetRollDeg = rawRollDeg.coerceIn(-MAX_LIVE_AXLE_ROLL_DEG, MAX_LIVE_AXLE_ROLL_DEG)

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
    val centerHeightFt: Float,
    val hFlFt: Float,
    val hFrFt: Float,
    val hRlFt: Float,
    val hRrFt: Float,
    val terrainPitchDeg: Float,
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

    // Physical slope in feet (used for hill-climb gravity)
    val physPitchDeg = Math.toDegrees(atan2((hFront - hRear).toDouble(), wheelbaseFt.toDouble())).toFloat()

    // Visual terrain slope (scaled by HEIGHT_WORLD_SCALE / footScale so tires match 4×4 mesh triangles)
    val footScale = EndlessTerrainBuilder.TILE_WORLD_SIZE / terrain.tileSizeFt
    val verticalScaleRatio = EndlessTerrainBuilder.HEIGHT_WORLD_SCALE / footScale
    val visualPitchDeg =
      Math.toDegrees(atan2(((hFront - hRear) * verticalScaleRatio).toDouble(), wheelbaseFt.toDouble())).toFloat()
    val visualRollDeg =
      Math.toDegrees(atan2(((hWorldRight - hWorldLeft) * verticalScaleRatio).toDouble(), trackWidthFt.toDouble())).toFloat()
    val slopeMag = sqrt(physPitchDeg * physPitchDeg + visualRollDeg * visualRollDeg)

    return GroundAttitude(
      centerHeightFt = centerHeightFt,
      hFlFt = hFl,
      hFrFt = hFr,
      hRlFt = hRl,
      hRrFt = hRr,
      terrainPitchDeg = physPitchDeg,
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
