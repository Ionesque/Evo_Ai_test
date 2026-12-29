package com.example.data

import com.example.model.EngineAspiration
import com.example.model.SlipDiffType
import com.example.model.TransferCaseType
import com.example.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Direct port of Terminal Reality's 1999/2000 `SIM.C` 6-DOF rigid-body vehicle physics loop,
 * tuned for the original fixed **30 Hz (`1/30 s`)** simulation step (`DT_THRESHOLD = 30.0f`).
 *
 * Coordinate convention (exact `SIM.C` body frame):
 * - `+Z` forward, `+X` right, `+Y` up
 * - Euler angles `(theta = pitch, phi = roll, psi = yaw)` in radians:
 *   - `theta < 0` tilts nose UP (since `m6 = -sin(theta)`)
 *   - `phi > 0` lifts the `+X` (right) side UP (leans roof left during a right turn)
 *   - `psi > 0` yaws clockwise right (matching `TruckDriveState.headingDeg`)
 * - Mapping to `TruckDrivePhysics` world tile space (`heading 0° = North = -Z`, `90° = East = +X`):
 *   - `simWorldX = +tileX * tileSizeFt`
 *   - `simWorldZ = -tileZ * tileSizeFt`
 *   - `simWorldY = heightFt`
 */
object SimVehicleRigidBody {
  /** Original game's optimal fixed physics timestep: 30 FPS (`1 / 30 s`). */
  const val FIXED_DT_SEC = 1.0f / SimTireModel.DT_THRESHOLD // 0.033333335f
  const val MAX_FRAME_DT_SEC = 0.1f
  const val MAX_STEPS_PER_FRAME = 3

  // SIM.C / SIM.H constants
  private const val GRAVITY = SimMath.GRAVITY_FT_S2 // 32.174 ft/s²
  private const val TEN_MPH = 14.666667f
  private const val ROT_VEL_LIM = 13.0f
  private const val MAX_BODY_FORCE_LBS = 500_000.0f
  private const val GAGE_K = 10.0f
  private const val COORD_THRESHOLD_RAD = 1.05f
  private const val AERO_MOMENT_SPEED_FLOOR = 150.0f
  private const val MECH_WHEEL_DRAG = 500.0f
  private const val BRAKE_ROTATION_STOP = 2500.0f
  private const val IDLE_RPM = SimTireModel.IDLE_RPM

  data class Mat3(
    val m1: Float = 1f,
    val m2: Float = 0f,
    val m3: Float = 0f,
    val m4: Float = 0f,
    val m5: Float = 1f,
    val m6: Float = 0f,
    val m7: Float = 0f,
    val m8: Float = 0f,
    val m9: Float = 1f,
  )

  data class Vec3f(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
  )

  data class TireSimState(
    val compression: Float = 0f,
    val prevCompression: Float = 0f,
    val dampingVel: Float = 0f,
    val onGnd: Boolean = true,
    val slipRatio: Float = 0f,
    val corneringCf: Float = 0f,
    val slipAngle: Float = 0f,
    val springForce: Float = 0f,
    val maxForce: Float = 0f,
    val driveForce: Float = 0f,
    val rotationRate: Float = 0f,
    val theta: Float = 0f,
    val bpos: Vec3f = Vec3f(),
    val bvel: Vec3f = Vec3f(),
    val gvel: Vec3f = Vec3f(),
    val bforce: Vec3f = Vec3f(),
    val surfNormal: Vec3f = Vec3f(0f, 1f, 0f),
    val longAng: Float = 0f,
    val latAng: Float = 0f,
  )

  data class RigidBodyState(
    // World position (ft, SIM.C frame: +X = East, +Y = Up, +Z = North = -tileZ)
    val wPosY: Float = 0f,
    // Euler orientation (radians, SIM.C convention)
    val theta: Float = 0f, // pitch (<0 nose up)
    val phi: Float = 0f, // roll (>0 right side up / leans left)
    val psi: Float = 0f, // yaw (>0 clockwise right)
    // Body angular rates (rad/s)
    val p: Float = 0f, // roll rate
    val q: Float = 0f, // pitch rate
    val r: Float = 0f, // yaw rate
    // Body linear velocity & acceleration (ft/s, ft/s²)
    val bvel: Vec3f = Vec3f(),
    val bacc: Vec3f = Vec3f(),
    // Drivetrain / torque transfer state
    val iniRpm: Float = 0f,
    val rpm: Float = IDLE_RPM,
    val gear: Int = 1, // -1 = Reverse, 0 = Neutral, 1..N = Forward
    val fDeltaTorqueTransfer: Float = 0f,
    val rDeltaTorqueTransfer: Float = 0f,
    val fLeftTirePct: Float = 0.5f,
    val fRightTirePct: Float = 0.5f,
    val rLeftTirePct: Float = 0.5f,
    val rRightTirePct: Float = 0.5f,
    // Steering state (rad)
    val steeringAngleRad: Float = 0f,
    // 4 tires (front right, front left, rear right, rear left — exact SIM.C naming)
    val fRtire: TireSimState = TireSimState(),
    val fLtire: TireSimState = TireSimState(),
    val rRtire: TireSimState = TireSimState(),
    val rLtire: TireSimState = TireSimState(),
    // Last computed inertial velocity (ft/s, SIM.C frame)
    val ivel: Vec3f = Vec3f(),
    // Reference equilibrium height above ground center (ft) for reporting relative verticalPosFt
    val eqHeightAboveGroundFt: Float = 4.0f,
    // Terrain physical pitch/roll underneath the vehicle (rad, SIM.C sign convention)
    val terrainTheta: Float = 0f,
    val terrainPhi: Float = 0f,
    // Per-axle swing angles (rad, clamped to ±faxle.maxangle / ±raxle.maxangle) & body-Y heights
    val frontAxleAngleRad: Float = 0f,
    val rearAxleAngleRad: Float = 0f,
    val frontAxleBposY: Float = -0.70f,
    val rearAxleBposY: Float = -0.70f,
    // Cumulative seconds spent upside-down & immobilized on roof for SIM.C heliTimer auto-righting
    val upsideDownSec: Float = 0f,
  )

  /** Result of sampling terrain height + normal at a world tile location. */
  data class GroundSample(
    val heightFt: Float,
    val normalSim: Vec3f, // Unit normal in SIM.C frame (+X East, +Y Up, +Z North)
    val gripScale: Float,
    val rollingDragScale: Float,
    val groundType: Int,
    val actionFlags: Int,
  )

  /** `SIM.C::genMatrix()` lines 779–801: Euler `(pitch=theta, roll=phi, yaw=psi)` -> rotation matrix. */
  fun genMatrix(pitch: Float, roll: Float, yaw: Float): Mat3 {
    val sp = sin(pitch.toDouble()).toFloat()
    val cp = cos(pitch.toDouble()).toFloat()
    val sb = sin(roll.toDouble()).toFloat()
    val cb = cos(roll.toDouble()).toFloat()
    val sh = sin(yaw.toDouble()).toFloat()
    val ch = cos(yaw.toDouble()).toFloat()
    return Mat3(
      m1 = ch * cb + sh * sp * sb,
      m2 = -ch * sb + sh * sp * cb,
      m3 = sh * cp,
      m4 = sb * cp,
      m5 = cb * cp,
      m6 = -sp,
      m7 = -sh * cb + ch * sp * sb,
      m8 = sb * sh + ch * sp * cb,
      m9 = ch * cp,
    )
  }

  /** Body-to-inertial transform (`SIM.C::xformb2i`). */
  fun xformB2I(v: Vec3f, m: Mat3): Vec3f =
    Vec3f(
      x = v.x * m.m1 + v.y * m.m2 + v.z * m.m3,
      y = v.x * m.m4 + v.y * m.m5 + v.z * m.m6,
      z = v.x * m.m7 + v.y * m.m8 + v.z * m.m9,
    )

  /** Inertial-to-body transform (`SIM.C::xformi2b`, transpose of `Mat3`). */
  fun xformI2B(v: Vec3f, m: Mat3): Vec3f =
    Vec3f(
      x = v.x * m.m1 + v.y * m.m4 + v.z * m.m7,
      y = v.x * m.m2 + v.y * m.m5 + v.z * m.m8,
      z = v.x * m.m3 + v.y * m.m6 + v.z * m.m9,
    )

  private fun dot(a: Vec3f, b: Vec3f): Float = a.x * b.x + a.y * b.y + a.z * b.z

  private fun mag(a: Vec3f): Float = sqrt((a.x * a.x + a.y * a.y + a.z * a.z).toDouble()).toFloat()

  private fun normalize(a: Vec3f): Vec3f {
    val l = mag(a)
    return if (l > 1e-6f) Vec3f(a.x / l, a.y / l, a.z / l) else Vec3f(0f, 1f, 0f)
  }

  /** Compute total vehicle weight (lb) and mass (slugs) per `SIM.C::massnweight()` line 4966. */
  fun totalWeightLbs(profile: TruckPhysicsProfile): Float =
    (profile.dryWeightLbs + profile.fuelWeightLbs + profile.frontAxleWeightLbs + profile.rearAxleWeightLbs).coerceAtLeast(1000f)

  /** Compute equilibrium static spring compression per wheel on flat ground (ft). */
  fun staticSagFt(profile: TruckPhysicsProfile): Float {
    val wTotal = totalWeightLbs(profile)
    val kAvg = 0.5f * (profile.frontSpringRate + profile.rearSpringRate)
    return (wTotal * 0.25f / kAvg.coerceAtLeast(100f)).coerceIn(0.15f, 3.0f)
  }

  /**
   * Build the equilibrium resting rigid-body state on top of terrain at `(groundCenterFt, physPitchDeg, physRollDeg, headingDeg)`.
   */
  fun createRestingState(
    profile: TruckPhysicsProfile,
    groundCenterFt: Float,
    headingDeg: Float,
    terrainPitchDeg: Float,
    terrainRollDeg: Float,
    gearIndex: Int = 1,
  ): RigidBodyState {
    val totalW = totalWeightLbs(profile)
    val fStatic = ((totalW * 0.25f) / profile.frontSpringRate.coerceAtLeast(100f)).coerceIn(0f, profile.frontMaxCompressionFt)
    val rStatic = ((totalW * 0.25f) / profile.rearSpringRate.coerceAtLeast(100f)).coerceIn(0f, profile.rearMaxCompressionFt)
    val sagAvg = 0.5f * (fStatic + rStatic)
    val fAxleY = profile.frontAxleStaticYFt
    val rAxleY = profile.rearAxleStaticYFt
    val axleYAvg = 0.5f * (fAxleY + rAxleY)
    val eqHeight = max(0.5f, abs(axleYAvg) + profile.tireRadiusFt - sagAvg)

    // In SIM.C, nose up (+terrainPitchDeg) corresponds to theta < 0; right side up (+terrainRollDeg) corresponds to phi > 0.
    val theta = -terrainPitchDeg * SimMath.DEG_TO_RAD
    val phi = terrainRollDeg * SimMath.DEG_TO_RAD
    val psi = SimMath.wrap2Pi(headingDeg * SimMath.DEG_TO_RAD)

    val halfWb = profile.wheelbaseFt * 0.5f
    val halfTw = profile.trackWidthFt * 0.5f
    val fTire = TireSimState(compression = fStatic, prevCompression = fStatic, bpos = Vec3f(halfTw, fAxleY + fStatic, halfWb))
    val flTire = TireSimState(compression = fStatic, prevCompression = fStatic, bpos = Vec3f(-halfTw, fAxleY + fStatic, halfWb))
    val rTire = TireSimState(compression = rStatic, prevCompression = rStatic, bpos = Vec3f(halfTw, rAxleY + rStatic, -halfWb))
    val rlTire = TireSimState(compression = rStatic, prevCompression = rStatic, bpos = Vec3f(-halfTw, rAxleY + rStatic, -halfWb))

    return RigidBodyState(
      wPosY = groundCenterFt + eqHeight,
      theta = theta,
      phi = phi,
      psi = psi,
      gear = gearIndex,
      fRtire = fTire,
      fLtire = flTire,
      rRtire = rTire,
      rLtire = rlTire,
      eqHeightAboveGroundFt = eqHeight,
      terrainTheta = theta,
      terrainPhi = phi,
      frontAxleBposY = fAxleY + fStatic,
      rearAxleBposY = rAxleY + rStatic,
    )
  }

  /**
   * Synchronize a `RigidBodyState` when a caller constructs or copies `TruckDriveState` directly
   * with modified `headingDeg` or `speedFtPerSec` (e.g., tests or resets).
   */
  fun syncFromExternalState(
    existing: RigidBodyState?,
    profile: TruckPhysicsProfile,
    groundCenterFt: Float,
    headingDeg: Float,
    speedFtPerSec: Float,
    gearIndex: Int,
    terrainPitchDeg: Float,
    terrainRollDeg: Float,
    wheelSteerDeg: Float,
    wheelSpinDeg: Float,
  ): RigidBodyState {
    if (existing != null) return existing
    val resting =
      createRestingState(
        profile = profile,
        groundCenterFt = groundCenterFt,
        headingDeg = headingDeg,
        terrainPitchDeg = terrainPitchDeg,
        terrainRollDeg = terrainRollDeg,
        gearIndex = gearIndex,
      )
    val spinRad = SimMath.wrapPi(wheelSpinDeg * SimMath.DEG_TO_RAD)
    return resting.copy(
      bvel = Vec3f(0f, 0f, speedFtPerSec),
      steeringAngleRad = wheelSteerDeg * SimMath.DEG_TO_RAD,
      fRtire = resting.fRtire.copy(theta = spinRad),
      fLtire = resting.fLtire.copy(theta = spinRad),
      rRtire = resting.rRtire.copy(theta = spinRad),
      rLtire = resting.rLtire.copy(theta = spinRad),
    )
  }

  /** Output of one fixed 30 Hz `SIM.C` rigid-body step. */
  data class StepResult(
    val body: RigidBodyState,
    val dTileX: Float,
    val dTileZ: Float,
    val isBraking: Boolean,
    val inOpenWater: Boolean,
    val turboBoost: Float,
    val centerGroundSample: GroundSample,
  )

  /**
   * Execute **one exact 30 Hz (`dt = 1/30 s`)** `SIM.C::vehiclesimulation()` step.
   */
  fun step30Hz(
    prev: RigidBodyState,
    profile: TruckPhysicsProfile,
    tileX: Float,
    tileZ: Float,
    tileSizeFt: Float,
    throttleInput: Float,
    brakeReverseInput: Float,
    steerInput: Float,
    lowRange: Boolean,
    prevTurboBoost: Float,
    waterHeightFt: Float?,
    hasActiveWaterPlane: Boolean,
    onFrozenWater: Boolean,
    sampleGround: (sampleTileX: Float, sampleTileZ: Float) -> GroundSample,
    dt: Float = FIXED_DT_SEC,
  ): StepResult {
    val throttleCmd = throttleInput.coerceIn(0f, 1f)
    val brakeRevCmd = brakeReverseInput.coerceIn(0f, 1f)
    val steerCmd = steerInput.coerceIn(-1f, 1f)

    val weight = totalWeightLbs(profile)
    val mass = (weight / GRAVITY).coerceAtLeast(35f)
    val sm = genMatrix(prev.theta, prev.phi, prev.psi)

    val gearCount = profile.forwardGearRatios.size.coerceAtLeast(1)
    var gear = prev.gear.let { if (it > gearCount) gearCount else if (it == 0) 1 else it }
    val effectiveLowRange = lowRange && profile.hasLowRange
    val transferMult = if (effectiveLowRange) profile.lowRangeMultiplier else 1.0f

    // Determine forward/reverse automatic engagement from pedal commands & body Z velocity
    val wantReverseDrive = brakeRevCmd > 0.05f && throttleCmd < 0.05f && prev.bvel.z <= 2.5f
    val brakingForward = brakeRevCmd > 0.05f && prev.bvel.z > 2.5f
    val brakingReverse = throttleCmd > 0.05f && prev.bvel.z < -2.5f
    val isBraking =
      brakingForward ||
        brakingReverse ||
        (brakeRevCmd > 0.05f && throttleCmd < 0.05f && prev.bvel.z > -1.0f)

    if (wantReverseDrive) {
      gear = -1
    } else if (gear < 0 && throttleCmd > 0.05f && prev.bvel.z >= -2.5f) {
      gear = 1
    }

    val activeThrottle =
      when {
        wantReverseDrive -> brakeRevCmd
        brakingReverse -> 0f
        else -> throttleCmd
      }
    val brakePct =
      when {
        brakingForward -> brakeRevCmd
        brakingReverse -> throttleCmd
        else -> 0f
      }

    // Smooth steering angle up to SIM.C STEERING_LIMIT_RAD * steeringScaler ratio
    val maxSteerRad =
      (SimTireModel.STEERING_LIMIT_RAD * (profile.steeringScaler / 0.40f).coerceIn(0.65f, 1.45f))
        .coerceIn(0.28f, 0.72f)
    val targetSteerRad = steerCmd * maxSteerRad
    val steerBlend = (12.0f * dt).coerceIn(0.15f, 1.0f)
    val steeringAngle = prev.steeringAngleRad + (targetSteerRad - prev.steeringAngleRad) * steerBlend

    // Tire static geometry in body frame (+X right, +Y up, +Z forward)
    val halfWb = profile.wheelbaseFt * 0.5f
    val halfTw = profile.trackWidthFt * 0.5f
    val fStaticAxleY = profile.frontAxleStaticYFt
    val rStaticAxleY = profile.rearAxleStaticYFt
    val avgStaticAxleY = 0.5f * (fStaticAxleY + rStaticAxleY)
    val radius = profile.tireRadiusFt
    val cgOffset = Vec3f(profile.cgOffsetXFt, profile.cgOffsetYFt, profile.cgOffsetZFt)

    val fMaxCompr = profile.frontMaxCompressionFt.coerceIn(0.35f, 3.0f)
    val rMaxCompr = profile.rearMaxCompressionFt.coerceIn(0.35f, 3.0f)
    val fStaticSag = ((weight * 0.25f) / profile.frontSpringRate.coerceAtLeast(100f)).coerceIn(0f, fMaxCompr)
    val rStaticSag = ((weight * 0.25f) / profile.rearSpringRate.coerceAtLeast(100f)).coerceIn(0f, rMaxCompr)

    // ------------------------------------------------------------------
    // 1. Sample 4-corner terrain height & surface normal (SIM.C axle_compression + bodyaxiscompression)
    // ------------------------------------------------------------------
    val centerSample = sampleGround(tileX, tileZ)
    val inOpenWater =
      !onFrozenWater &&
        hasActiveWaterPlane &&
        waterHeightFt != null &&
        centerSample.heightFt < waterHeightFt - 0.35f

    val rho = if (inOpenWater) SimTireModel.RHO_WATER else SimTireModel.RHO_AIR

    // Static contact positions for the 4 corners relative to body origin (bottom of tire = staticAxleY - radius)
    val staticContactFR = Vec3f(halfTw, fStaticAxleY - radius, halfWb)
    val staticContactFL = Vec3f(-halfTw, fStaticAxleY - radius, halfWb)
    val staticContactRR = Vec3f(halfTw, rStaticAxleY - radius, -halfWb)
    val staticContactRL = Vec3f(-halfTw, rStaticAxleY - radius, -halfWb)

    // Chassis & undercarriage scrape points (exact .TRK sc[1..12] or fallback belly frame rails)
    val bodyX = (halfTw * 0.85f).coerceAtLeast(1.8f)
    val frontZ = halfWb + 1.6f
    val rearZ = -halfWb - 1.6f
    val lowerBodyY = max(0.45f, avgStaticAxleY + radius * 0.85f)
    val midBodyY = lowerBodyY + 1.9f
    val roofY = lowerBodyY + 4.2f
    val bellyY = max(0.05f, avgStaticAxleY + radius * 0.55f)
    val scrapePoints =
      if (profile.collisionPoints.isNotEmpty()) {
        profile.collisionPoints.map { Vec3f(it.x, it.y, it.z) }.toTypedArray()
      } else {
        arrayOf(
          Vec3f(-bodyX, lowerBodyY, frontZ), // 1: left front bumper
          Vec3f(bodyX, lowerBodyY, frontZ), // 2: right front bumper
          Vec3f(-bodyX, midBodyY, frontZ), // 3: left hood
          Vec3f(bodyX, midBodyY, frontZ), // 4: right hood
          Vec3f(-bodyX * 0.75f, roofY, halfWb * 0.35f), // 5: left front cab roof
          Vec3f(bodyX * 0.75f, roofY, halfWb * 0.35f), // 6: right front cab roof
          Vec3f(-bodyX, roofY, -halfWb * 0.25f), // 7: left rear cab roof
          Vec3f(bodyX, roofY, -halfWb * 0.25f), // 8: right rear cab roof
          Vec3f(-bodyX, midBodyY, rearZ), // 9: left tailgate
          Vec3f(bodyX, midBodyY, rearZ), // 10: right tailgate
          Vec3f(-bodyX, lowerBodyY, rearZ), // 11: left rear bumper
          Vec3f(bodyX, lowerBodyY, rearZ), // 12: right rear bumper
          Vec3f(-bodyX * 0.80f, bellyY, halfWb * 0.45f), // 13: FL belly skid
          Vec3f(bodyX * 0.80f, bellyY, halfWb * 0.45f), // 14: FR belly skid
          Vec3f(-bodyX * 0.80f, bellyY, -halfWb * 0.45f), // 15: RL belly skid
          Vec3f(bodyX * 0.80f, bellyY, -halfWb * 0.45f), // 16: RR belly skid
        )
      }

    data class CornerSampleResult(
      val sample: GroundSample,
      val bpos: Vec3f,
      val compr: Float,
      val rawCompr: Float,
      val prevCompr: Float,
      val dampVel: Float,
      val onGnd: Boolean,
      val isFront: Boolean = true,
      val maxCompr: Float = 1.25f,
    )

    fun evaluateCornerAt(
      staticContact: Vec3f,
      prevCompr: Float,
      evalTileX: Float,
      evalTileZ: Float,
      evalWPosY: Float,
      evalSm: Mat3,
      isFront: Boolean = true,
    ): CornerSampleResult {
      val maxComp = if (isFront) fMaxCompr else rMaxCompr
      val ipos = xformB2I(staticContact, evalSm)
      val cTileX = evalTileX + ipos.x / tileSizeFt
      val cTileZ = evalTileZ - ipos.z / tileSizeFt // SIM.C +Z maps to -tileZ
      val gs = sampleGround(cTileX, cTileZ)
      val tireBottomY = evalWPosY + ipos.y
      val vc = gs.heightFt - tireBottomY
      val bodyUp = Vec3f(evalSm.m2, evalSm.m5, evalSm.m8)
      val cosTheta = dot(gs.normalSim, bodyUp)
      // SIM.C::bodyaxiscompression(): project vertical depth onto terrain normal & body up when reasonably upright
      val rawCompr =
        if (vc > 0f && cosTheta > 0.15f) {
          (vc * gs.normalSim.y) / cosTheta.coerceAtLeast(0.35f)
        } else {
          0f
        }
      // Strict .TRK per-axle maxcompr limit (SIM.C::axle_repo() lines 8174–8200)
      val clampedCompr = rawCompr.coerceIn(0f, maxComp)
      val bY = staticContact.y + radius + clampedCompr
      val bpos = Vec3f(staticContact.x, bY, staticContact.z)
      // SIM.C lines 8099 & 8300: damping_velocity = (prevCompression - newCompression) / dt
      val dampVel = ((prevCompr - clampedCompr) / dt).coerceIn(-25f, 25f)
      return CornerSampleResult(
        sample = gs,
        bpos = bpos,
        compr = clampedCompr,
        rawCompr = rawCompr,
        prevCompr = prevCompr,
        dampVel = dampVel,
        onGnd = rawCompr > 0.0f,
        isFront = isFront,
        maxCompr = maxComp,
      )
    }

    data class AxleGeometryResult(
      val right: CornerSampleResult,
      val left: CornerSampleResult,
      val angleRad: Float,
      val bposY: Float,
      val excessPush: Float,
    )

    // Implements SIM.C::axle_repo() (lines 8092–8315) using exact .TRK maxangle (radians), swingradius, and spring_arm
    fun applyAxleGeometry(
      r: CornerSampleResult,
      l: CornerSampleResult,
      staticAxleY: Float,
      maxComp: Float,
      maxAngleRad: Float,
      rSpringArm: Float,
      lSpringArm: Float,
      rPrevCompr: Float,
      lPrevCompr: Float,
      prevAngleRad: Float,
    ): AxleGeometryResult {
      val halfWidth = profile.tireWidthFt * 0.5f
      val rSwing = sqrt((abs(r.bpos.x) + halfWidth) * (abs(r.bpos.x) + halfWidth) + radius * radius)
      val lSwing = sqrt((abs(l.bpos.x) + halfWidth) * (abs(l.bpos.x) + halfWidth) + radius * radius)

      val rawR = max(0f, r.rawCompr)
      val rawL = max(0f, l.rawCompr)
      val angleRad =
        if (rawR > 0f || rawL > 0f) {
          val ratio =
            if (rawR + rawL > 0f) {
              (rawR - rawL) / (lSwing + rSwing).coerceAtLeast(1.0f)
            } else if (rawR > 0f) {
              rawR / rSwing.coerceAtLeast(0.5f)
            } else {
              -(rawL / lSwing.coerceAtLeast(0.5f))
            }
          kotlin.math.atan(ratio.toDouble()).toFloat().coerceIn(-maxAngleRad, maxAngleRad)
        } else {
          prevAngleRad * 0.85f
        }

      val clampedR = rawR.coerceIn(0f, maxComp)
      val clampedL = rawL.coerceIn(0f, maxComp)
      val sinA = sin(angleRad.toDouble()).toFloat()
      val avgC = 0.5f * (clampedR + clampedL)
      val geomR = if (r.onGnd) (avgC + rSpringArm * sinA).coerceIn(0f, maxComp) else 0f
      val geomL = if (l.onGnd) (avgC + lSpringArm * sinA).coerceIn(0f, maxComp) else 0f
      val finalR = if (r.onGnd) max(clampedR, geomR).coerceIn(0f, maxComp) else 0f
      val finalL = if (l.onGnd) max(clampedL, geomL).coerceIn(0f, maxComp) else 0f
      val bposY = staticAxleY + 0.5f * (finalR + finalL)

      val maxSwingDiff = (lSwing + rSwing) * kotlin.math.tan(maxAngleRad.toDouble()).toFloat()
      val angleExcess = max(0f, abs(rawR - rawL) - maxSwingDiff)
      val excessPush = max(max(max(0f, rawR - maxComp), max(0f, rawL - maxComp)), angleExcess * 0.5f)

      val outR =
        r.copy(
          compr = finalR,
          bpos = Vec3f(r.bpos.x, staticAxleY + finalR, r.bpos.z),
          dampVel = ((rPrevCompr - finalR) / dt).coerceIn(-25f, 25f),
        )
      val outL =
        l.copy(
          compr = finalL,
          bpos = Vec3f(l.bpos.x, staticAxleY + finalL, l.bpos.z),
          dampVel = ((lPrevCompr - finalL) / dt).coerceIn(-25f, 25f),
        )
      return AxleGeometryResult(outR, outL, angleRad, bposY, excessPush)
    }

    var curTileX = tileX
    var curTileZ = tileZ
    var curWPosY = prev.wPosY
    var curBvel = prev.bvel

    // Pre-step safety pass (only triggers if external state/teleport placed wheels deeper than exact per-axle maxcompr)
    repeat(3) {
      val preFR = evaluateCornerAt(staticContactFR, prev.fRtire.compression, curTileX, curTileZ, curWPosY, sm, true)
      val preFL = evaluateCornerAt(staticContactFL, prev.fLtire.compression, curTileX, curTileZ, curWPosY, sm, true)
      val preRR = evaluateCornerAt(staticContactRR, prev.rRtire.compression, curTileX, curTileZ, curWPosY, sm, false)
      val preRL = evaluateCornerAt(staticContactRL, prev.rLtire.compression, curTileX, curTileZ, curWPosY, sm, false)
      val corners = arrayOf(preFR, preFL, preRR, preRL)
      var worst: CornerSampleResult? = null
      var maxExcess = 0.002f
      for (c in corners) {
        val ex = c.rawCompr - c.maxCompr
        if (ex > maxExcess) {
          maxExcess = ex
          worst = c
        }
      }
      if (worst == null) return@repeat
      val sn = worst.sample.normalSim
      val bodyUp = Vec3f(sm.m2, sm.m5, sm.m8)
      val pushDist = maxExcess * dot(sn, bodyUp).coerceIn(0.5f, 1.0f)
      curWPosY += sn.y * pushDist
      curTileX += (sn.x * pushDist) / tileSizeFt
      curTileZ -= (sn.z * pushDist) / tileSizeFt
      val ivelPre = xformB2I(curBvel, sm)
      val vn = dot(ivelPre, sn)
      if (vn < 0f) {
        val clampedIvel = Vec3f(
          ivelPre.x - sn.x * vn * 1.02f,
          ivelPre.y - sn.y * vn * 1.02f,
          ivelPre.z - sn.z * vn * 1.02f,
        )
        curBvel = xformI2B(clampedIvel, sm)
      }
    }

    val rawFR = evaluateCornerAt(staticContactFR, prev.fRtire.compression, curTileX, curTileZ, curWPosY, sm, true)
    val rawFL = evaluateCornerAt(staticContactFL, prev.fLtire.compression, curTileX, curTileZ, curWPosY, sm, true)
    val rawRR = evaluateCornerAt(staticContactRR, prev.rRtire.compression, curTileX, curTileZ, curWPosY, sm, false)
    val rawRL = evaluateCornerAt(staticContactRL, prev.rLtire.compression, curTileX, curTileZ, curWPosY, sm, false)
    val frontAxle =
      applyAxleGeometry(
        r = rawFR,
        l = rawFL,
        staticAxleY = fStaticAxleY,
        maxComp = fMaxCompr,
        maxAngleRad = profile.frontMaxAngleRad,
        rSpringArm = profile.frontRightSpringArm,
        lSpringArm = profile.frontLeftSpringArm,
        rPrevCompr = prev.fRtire.compression,
        lPrevCompr = prev.fLtire.compression,
        prevAngleRad = prev.frontAxleAngleRad,
      )
    val rearAxle =
      applyAxleGeometry(
        r = rawRR,
        l = rawRL,
        staticAxleY = rStaticAxleY,
        maxComp = rMaxCompr,
        maxAngleRad = profile.rearMaxAngleRad,
        rSpringArm = profile.rearRightSpringArm,
        lSpringArm = profile.rearLeftSpringArm,
        rPrevCompr = prev.rRtire.compression,
        lPrevCompr = prev.rLtire.compression,
        prevAngleRad = prev.rearAxleAngleRad,
      )
    val cFR = frontAxle.right
    val cFL = frontAxle.left
    val cRR = rearAxle.right
    val cRL = rearAxle.left

    // Terrain physical pitch & roll underneath the vehicle (in SIM.C radians)
    val hFrontAvg = 0.5f * (cFR.sample.heightFt + cFL.sample.heightFt)
    val hRearAvg = 0.5f * (cRR.sample.heightFt + cRL.sample.heightFt)
    val hRightAvg = 0.5f * (cFR.sample.heightFt + cRR.sample.heightFt)
    val hLeftAvg = 0.5f * (cFL.sample.heightFt + cRL.sample.heightFt)
    val terrainTheta = -atan2((hFrontAvg - hRearAvg).toDouble(), profile.wheelbaseFt.toDouble()).toFloat()
    val terrainPhi = atan2((hRightAvg - hLeftAvg).toDouble(), profile.trackWidthFt.toDouble()).toFloat()

    // ------------------------------------------------------------------
    // 2. tirevelocity() -> tirevelcalc() (SIM.C lines 8045–8083)
    // ------------------------------------------------------------------
    fun calcTireVel(bpos: Vec3f, onGnd: Boolean): Vec3f {
      val ax = bpos.x
      val ay = bpos.y - radius
      val az = bpos.z
      val vx = curBvel.x + (if (!onGnd) -ay * prev.p else 0f) + az * prev.r
      val vy = curBvel.y + (if (!onGnd) -az * prev.q + ax * prev.p else 0f)
      val vz = curBvel.z + (if (!onGnd) ay * prev.q else 0f) - ax * prev.r
      return Vec3f(vx, vy, vz)
    }

    val tvFR = calcTireVel(cFR.bpos, cFR.onGnd)
    val tvFL = calcTireVel(cFL.bpos, cFL.onGnd)
    val tvRR = calcTireVel(cRR.bpos, cRR.onGnd)
    val tvRL = calcTireVel(cRL.bpos, cRL.onGnd)

    // ------------------------------------------------------------------
    // 3. enginecalc() autoshift (SIM.C lines 5541–5698)
    // ------------------------------------------------------------------
    val activeGearRatioPre =
      if (gear < 0) -profile.reverseGearRatio
      else profile.forwardGearRatios[(gear - 1).coerceIn(0, gearCount - 1)]
    val finalRatio = profile.effectiveFinalDrive * transferMult
    val curMph = abs(SimMath.fpsToMph(curBvel.z))
    val upShiftMph = SimTireModel.shiftSpeedMph(radius, profile.upshiftRpm, activeGearRatioPre, finalRatio)
    val dnShiftMph = SimTireModel.shiftSpeedMph(radius, profile.downshiftRpm, activeGearRatioPre, finalRatio)
    val allAir = !cFR.onGnd && !cFL.onGnd && !cRR.onGnd && !cRL.onGnd
    if (gear > 0 && !wantReverseDrive && !allAir) {
      if ((prev.rpm >= profile.upshiftRpm && curMph >= upShiftMph * 0.85f) || (prev.rpm >= profile.redlineRpm * 0.94f && curMph > 2f)) {
        if (gear < gearCount) {
          gear += 1
        }
      } else if (prev.rpm < profile.downshiftRpm && curMph <= dnShiftMph * 1.05f && gear > 1) {
        gear -= 1
      }
    }
    val activeGearRatio =
      if (gear < 0) -profile.reverseGearRatio
      else profile.forwardGearRatios[(gear - 1).coerceIn(0, gearCount - 1)]

    // Engine aspiration boost
    val targetBoost =
      when (profile.aspiration) {
        EngineAspiration.TURBOCHARGED -> (activeThrottle * ((prev.rpm / profile.redlineRpm).coerceIn(0f, 1f))).coerceIn(0f, 1f)
        EngineAspiration.SUPERCHARGED -> activeThrottle
        EngineAspiration.NATURALLY_ASPIRATED -> 0f
      }
    val nextTurboBoost =
      when (profile.aspiration) {
        EngineAspiration.TURBOCHARGED ->
          prevTurboBoost + (targetBoost - prevTurboBoost) * (3.2f * dt).coerceIn(0.05f, 1f)
        EngineAspiration.SUPERCHARGED -> targetBoost
        EngineAspiration.NATURALLY_ASPIRATED -> 0f
      }
    val aspirationMult =
      when (profile.aspiration) {
        EngineAspiration.TURBOCHARGED -> 0.88f + 0.34f * nextTurboBoost
        EngineAspiration.SUPERCHARGED -> 1.0f + 0.22f * nextTurboBoost
        EngineAspiration.NATURALLY_ASPIRATED -> 1.0f
      }

    // ------------------------------------------------------------------
    // 4. forcecalc(): massnweight() + aeroforcecalc() (SIM.C lines 4616–4984)
    // ------------------------------------------------------------------
    var bforceX = -(weight * sm.m4)
    var bforceY = -(weight * sm.m5)
    var bforceZ = -(weight * sm.m6)

    // Aerodynamic forces (note SIM.C keeps aeroforce negative to resist motion)
    val dragX = 0.5f * rho * profile.refAreaSideSqFt * curBvel.x * abs(curBvel.x) * profile.cy
    val dragY = 0.5f * rho * profile.refAreaPlanformSqFt * curBvel.y * abs(curBvel.y) * profile.cl
    val dragZ = 0.5f * rho * profile.refAreaFrontalSqFt * curBvel.z * abs(curBvel.z) * profile.dragCoeff
    val aeroForce = Vec3f(-dragX, -dragY, -dragZ)
    bforceX -= dragX
    bforceY -= dragY
    bforceZ -= dragZ

    // Straight-line lateral anti-slide damping (prevents unintended residual crabbing after turns)
    if (abs(steeringAngle) < 0.05f && abs(prev.r) < 0.25f) {
      val latDampFactor = (1.5f * dt).coerceIn(0.02f, 0.35f)
      curBvel = Vec3f(
        x = curBvel.x * (1.0f - latDampFactor),
        y = curBvel.y,
        z = curBvel.z,
      )
    }
    val bvelMag = mag(curBvel)

    // ------------------------------------------------------------------
    // 5. suspensionforce(): maxtireforce() (SIM.C lines 7223–7283)
    //    + brakeBalance CF adjustment (SIM.C lines 3547–3559)
    // ------------------------------------------------------------------
    fun calcMaxTireForce(
      c: CornerSampleResult,
      springRate: Float,
      dampingCf: Float,
      baseTireCf: Float,
      isFront: Boolean,
    ): Pair<Float, Float> {
      val maxComp = if (isFront) fMaxCompr else rMaxCompr
      var springF = c.compr * springRate
      var effectiveTireCf = baseTireCf
      if (brakePct > 0.3f) {
        if (isFront && profile.brakeBalance < 0.5f) {
          val reduction = (1.0f - (profile.brakeBalance / 0.5f)) * brakePct
          effectiveTireCf = (baseTireCf * (1.0f - reduction)).coerceAtLeast(baseTireCf * 0.35f)
        } else if (!isFront && profile.brakeBalance >= 0.5f) {
          val reduction = (2.0f * (profile.brakeBalance - 0.5f)) * brakePct
          effectiveTireCf = (baseTireCf * (1.0f - reduction)).coerceAtLeast(baseTireCf * 0.35f)
        }
      }
      val maxF =
        if (c.onGnd) {
          val springWorld = xformB2I(Vec3f(0f, springF, 0f), sm)
          val normalF = max(0f, dot(springWorld, c.sample.normalSim))
          val maxCf = (c.sample.gripScale * effectiveTireCf).coerceAtLeast(0.15f)
          normalF * maxCf
        } else {
          0f
        }
      springF -= c.dampVel * dampingCf
      if (springF < 0f) springF = 0f
      val springCap = max(weight * 3.5f, springRate * maxComp * 2.5f)
      if (springF > springCap) springF = springCap
      return springF to maxF
    }

    val (fRSpring, fRMaxF) = calcMaxTireForce(cFR, profile.frontSpringRate, profile.frontDampingCf, profile.frontRightTireCF, true)
    val (fLSpring, fLMaxF) = calcMaxTireForce(cFL, profile.frontSpringRate, profile.frontDampingCf, profile.frontLeftTireCF, true)
    val (rRSpring, rRMaxF) = calcMaxTireForce(cRR, profile.rearSpringRate, profile.rearDampingCf, profile.rearRightTireCF, false)
    val (rLSpring, rLMaxF) = calcMaxTireForce(cRL, profile.rearSpringRate, profile.rearDampingCf, profile.rearLeftTireCF, false)
    val totalMaxForce = fRMaxF + fLMaxF + rRMaxF + rLMaxF

    // ------------------------------------------------------------------
    // 6. Center differential torque split (SIM.C lines 6793–6880)
    // ------------------------------------------------------------------
    var fDelta = prev.fDeltaTorqueTransfer
    var rDelta = prev.rDeltaTorqueTransfer
    val baseFrontPct = if (profile.isFourWheelDrive) profile.frontTorquePct else 0f
    val baseRearPct = if (profile.isFourWheelDrive) profile.rearTorquePct else 1f
    val oneAxleAir = ((!cFL.onGnd && !cFR.onGnd) || (!cRL.onGnd && !cRR.onGnd)) && abs(curBvel.z) < 2.0f
    if (profile.isFourWheelDrive && (profile.transferCaseType == TransferCaseType.AWD_LSD || oneAxleAir)) {
      val fSlipAvg = 0.5f * (prev.fLtire.slipRatio + prev.fRtire.slipRatio)
      val rSlipAvg = 0.5f * (prev.rLtire.slipRatio + prev.rRtire.slipRatio)
      if (abs(fSlipAvg - rSlipAvg) > 30f) {
        val fCur = baseFrontPct + fDelta
        val rCur = baseRearPct + rDelta
        if (fSlipAvg > rSlipAvg) {
          if (fCur > 0f && rCur < 1f) {
            rDelta += 0.1f
            fDelta -= 0.1f
          }
        } else {
          if (fCur < 1f && rCur > 0f) {
            rDelta -= 0.1f
            fDelta += 0.1f
          }
        }
      } else {
        fDelta = 0f
        rDelta = 0f
      }
    } else {
      fDelta = 0f
      rDelta = 0f
    }
    val fTorquePct1 = (baseFrontPct + fDelta).coerceIn(0f, 1f)
    val rTorquePct1 = (baseRearPct + rDelta).coerceIn(0f, 1f)

    // ------------------------------------------------------------------
    // 7. tireforcelong() + slipping() + RPM update (SIM.C lines 7462–7895)
    // ------------------------------------------------------------------
    val transInertia = SimVehicleDefaults.gearInertiaForGearIndex(gear, profile.gearInertias)
    val effInertia = SimTireModel.effectiveInertia(activeGearRatio, finalRatio, transInertia)
    val slipRatioAve =
      0.25f * (prev.fLtire.slipRatio + prev.fRtire.slipRatio + prev.rLtire.slipRatio + prev.rRtire.slipRatio)

    // Compute engine RPM (SIM.C lines 7500–7577) without false redline fuel-cut traps under wheelspin
    val iniRpm = prev.iniRpm * 0.97f
    val driveRpm =
      abs((curBvel.z * 60f * activeGearRatio * finalRatio) / (SimMath.TWO_PI_F * radius))
    val rpmDueSlipR =
      (slipRatioAve * 60f * activeGearRatio * finalRatio) / SimMath.TWO_PI_F
    var targetRpm = abs(driveRpm + rpmDueSlipR) + iniRpm
    if (allAir) {
      targetRpm = max(targetRpm, activeThrottle * profile.redlineRpm)
      val mechDrag = (MECH_WHEEL_DRAG + brakePct * BRAKE_ROTATION_STOP) * dt
      targetRpm = max(0f, targetRpm - mechDrag)
    }
    targetRpm = targetRpm.coerceIn(IDLE_RPM, profile.redlineRpm + 250f)
    var nextRpm = prev.rpm + (targetRpm - prev.rpm) * (GAGE_K * dt).coerceIn(0.15f, 1.0f)
    val frictionDragTorque = if (activeThrottle < 0.05f) profile.engineFrictionCf * nextRpm else 0f
    val rawEngineTorque =
      max(0f, profile.sampleEngineTorque(nextRpm) * activeThrottle * aspirationMult - frictionDragTorque) *
        (1f - profile.drivetrainPctLoss.coerceIn(0f, 0.85f))
    val engineTorque: Float
    if (nextRpm >= profile.redlineRpm) {
      val acceleratingInGear = activeGearRatio != 0f && (curBvel.z / activeGearRatio) > 0f
      val canUpshiftHigher = gear in 1 until gearCount
      engineTorque =
        when {
          !acceleratingInGear -> rawEngineTorque
          // True drivetrain over-rev (in top gear or past road speed) cuts fuel; wheelspin-only over-rev modulates traction cleanly
          !canUpshiftHigher || driveRpm >= profile.redlineRpm -> 0f
          else -> rawEngineTorque * 0.40f
        }
      val cutFloor = max(profile.redlineRpm - 250f, min(profile.redlineRpm - 25f, profile.upshiftRpm + 25f))
      nextRpm = cutFloor
    } else {
      engineTorque = rawEngineTorque
    }
    nextRpm = nextRpm.coerceIn(IDLE_RPM, profile.redlineRpm)

    // Gravity vector for low-speed static friction clamp (`SIM.C` lines 6889, 7705, 7951)
    val gravForceVec = Vec3f(0f, weight, 0f)

    data class LongOut(
      val fx: Float,
      val fz: Float,
      val gvel: Vec3f,
      val longAng: Float,
      val latAng: Float,
      val unitLong: Vec3f,
      val unitLat: Vec3f,
      val driveForce: Float,
      val slipRatio: Float,
      val rotRate: Float,
      val wheelTheta: Float,
    )

    val waterDragMult = if (inOpenWater) 2.4f else 1.0f

    fun calcTireLong(
      c: CornerSampleResult,
      tvel: Vec3f,
      prevTire: TireSimState,
      steerAng: Float,
      maxF: Float,
      axlePct: Float,
      tirePct: Float,
    ): LongOut {
      val csang = cos(steerAng.toDouble()).toFloat()
      val ssang = sin(steerAng.toDouble()).toFloat()
      // Tire-to-ground tilt angles (`SIM.C::tiretogndangles()` lines 3834–3850)
      val bNorm = xformI2B(c.sample.normalSim, sm)
      val longAng = SimMath.simAtan2(bNorm.z, bNorm.y.coerceAtLeast(0.1f)).coerceIn(-0.6f, 0.6f)
      val latAng = SimMath.simAtan2(bNorm.x, bNorm.y.coerceAtLeast(0.1f)).coerceIn(-0.6f, 0.6f)
      val unitLong = xformB2I(Vec3f(bNorm.x, -bNorm.z, bNorm.y), sm)
      val unitLat = xformB2I(Vec3f(bNorm.y, -bNorm.x, bNorm.z), sm)

      val zgndVel = tvel.z * cos(longAng.toDouble()).toFloat() - tvel.y * sin(longAng.toDouble()).toFloat()
      val xgndVel = tvel.x * cos(latAng.toDouble()).toFloat() - tvel.y * sin(latAng.toDouble()).toFloat()
      val gvelZ = zgndVel * csang + xgndVel * ssang
      val gvelX = xgndVel * csang - zgndVel * ssang

      var rawDrive =
        if (profile.isFourWheelDrive) {
          (engineTorque / radius) * activeGearRatio * finalRatio * axlePct * tirePct
        } else {
          // 2WD: rear axle only
          if (axlePct > 0f) (engineTorque / radius) * activeGearRatio * finalRatio * tirePct else 0f
        }
      if (wantReverseDrive) {
        // Modulate reverse speed smoothly when holding brake/reverse from stop
        rawDrive *= (0.55f + 0.45f * activeThrottle)
      }

      val maxCf = (c.sample.gripScale * profile.tireCorneringGrip).coerceAtLeast(0.15f)
      val nextSlip =
        SimTireModel.stepSlipRatio(
          prevSlipRatio = prevTire.slipRatio,
          rawDriveForce = rawDrive,
          maxForce = maxF.coerceAtLeast(1f),
          maxCF = maxCf,
          bodySpeedMag = bvelMag,
          effInertia = effInertia,
          onGround = c.onGnd,
          dtSec = dt,
        )

      if (!c.onGnd) {
        val rotRate =
          if (activeGearRatio != 0f && nextRpm > IDLE_RPM) {
            (nextRpm * SimMath.TWO_PI_F) / (60f * activeGearRatio * finalRatio)
          } else {
            prevTire.rotationRate * 0.9f
          }
        return LongOut(
          fx = 0f,
          fz = 0f,
          gvel = Vec3f(gvelX, 0f, gvelZ),
          longAng = longAng,
          latAng = latAng,
          unitLong = unitLong,
          unitLat = unitLat,
          driveForce = rawDrive,
          slipRatio = nextSlip,
          rotRate = rotRate,
          wheelTheta = SimMath.wrapPi(prevTire.theta + rotRate * dt),
        )
      }

      // Brake + rolling resistance (SIM.C line 7497)
      val rollResist = SimTireModel.ROLL_RESIST * c.sample.rollingDragScale * waterDragMult
      val coastExtra = if (activeThrottle < 0.02f && brakePct < 0.02f) 0.025f else 0f
      var zgndForce =
        ((brakePct * profile.maxBrakeForcePct * SimTireModel.MAX_LONG_FORCE_PCT) + rollResist + coastExtra) * maxF
      if (gvelZ > 0f) zgndForce = -zgndForce

      // Low-speed static friction clamp (`SIM.C` lines 7702–7739) stops cleanly without jitter
      var driveForce = rawDrive
      if (bvelMag < TEN_MPH) {
        val longProj = if (totalMaxForce > 1e-4f) dot(unitLong, gravForceVec) * (maxF / totalMaxForce) else 0f
        var flim = (-gvelZ / dt) * mass * (if (totalMaxForce > 1e-4f) maxF / totalMaxForce else 0f)
        if (flim >= 0f) {
          if (flim != 0f) {
            flim += longProj
            if (zgndForce > flim) zgndForce = flim
          } else {
            flim += longProj
            if (abs(zgndForce) >= abs(flim) && zgndForce != 0f) {
              zgndForce *= (flim / zgndForce)
            }
          }
        } else {
          flim += longProj
          if (zgndForce < flim) zgndForce = flim
        }
      }

      // Cap total longitudinal force to ±MAX_LONG_FORCE_PCT * max_force (SIM.C lines 7743–7754)
      val maxLong = SimTireModel.MAX_LONG_FORCE_PCT * maxF
      val sumLong = zgndForce + driveForce
      if (sumLong > maxLong) {
        driveForce -= (sumLong - maxLong)
      } else if (sumLong < -maxLong) {
        driveForce -= (sumLong + maxLong)
      }
      zgndForce += driveForce

      // Rotate tire-frame longitudinal force back into body frame
      val fx = zgndForce * ssang
      val fz = zgndForce * csang
      val rotRate = SimTireModel.wheelSpinOmegaRadPerSec(gvelZ, radius, nextSlip)
      val nextWheelTheta = SimMath.wrapPi(prevTire.theta + rotRate * dt)

      return LongOut(
        fx = fx,
        fz = fz,
        gvel = Vec3f(gvelX, 0f, gvelZ),
        longAng = longAng,
        latAng = latAng,
        unitLong = unitLong,
        unitLat = unitLat,
        driveForce = rawDrive,
        slipRatio = nextSlip,
        rotRate = rotRate,
        wheelTheta = nextWheelTheta,
      )
    }

    val fAxleDrivePct = if (profile.isFourWheelDrive) fTorquePct1 else 0f
    val rAxleDrivePct = if (profile.isFourWheelDrive) rTorquePct1 else 1f
    val longFR = calcTireLong(cFR, tvFR, prev.fRtire, steeringAngle, fRMaxF, fAxleDrivePct, prev.fRightTirePct)
    val longFL = calcTireLong(cFL, tvFL, prev.fLtire, steeringAngle, fLMaxF, fAxleDrivePct, prev.fLeftTirePct)

    // Update front differential left/right torque split (SIM.C deltaTorqueTrans)
    val (nextFLPct, nextFRPct) =
      SimTireModel.deltaTorqueTransfer(
        slipDiffTypeCode = profile.frontSlipDiffType.toSimCode(),
        leftSlipRatio = longFL.slipRatio,
        rightSlipRatio = longFR.slipRatio,
        leftForceZ = longFL.fz,
        rightForceZ = longFR.fz,
        prevLeftPct = prev.fLeftTirePct,
        prevRightPct = prev.fRightTirePct,
      )

    val longRR = calcTireLong(cRR, tvRR, prev.rRtire, 0f, rRMaxF, rAxleDrivePct, prev.rRightTirePct)
    val longRL = calcTireLong(cRL, tvRL, prev.rLtire, 0f, rLMaxF, rAxleDrivePct, prev.rLeftTirePct)

    val (nextRLPct, nextRRPct) =
      SimTireModel.deltaTorqueTransfer(
        slipDiffTypeCode = profile.rearSlipDiffType.toSimCode(),
        leftSlipRatio = longRL.slipRatio,
        rightSlipRatio = longRR.slipRatio,
        leftForceZ = longRL.fz,
        rightForceZ = longRR.fz,
        prevLeftPct = prev.rLeftTirePct,
        prevRightPct = prev.rRightTirePct,
      )

    // ------------------------------------------------------------------
    // 8. tireforcelat() (SIM.C lines 7898–8014)
    // ------------------------------------------------------------------
    data class LatOut(
      val fx: Float,
      val fz: Float,
      val slipAngle: Float,
      val corneringCf: Float,
    )

    fun calcTireLat(
      c: CornerSampleResult,
      longRes: LongOut,
      steerAng: Float,
      maxF: Float,
    ): LatOut {
      if (!c.onGnd) return LatOut(0f, 0f, 0f, 0f)
      val csang = cos(steerAng.toDouble()).toFloat()
      val ssang = sin(steerAng.toDouble()).toFloat()

      val slipAngle = SimTireModel.slipAngleSafe(longRes.gvel.x, longRes.gvel.z)
      val corneringCf = SimTireModel.slipLookup(slipAngle)
      var xgndForce = maxF * corneringCf

      // Low-speed lateral anti-jitter clamp (`SIM.C` lines 7950–7988)
      val latProj = if (totalMaxForce > 1e-4f) dot(longRes.unitLat, gravForceVec) * (maxF / totalMaxForce) else 0f
      xgndForce += latProj
      if (bvelMag < TEN_MPH) {
        if (abs(xgndForce) > maxF && abs(xgndForce) > 1e-4f) {
          xgndForce *= (maxF / abs(xgndForce))
        }
        var flim = (-longRes.gvel.x / dt) * mass * (if (totalMaxForce > 1e-4f) maxF / totalMaxForce else 0f)
        if (flim >= 0f) {
          if (flim != 0f) {
            flim += latProj
            if (xgndForce > flim) xgndForce = flim
          } else {
            flim += latProj
            if (abs(xgndForce) >= abs(flim) && xgndForce != 0f) {
              xgndForce *= (flim / xgndForce)
            }
          }
        } else {
          flim += latProj
          if (xgndForce < flim) xgndForce = flim
        }
      }

      return LatOut(
        fx = xgndForce * csang,
        fz = -xgndForce * ssang,
        slipAngle = slipAngle,
        corneringCf = corneringCf,
      )
    }

    val latFR = calcTireLat(cFR, longFR, steeringAngle, fRMaxF)
    val latFL = calcTireLat(cFL, longFL, steeringAngle, fLMaxF)
    val latRR = calcTireLat(cRR, longRR, 0f, rRMaxF)
    val latRL = calcTireLat(cRL, longRL, 0f, rLMaxF)

    // ------------------------------------------------------------------
    // 9. tireforcelimits() (SIM.C lines 7285–7460)
    // ------------------------------------------------------------------
    fun finalizeTireForce(
      c: CornerSampleResult,
      longRes: LongOut,
      latRes: LatOut,
      springF: Float,
    ): Vec3f {
      var fx = longRes.fx + latRes.fx
      var fz = longRes.fz + latRes.fz
      var fy: Float
      val cosLon = cos(longRes.longAng.toDouble()).toFloat()
      val sinLon = sin(longRes.longAng.toDouble()).toFloat()
      val cosLat = cos(longRes.latAng.toDouble()).toFloat()
      val sinLat = sin(longRes.latAng.toDouble()).toFloat()

      fy = fz * sinLon + fx * sinLat
      fz *= cosLon
      fx *= cosLat

      if (c.onGnd && springF > 0f) {
        val sn = c.sample.normalSim
        val forceWorld = xformB2I(Vec3f(0f, springF * sn.y, 0f), sm)
        // Clamp >= 0 so an extreme tilt angle never pulls the truck downward into terrain
        val proj = max(0f, dot(forceWorld, sn))
        val springBody = xformI2B(Vec3f(sn.x * proj, sn.y * proj, sn.z * proj), sm)
        fx += springBody.x
        fy += springBody.y
        fz += springBody.z
      }
      return Vec3f(fx, fy, fz)
    }

    val bfFR = finalizeTireForce(cFR, longFR, latFR, fRSpring)
    val bfFL = finalizeTireForce(cFL, longFL, latFL, fLSpring)
    val bfRR = finalizeTireForce(cRR, longRR, latRR, rRSpring)
    val bfRL = finalizeTireForce(cRL, longRL, latRL, rLSpring)

    val totalLatForce = bfFR.x + bfFL.x + bfRR.x + bfRL.x
    val totalLongForce = bfFR.z + bfFL.z + bfRR.z + bfRL.z

    // ------------------------------------------------------------------
    // 10. aeromoment() (SIM.C lines 4772–4836) — dynamic pressure floor keeps angular rates rock solid
    // ------------------------------------------------------------------
    val qDyn = max(0.5f * rho * dot(curBvel, curBvel), 0.5f * SimTireModel.RHO_AIR * AERO_MOMENT_SPEED_FLOOR * AERO_MOMENT_SPEED_FLOOR)
    val aeroLength = 2.0f * halfWb
    var pitchMoment = profile.cmq * prev.q * (profile.refAreaPlanformSqFt * aeroLength) * qDyn
    var rollMoment = profile.clp * prev.p * (profile.refAreaSideSqFt * aeroLength) * qDyn
    var yawMoment = profile.cnr * prev.r * (profile.refAreaSideSqFt * aeroLength) * qDyn

    // ------------------------------------------------------------------
    // 11. scrapepointforce() (SIM.C lines 5016–5206) + forcesummation() (lines 2647–2699)
    // ------------------------------------------------------------------
    var gndXForce = 0f
    var gndYForce = 0f
    var gndZForce = 0f
    var gndPitchMom = 0f
    var gndRollMom = 0f
    var gndYawMom = 0f
    var bodyScrapeCount = 0

    for (spBody in scrapePoints) {
      val spI = xformB2I(spBody, sm)
      val spTileX = curTileX + spI.x / tileSizeFt
      val spTileZ = curTileZ - spI.z / tileSizeFt
      val gs = sampleGround(spTileX, spTileZ)
      val depthVert = gs.heightFt - (curWPosY + spI.y)
      val depthNorm = depthVert * gs.normalSim.y
      if (depthNorm > -0.05f) {
        bodyScrapeCount++
        val sn = gs.normalSim
        // Point velocity in body frame: curBvel + omega x spBody
        val vPtB =
          Vec3f(
            x = curBvel.x - spBody.y * prev.p + spBody.z * prev.r,
            y = curBvel.y - spBody.z * prev.q + spBody.x * prev.p,
            z = curBvel.z + spBody.y * prev.q - spBody.x * prev.r,
          )
        val vPtI = xformB2I(vPtB, sm)
        val vn = dot(vPtI, sn)
        val fn = (max(0f, depthNorm) * weight * 1.15f + max(0f, -vn) * mass * 6.5f).coerceAtMost(weight * 2.5f)
        if (fn > 0f) {
          val vTanI = Vec3f(vPtI.x - sn.x * vn, vPtI.y - sn.y * vn, vPtI.z - sn.z * vn)
          val vTanMag = mag(vTanI)
          val scrapeCf = 0.55f * gs.gripScale
          val maxStopF = (vTanMag / dt) * mass * 0.45f
          val fTanMag = min(fn * scrapeCf, maxStopF)
          val invTan = if (vTanMag > 1e-4f) fTanMag / vTanMag else 0f
          val fTotalI =
            Vec3f(
              x = sn.x * fn - vTanI.x * invTan,
              y = sn.y * fn - vTanI.y * invTan,
              z = sn.z * fn - vTanI.z * invTan,
            )
          val fTotalB = xformI2B(fTotalI, sm)
          gndXForce += fTotalB.x
          gndYForce += fTotalB.y
          gndZForce += fTotalB.z
          // SIM.C::gndforcexfersum() lines 5828–5833
          val dx = spBody.x - cgOffset.x
          val dy = spBody.y - cgOffset.y
          val dz = spBody.z - cgOffset.z
          gndPitchMom += fTotalB.z * dy - fTotalB.y * dz
          gndRollMom += fTotalB.y * dx - fTotalB.x * dy
          gndYawMom += fTotalB.x * dz - fTotalB.z * dx
        }
      }
    }

    bforceX += totalLatForce + gndXForce
    bforceY += bfFR.y + bfFL.y + bfRR.y + bfRL.y + gndYForce
    bforceZ += totalLongForce + gndZForce

    val fMag = mag(Vec3f(bforceX, bforceY, bforceZ))
    if (fMag > MAX_BODY_FORCE_LBS) {
      val s = MAX_BODY_FORCE_LBS / fMag
      bforceX *= s
      bforceY *= s
      bforceZ *= s
    }

    // ------------------------------------------------------------------
    // 12. momentsum() (SIM.C lines 2708–2800)
    // ------------------------------------------------------------------
    pitchMoment += gndPitchMom + aeroForce.y * cgOffset.z - aeroForce.z * cgOffset.y
    rollMoment += gndRollMom + aeroForce.x * cgOffset.y - aeroForce.y * cgOffset.x
    yawMoment += gndYawMom - aeroForce.x * cgOffset.z + aeroForce.z * cgOffset.x

    val frontAxleBposY = frontAxle.bposY
    val rearAxleBposY = rearAxle.bposY
    val tiresBpos = arrayOf(cFR.bpos, cFL.bpos, cRR.bpos, cRL.bpos)
    val tiresBf = arrayOf(bfFR, bfFL, bfRR, bfRL)
    val axleYByTire = floatArrayOf(frontAxleBposY, frontAxleBposY, rearAxleBposY, rearAxleBposY)
    for (i in 0 until 4) {
      val bp = tiresBpos[i]
      val bf = tiresBf[i]
      val dyPitch = bp.y - cgOffset.y
      val dyRoll = axleYByTire[i] - cgOffset.y
      val dx = bp.x - cgOffset.x
      val dz = bp.z - cgOffset.z
      val rollSign = if (dyRoll > 0f) -1f else 1f
      pitchMoment += bf.z * dyPitch - bf.y * dz
      rollMoment += -bf.x * rollSign * dyRoll + bf.y * dx
      yawMoment += bf.x * dz - bf.z * dx
    }

    // Gentle sway-bar roll damping (only when tires are loaded on ground, never in mid-air or inverted)
    if (cFR.onGnd || cFL.onGnd || cRR.onGnd || cRL.onGnd) {
      val rollDelta = SimMath.wrapPi(prev.phi - prev.terrainPhi)
      val antiRollStiffness = profile.springRateAvg * halfTw * halfTw * 0.6f
      val antiRollDamping = (profile.frontDampingCf + profile.rearDampingCf) * halfTw * halfTw * 0.8f
      rollMoment -= (antiRollStiffness * rollDelta + antiRollDamping * prev.p)
    }

    // ------------------------------------------------------------------
    // 13. acceleration() (SIM.C lines 2808–2859)
    // ------------------------------------------------------------------
    val ixx = profile.ixx.coerceAtLeast(500f)
    val iyy = profile.iyy.coerceAtLeast(500f)
    val izz = profile.izz.coerceAtLeast(500f)

    val qDot = ((pitchMoment / iyy) + ((izz - ixx) / iyy) * prev.r * prev.p).coerceIn(-ROT_VEL_LIM, ROT_VEL_LIM)
    val pDot = ((rollMoment / ixx) + ((iyy - izz) / ixx) * prev.q * prev.r).coerceIn(-ROT_VEL_LIM, ROT_VEL_LIM)
    val rDot = ((yawMoment / izz) + ((ixx - iyy) / izz) * prev.p * prev.q).coerceIn(-ROT_VEL_LIM, ROT_VEL_LIM)

    val bacc =
      Vec3f(
        x = (bforceX / mass) + prev.p * curBvel.y - prev.r * curBvel.z,
        y = (bforceY / mass) + prev.q * curBvel.z - prev.p * curBvel.x,
        z = (bforceZ / mass) + prev.r * curBvel.x - prev.q * curBvel.y,
      )

    // ------------------------------------------------------------------
    // 14. velocity() — symplectic Euler (SIM.C lines 2868–2887)
    // ------------------------------------------------------------------
    var nextP = (prev.p + pDot * dt).coerceIn(-ROT_VEL_LIM, ROT_VEL_LIM)
    var nextQ = (prev.q + qDot * dt).coerceIn(-ROT_VEL_LIM, ROT_VEL_LIM)
    var nextR = (prev.r + rDot * dt).coerceIn(-ROT_VEL_LIM, ROT_VEL_LIM)
    var nextBvel =
      Vec3f(
        x = curBvel.x + bacc.x * dt,
        y = curBvel.y + bacc.y * dt,
        z = curBvel.z + bacc.z * dt,
      )

    // ------------------------------------------------------------------
    // 15. positionSet() (SIM.C lines 2896–3052)
    // ------------------------------------------------------------------
    var ivel = xformB2I(nextBvel, sm)
    // Prevent micro-creep/drift when resting on gentle ground with no input
    val slopeSin = sqrt((1f - centerSample.normalSim.y * centerSample.normalSim.y).coerceAtLeast(0f))
    if (activeThrottle < 0.02f && brakePct < 0.02f && mag(ivel) < 0.25f && slopeSin < 0.1f && !allAir) {
      nextBvel = Vec3f(0f, 0f, 0f)
      ivel = Vec3f(0f, 0f, 0f)
      nextP = 0f
      nextQ = 0f
      nextR = 0f
    }

    var postTileX = curTileX + (ivel.x * dt) / tileSizeFt
    var postTileZ = curTileZ - (ivel.z * dt) / tileSizeFt // SIM.C +Z = North = -tileZ
    var nextWPosY = curWPosY + ivel.y * dt

    // ------------------------------------------------------------------
    // 16. orientation() with gimbal-lock re-orthogonalization (SIM.C lines 3061–3163)
    // ------------------------------------------------------------------
    var nextTheta = prev.theta
    var nextPhi = prev.phi
    var nextPsi = prev.psi
    val sp = sin(nextTheta.toDouble()).toFloat()
    val cp = cos(nextTheta.toDouble()).toFloat()
    val sb = sin(nextPhi.toDouble()).toFloat()
    val cb = cos(nextPhi.toDouble()).toFloat()

    if (abs(nextTheta) > COORD_THRESHOLD_RAD) {
      val cm = sm
      val thetaDot = nextQ
      val phiDot = nextP
      val psiDot = nextR
      val dTheta = thetaDot * dt
      val dPhi = phiDot * dt
      val dPsi = psiDot * dt
      val dMat = genMatrix(dTheta, dPhi, dPsi)
      val temp = (dMat.m9 * cm.m6) + (dMat.m3 * cm.m4) + (dMat.m6 * cm.m5)
      nextTheta = SimMath.simAsin(-temp)
      val cosT = cos(nextTheta.toDouble()).toFloat()
      if (abs(cosT) > 1e-4f) {
        val ny1 = (dMat.m9 * cm.m9) + (dMat.m3 * cm.m7) + (dMat.m6 * cm.m8)
        val ny2 = (dMat.m9 * cm.m3) + (dMat.m3 * cm.m1) + (dMat.m6 * cm.m2)
        nextPsi = SimMath.simAtan2(ny2 / cosT, ny1 / cosT)
        val nr1 = (dMat.m8 * cm.m6) + (dMat.m2 * cm.m4) + (dMat.m5 * cm.m5)
        val nr2 = (dMat.m7 * cm.m6) + (dMat.m1 * cm.m4) + (dMat.m4 * cm.m5)
        nextPhi = SimMath.simAtan2(nr2 / cosT, nr1 / cosT)
      }
    } else {
      val safeCp = if (abs(cp) < 0.05f) if (cp >= 0f) 0.05f else -0.05f else cp
      val thetaDot = nextQ * cb - nextR * sb
      val phiDot = nextP + (nextQ * sb * sp + nextR * cb * sp) / safeCp
      val psiDot = (nextQ * sb + nextR * cb) / safeCp
      nextTheta += thetaDot * dt
      nextPhi += phiDot * dt
      nextPsi += psiDot * dt
    }
    nextTheta = SimMath.wrapPi(nextTheta)
    nextPhi = SimMath.wrapPi(nextPhi)
    nextPsi = SimMath.wrap2Pi(nextPsi)

    // ------------------------------------------------------------------
    // 17. Post-integration reposition2() (axle_repo), reposition1() (chassis scrape),
    //     and stackvelocitycancel() (SIM.C::xfermatrixgen() lines 3771–3776, 5278–5435, 8226–8315)
    // ------------------------------------------------------------------
    var nextSm = genMatrix(nextTheta, nextPhi, nextPsi)

    // 17a. reposition2() / axle_repo(): enforce exact .TRK per-axle maxcompr & maxangle (SIM.C lines 8174–8291)
    repeat(3) {
      val pFR = evaluateCornerAt(staticContactFR, cFR.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = true)
      val pFL = evaluateCornerAt(staticContactFL, cFL.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = true)
      val pRR = evaluateCornerAt(staticContactRR, cRR.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = false)
      val pRL = evaluateCornerAt(staticContactRL, cRL.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = false)
      val corners = arrayOf(pFR, pFL, pRR, pRL)
      var worst: CornerSampleResult? = null
      var maxExcess = 0.002f
      for (c in corners) {
        val ex = c.rawCompr - c.maxCompr
        if (ex > maxExcess) {
          maxExcess = ex
          worst = c
        }
      }
      if (worst == null) return@repeat
      val sn = worst.sample.normalSim
      val bodyUp = Vec3f(nextSm.m2, nextSm.m5, nextSm.m8)
      // SIM.C lines 8270–8275: project remaining compression along surfNormal for full pushback
      val pushDist = maxExcess * dot(sn, bodyUp).coerceIn(0.5f, 1.0f)
      nextWPosY += sn.y * pushDist
      postTileX += (sn.x * pushDist) / tileSizeFt
      postTileZ -= (sn.z * pushDist) / tileSizeFt

      // stackvelocitycancel() — immediately cancel inward velocity directed into terrain normal
      val curIvel = xformB2I(nextBvel, nextSm)
      val vn = dot(curIvel, sn)
      if (vn < 0f) {
        val cancelled =
          Vec3f(
            curIvel.x - sn.x * vn,
            curIvel.y - sn.y * vn,
            curIvel.z - sn.z * vn,
          )
        nextBvel = xformI2B(cancelled, nextSm)
        ivel = cancelled
      }
    }

    // 17b. reposition1(): keep all 16 chassis & belly scrape points above terrain
    var postBodyScrapeHit = false
    repeat(3) {
      var worstDepth = 0.002f
      var worstSn = Vec3f(0f, 1f, 0f)
      var found = false
      for (spBody in scrapePoints) {
        val spI = xformB2I(spBody, nextSm)
        val gs = sampleGround(postTileX + spI.x / tileSizeFt, postTileZ - spI.z / tileSizeFt)
        val depthVert = gs.heightFt - (nextWPosY + spI.y)
        val depthNorm = depthVert * gs.normalSim.y
        if (depthNorm > worstDepth) {
          worstDepth = depthNorm
          worstSn = gs.normalSim
          found = true
          postBodyScrapeHit = true
        }
      }
      if (!found) return@repeat
      nextWPosY += worstSn.y * worstDepth
      postTileX += (worstSn.x * worstDepth) / tileSizeFt
      postTileZ -= (worstSn.z * worstDepth) / tileSizeFt
      val curIvel = xformB2I(nextBvel, nextSm)
      val vn = dot(curIvel, worstSn)
      if (vn < 0f) {
        val cancelled =
          Vec3f(
            curIvel.x - worstSn.x * vn * 1.06f,
            curIvel.y - worstSn.y * vn * 1.06f,
            curIvel.z - worstSn.z * vn * 1.06f,
          )
        nextBvel = xformI2B(cancelled, nextSm)
        ivel = cancelled
      }
      nextP *= 0.88f
      nextQ *= 0.88f
      nextR *= 0.92f
    }

    // Final post-reposition corner states clamped via axle_repo() for next frame's damping & telemetry
    var postRawFR = evaluateCornerAt(staticContactFR, cFR.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = true)
    var postRawFL = evaluateCornerAt(staticContactFL, cFL.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = true)
    var postRawRR = evaluateCornerAt(staticContactRR, cRR.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = false)
    var postRawRL = evaluateCornerAt(staticContactRL, cRL.compr, postTileX, postTileZ, nextWPosY, nextSm, isFront = false)

    var postTerrainTheta =
      -atan2((0.5f * (postRawFR.sample.heightFt + postRawFL.sample.heightFt) - 0.5f * (postRawRR.sample.heightFt + postRawRL.sample.heightFt)).toDouble(), profile.wheelbaseFt.toDouble()).toFloat()
    var postTerrainPhi =
      atan2((0.5f * (postRawFR.sample.heightFt + postRawRR.sample.heightFt) - 0.5f * (postRawFL.sample.heightFt + postRawRL.sample.heightFt)).toDouble(), profile.trackWidthFt.toDouble()).toFloat()

    // 17c. SIM.C::positionSet() heliTimer auto-recovery if truck ends up upside-down & stalled on its roof
    val anyWheelOnGndPost = postRawFR.onGnd || postRawFL.onGnd || postRawRR.onGnd || postRawRL.onGnd
    var nextUpsideDownSec =
      if (nextSm.m5 < 0.15f && !anyWheelOnGndPost && (postBodyScrapeHit || bodyScrapeCount > 0) && mag(nextBvel) < 12f) {
        prev.upsideDownSec + dt
      } else {
        0f
      }
    if (nextUpsideDownSec >= 1.5f) {
      val postCenter = sampleGround(postTileX, postTileZ)
      nextTheta = postTerrainTheta
      nextPhi = postTerrainPhi
      nextP = 0f
      nextQ = 0f
      nextR = 0f
      nextBvel = Vec3f(0f, 0f, 0f)
      ivel = Vec3f(0f, 0f, 0f)
      nextWPosY = postCenter.heightFt + prev.eqHeightAboveGroundFt + 0.5f
      nextSm = genMatrix(nextTheta, nextPhi, nextPsi)
      postRawFR = evaluateCornerAt(staticContactFR, fStaticSag, postTileX, postTileZ, nextWPosY, nextSm, isFront = true)
      postRawFL = evaluateCornerAt(staticContactFL, fStaticSag, postTileX, postTileZ, nextWPosY, nextSm, isFront = true)
      postRawRR = evaluateCornerAt(staticContactRR, rStaticSag, postTileX, postTileZ, nextWPosY, nextSm, isFront = false)
      postRawRL = evaluateCornerAt(staticContactRL, rStaticSag, postTileX, postTileZ, nextWPosY, nextSm, isFront = false)
      nextUpsideDownSec = 0f
    }

    val postFrontAxle =
      applyAxleGeometry(
        r = postRawFR,
        l = postRawFL,
        staticAxleY = fStaticAxleY,
        maxComp = fMaxCompr,
        maxAngleRad = profile.frontMaxAngleRad,
        rSpringArm = profile.frontRightSpringArm,
        lSpringArm = profile.frontLeftSpringArm,
        rPrevCompr = cFR.compr,
        lPrevCompr = cFL.compr,
        prevAngleRad = frontAxle.angleRad,
      )
    val postRearAxle =
      applyAxleGeometry(
        r = postRawRR,
        l = postRawRL,
        staticAxleY = rStaticAxleY,
        maxComp = rMaxCompr,
        maxAngleRad = profile.rearMaxAngleRad,
        rSpringArm = profile.rearRightSpringArm,
        lSpringArm = profile.rearLeftSpringArm,
        rPrevCompr = cRR.compr,
        lPrevCompr = cRL.compr,
        prevAngleRad = rearAxle.angleRad,
      )
    val postFR = postFrontAxle.right
    val postFL = postFrontAxle.left
    val postRR = postRearAxle.right
    val postRL = postRearAxle.left

    val finalIvel = xformB2I(nextBvel, nextSm)
    val dTileX = postTileX - tileX
    val dTileZ = postTileZ - tileZ

    val nextBody =
      RigidBodyState(
        wPosY = nextWPosY,
        theta = nextTheta,
        phi = nextPhi,
        psi = nextPsi,
        p = nextP,
        q = nextQ,
        r = nextR,
        bvel = nextBvel,
        bacc = bacc,
        iniRpm = iniRpm,
        rpm = nextRpm,
        gear = gear,
        fDeltaTorqueTransfer = fDelta,
        rDeltaTorqueTransfer = rDelta,
        fLeftTirePct = nextFLPct,
        fRightTirePct = nextFRPct,
        rLeftTirePct = nextRLPct,
        rRightTirePct = nextRRPct,
        steeringAngleRad = steeringAngle,
        fRtire =
          TireSimState(
            compression = postFR.compr,
            prevCompression = cFR.compr,
            dampingVel = cFR.dampVel,
            onGnd = postFR.onGnd,
            slipRatio = longFR.slipRatio,
            corneringCf = latFR.corneringCf,
            slipAngle = latFR.slipAngle,
            springForce = fRSpring,
            maxForce = fRMaxF,
            driveForce = longFR.driveForce,
            rotationRate = longFR.rotRate,
            theta = longFR.wheelTheta,
            bpos = postFR.bpos,
            bvel = tvFR,
            gvel = longFR.gvel,
            bforce = bfFR,
            surfNormal = postFR.sample.normalSim,
            longAng = longFR.longAng,
            latAng = longFR.latAng,
          ),
        fLtire =
          TireSimState(
            compression = postFL.compr,
            prevCompression = cFL.compr,
            dampingVel = cFL.dampVel,
            onGnd = postFL.onGnd,
            slipRatio = longFL.slipRatio,
            corneringCf = latFL.corneringCf,
            slipAngle = latFL.slipAngle,
            springForce = fLSpring,
            maxForce = fLMaxF,
            driveForce = longFL.driveForce,
            rotationRate = longFL.rotRate,
            theta = longFL.wheelTheta,
            bpos = postFL.bpos,
            bvel = tvFL,
            gvel = longFL.gvel,
            bforce = bfFL,
            surfNormal = postFL.sample.normalSim,
            longAng = longFL.longAng,
            latAng = longFL.latAng,
          ),
        rRtire =
          TireSimState(
            compression = postRR.compr,
            prevCompression = cRR.compr,
            dampingVel = cRR.dampVel,
            onGnd = postRR.onGnd,
            slipRatio = longRR.slipRatio,
            corneringCf = latRR.corneringCf,
            slipAngle = latRR.slipAngle,
            springForce = rRSpring,
            maxForce = rRMaxF,
            driveForce = longRR.driveForce,
            rotationRate = longRR.rotRate,
            theta = longRR.wheelTheta,
            bpos = postRR.bpos,
            bvel = tvRR,
            gvel = longRR.gvel,
            bforce = bfRR,
            surfNormal = postRR.sample.normalSim,
            longAng = longRR.longAng,
            latAng = longRR.latAng,
          ),
        rLtire =
          TireSimState(
            compression = postRL.compr,
            prevCompression = cRL.compr,
            dampingVel = cRL.dampVel,
            onGnd = postRL.onGnd,
            slipRatio = longRL.slipRatio,
            corneringCf = latRL.corneringCf,
            slipAngle = latRL.slipAngle,
            springForce = rLSpring,
            maxForce = rLMaxF,
            driveForce = longRL.driveForce,
            rotationRate = longRL.rotRate,
            theta = longRL.wheelTheta,
            bpos = postRL.bpos,
            bvel = tvRL,
            gvel = longRL.gvel,
            bforce = bfRL,
            surfNormal = postRL.sample.normalSim,
            longAng = longRL.longAng,
            latAng = longRL.latAng,
          ),
        ivel = finalIvel,
        eqHeightAboveGroundFt = prev.eqHeightAboveGroundFt,
        terrainTheta = postTerrainTheta,
        terrainPhi = postTerrainPhi,
        frontAxleAngleRad = postFrontAxle.angleRad,
        rearAxleAngleRad = postRearAxle.angleRad,
        frontAxleBposY = postFrontAxle.bposY,
        rearAxleBposY = postRearAxle.bposY,
        upsideDownSec = nextUpsideDownSec,
      )

    return StepResult(
      body = nextBody,
      dTileX = dTileX,
      dTileZ = dTileZ,
      isBraking = isBraking,
      inOpenWater = inOpenWater,
      turboBoost = nextTurboBoost,
      centerGroundSample = centerSample,
    )
  }

  private fun SlipDiffType.toSimCode(): Int =
    when (this) {
      SlipDiffType.OPEN -> 1
      SlipDiffType.LIMITED_SLIP -> 2
      SlipDiffType.SPOOL,
      SlipDiffType.SELECTABLE,
      SlipDiffType.BRAKE_TRACTION_CONTROL -> 0
    }
}
