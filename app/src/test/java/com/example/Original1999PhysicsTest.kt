package com.example

import com.example.data.GroundTypes
import com.example.data.SimAntenna
import com.example.data.SimAntennaState
import com.example.data.SimBox3D
import com.example.data.SimBoxTypes
import com.example.data.SimDriverHead
import com.example.data.SimDriverHeadState
import com.example.data.SimLight
import com.example.data.SimMath
import com.example.data.SimTireModel
import com.example.data.SimTruckSpecs
import com.example.data.SimVehicleDefaults
import com.example.data.SimVehicleRigidBody
import com.example.data.SimWeather
import com.example.data.SkidList
import com.example.data.SkidMarkTracker
import com.example.data.TruckAssemblyResult
import com.example.data.TruckDriveInput
import com.example.data.TruckDrivePhysics
import com.example.data.TruckLightingState
import com.example.data.TruckPhysicsProfile
import com.example.model.EngineAspiration
import com.example.model.EvoModel3D
import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.SlipDiffType
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TerrainSurfaceMode
import com.example.model.TimeOfDay
import com.example.model.TrackCollisionBox
import com.example.model.TrackTerrainData
import com.example.model.TransferCaseType
import com.example.model.TruckDetailLevel
import com.example.model.Vec3
import com.example.model.WeatherType
import com.example.parser.EvoSitTrackParser
import com.example.parser.TrackAndTruckParser
import com.example.render.EndlessTerrainBuilder
import com.example.render.TerrainSplineProcessor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Original1999PhysicsTest {

  private fun makeSyntheticTrack(gridSize: Int = 16, waterHeightFt: Float? = null): EvoTrackData {
    val heights = FloatArray(gridSize * gridSize)
    var minH = Float.POSITIVE_INFINITY
    var maxH = Float.NEGATIVE_INFINITY
    for (z in 0 until gridSize) {
      for (x in 0 until gridSize) {
        val h = 10f + 4f * kotlin.math.sin(x * 0.55f) + 3f * kotlin.math.cos(z * 0.55f)
        heights[z * gridSize + x] = h
        if (h < minH) minH = h
        if (h > maxH) maxH = h
      }
    }
    val terrain =
      TrackTerrainData(
        gridSize = gridSize,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = minH,
        maxHeightFt = maxH,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    return EvoTrackData(
      name = "Test",
      formatLabel = "Test",
      heightmapName = null,
      groundTextureName = null,
      skyboxName = null,
      sunColor = null,
      fogColor = null,
      fogDistance = null,
      terrainGridSize = gridSize,
      terrainScaleXZ = 32f,
      terrainScaleY = 1f,
      heights = heights,
      hasRealHeightmap = true,
      placedObjects = emptyList(),
      waypoints = emptyList(),
      metadataPairs = emptyList(),
      terrainData = terrain,
      sitVersion = 3,
      waterHeightFt = waterHeightFt,
    )
  }

  @Test
  fun simMath_wrapAndClampedInverseTrig() {
    assertEquals(0f, SimMath.wrapPi(SimMath.TWO_PI_F * 3f), 1e-4f)
    assertTrue(SimMath.wrapPi(4.0f) in -SimMath.PI_F..SimMath.PI_F)
    assertTrue(SimMath.wrap2Pi(-0.5f) in 0f..SimMath.TWO_PI_F)
    assertEquals(SimMath.PI_OVER_TWO_F, SimMath.simAsin(5f), 1e-4f)
    assertEquals(-SimMath.PI_OVER_TWO_F, SimMath.simAsin(-5f), 1e-4f)
    assertEquals(0f, SimMath.simAcos(5f), 1e-4f)
    assertEquals(SimMath.PI_F, SimMath.simAcos(-5f), 1e-4f)
    assertEquals(SimMath.PI_F, SimMath.simAtan2(0f, -1f), 1e-4f)
    assertEquals(0f, SimMath.simAtan2(0f, 1f), 1e-4f)
    assertEquals(SimMath.PI_OVER_TWO_F, SimMath.simAtan2(2f, 0f), 1e-4f)
    assertEquals(-SimMath.PI_OVER_TWO_F, SimMath.simAtan2(-2f, 0f), 1e-4f)
  }

  @Test
  fun groundCpp_uvInsetAndClrMasking() {
    assertEquals(0.025f / 256f, EndlessTerrainBuilder.computeAtlasUvInset(256, 3), 1e-7f)
    assertEquals(2f / 256f, EndlessTerrainBuilder.computeAtlasUvInset(64, 1), 1e-7f)
    assertEquals(8f / 256f, EndlessTerrainBuilder.computeAtlasUvInset(64, 3), 1e-7f)

    val grid = 16
    val rawBytes = ByteArray(grid * grid * 2)
    val clrBytes = ByteArray(grid * grid * 2)
    // Encode value 0x3025 (rotation/flag upper nibble 0x3 + texture index 0x025)
    for (i in 0 until grid * grid) {
      clrBytes[i * 2] = 0x25.toByte()
      clrBytes[i * 2 + 1] = 0x30.toByte()
    }
    val evoTerrain = EvoSitTrackParser.buildTerrainData(rawBytes, clrBytes, null, null, sitVersion = 3)
    assertNotNull(evoTerrain)
    assertEquals(0x0025, evoTerrain!!.clrIndexAt(0, 0))

    val mtmTerrain = EvoSitTrackParser.buildTerrainData(rawBytes, clrBytes, null, null, sitVersion = 2)
    assertNotNull(mtmTerrain)
    assertEquals(0x3025, mtmTerrain!!.clrIndexAt(0, 0))
  }

  @Test
  fun groundCpp_eightBitRawAndIsotropicObjectGrounding() {
    // 1. 8-bit RAW heightmap must scale byte * 2.0 ft (GROUND.CPP::load() line 1730: f.getChar() * 2 * ALT_SCALE)
    val grid = 16
    val raw8 = ByteArray(grid * grid) { 100.toByte() }
    raw8[0] = 0.toByte()
    raw8[1] = 255.toByte()
    val terrain8 = EvoSitTrackParser.buildTerrainData(raw8, null, null, null, sitVersion = 2)
    assertNotNull(terrain8)
    assertEquals(0f, terrain8!!.heightAt(0, 0), 1e-4f)
    assertEquals(510f, terrain8.heightAt(1, 0), 1e-4f)
    assertEquals(200f, terrain8.heightAt(2, 0), 1e-4f)

    // 2. Vertical world scale must match horizontal scale (1 ft = TILE_WORLD_SIZE / 32) so centered props sit flush
    val expectedScale = com.example.render.EndlessTerrainBuilder.TILE_WORLD_SIZE / 32.0f
    assertEquals(expectedScale, com.example.render.EndlessTerrainBuilder.HEIGHT_WORLD_SCALE, 1e-6f)

    val groundFt = 100f
    val halfHeightFt = 10f
    val box =
      com.example.model.TrackCollisionBox(
        index = 1,
        x = 8f * 32f,
        y = groundFt + halfHeightFt,
        z = 8f * 32f,
        lengthFt = 8f,
        widthFt = 8f,
        heightFt = halfHeightFt * 2f,
        yawDeg = 0f,
        pitchDeg = 0f,
        rollDeg = 0f,
        boxType = 0,
        flags = 0,
      )
    val flatHeights = FloatArray(grid * grid) { groundFt }
    val track =
      makeSyntheticTrack(gridSize = grid).copy(
        heights = flatHeights,
        terrainData = terrain8.copy(heightMapFt = flatHeights, minHeightFt = groundFt, maxHeightFt = groundFt),
        collisionBoxes = listOf(box),
      )
    val geom =
      com.example.render.TrackOverlayBuilders.buildCollisionBoxGeometry(
        track = track,
        centerX = 8f,
        centerZ = 8f,
        renderRadius = 16,
        refHeightFt = groundFt,
      )
    var minY = Float.POSITIVE_INFINITY
    var i = 1
    while (i < geom.triFloats.size) {
      val vy = geom.triFloats[i]
      if (vy < minY) minY = vy
      i += com.example.render.TrackOverlayBuilders.FLOATS_PER_VERTEX
    }
    assertEquals("Collision box bottom must rest flush on terrain (y=0)", 0f, minY, 1e-5f)
  }

  @Test
  fun groundCpp_subTileParityAndNormalHeightMatch() {
    val track = makeSyntheticTrack(gridSize = 16, waterHeightFt = 12f)
    val terrain = track.terrainData!!

    // Check normal is unit length and matches height sampling
    val nh =
      TerrainSplineProcessor.sampleNormalAndHeight(
        terrain = terrain,
        tileX = 4.375f,
        tileZ = 5.625f,
        requestedMode = TerrainSurfaceMode.SPLINE_EVO,
        sitVersion = 3,
      )
    val hOnly =
      TerrainSplineProcessor.sampleSubdividedHeightFt(
        terrain = terrain,
        tileX = 4.375f,
        tileZ = 5.625f,
        requestedMode = TerrainSurfaceMode.SPLINE_EVO,
        sitVersion = 3,
      )
    assertEquals(hOnly, nh.heightFt, 1e-5f)
    val len = sqrt(nh.nx * nh.nx + nh.ny * nh.ny + nh.nz * nh.nz)
    assertEquals(1f, len, 1e-3f)

    // Verify frozen water clamping returns flat (0, 1, 0) normal
    val frozen =
      TerrainSplineProcessor.sampleNormalAndHeight(
        terrain = terrain,
        tileX = 4.2f,
        tileZ = 4.2f,
        frozenWaterHeightFt = 50f,
      )
    assertEquals(50f, frozen.heightFt, 1e-5f)
    assertEquals(0f, frozen.nx, 1e-5f)
    assertEquals(1f, frozen.ny, 1e-5f)
    assertEquals(0f, frozen.nz, 1e-5f)

    // Verify rayWorldIntersection detects ground hit & misses sky
    assertTrue(
      TerrainSplineProcessor.rayWorldIntersection(
        terrain,
        128f, 40f, 128f,
        128f, -10f, 128f,
      ),
    )
    assertNull(
      TerrainSplineProcessor.rayWorldIntersectionPos(
        terrain,
        128f, 100f, 128f,
        160f, 95f, 128f,
      ),
    )
  }

  @Test
  fun groundCpp_snowForcesCanLeaveTracksAndFrozenIce() {
    val cementClear = GroundTypes.resolveActions(GroundTypes.GROUND_CEMENT, WeatherType.CLEAR)
    assertTrue(cementClear.canLeaveSkid)
    assertTrue(!cementClear.canLeaveTracks)

    val cementSnow = GroundTypes.resolveActions(GroundTypes.GROUND_CEMENT, WeatherType.SNOW)
    assertTrue(cementSnow.canLeaveTracks)

    val mudDepth = GroundTypes.resolveActions(GroundTypes.GROUND_MUD * 100 + 20, WeatherType.CLEAR)
    assertEquals(GroundTypes.GROUND_MUD, mudDepth.groundType)
    assertEquals(10, mudDepth.depth) // halved for 4x4 Evo tires

    val frozen = GroundTypes.resolveActions(GroundTypes.GROUND_WATER, WeatherType.SNOW, isOnFrozenWater = true)
    assertEquals(GroundTypes.GROUND_ICE, frozen.groundType)
    assertTrue(frozen.canLeaveTracks)
  }

  @Test
  fun simAntenna_bendsAndClampsAt40Degrees() {
    var st = SimAntennaState()
    // Strong sustained forward acceleration + speed should bend Z angle and clamp cleanly at <= 40°
    repeat(60) {
      st = SimAntenna.step(st, bvelX = 0f, bvelZ = 120f, baccX = 0f, baccZ = 1500f, dtSec = 0.016f)
      assertTrue(abs(st.angPosX) <= SimAntennaState.MAX_ANGLE_RAD + 1e-4f)
      assertTrue(abs(st.angPosZ) <= SimAntennaState.MAX_ANGLE_RAD + 1e-4f)
    }
    assertTrue("Antenna should bend under accel + aero drag", abs(st.angPosZ) > 0.05f)
    assertEquals(SimAntennaState.MAX_ANT_POINTS * 3, st.pointCoords.size)
  }

  @Test
  fun simDriverHead_bobsTracksSteeringAndClampsAngles() {
    var st = SimDriverHeadState()
    repeat(10) {
      st =
        SimDriverHead.step(
          state = st,
          bvelZ = 50f + it * 15f,
          baccX = 120f,
          compFl = 0.5f,
          compFr = 0.5f,
          compRl = 0.5f,
          compRr = 0.5f,
          steeringAngleRad = 1.1f, // beyond 25° max
          dtSec = 0.016f,
        )
    }
    assertTrue("Head should bob downward when suspension compresses", st.offsetYFt < 0f)
    assertEquals(SimDriverHeadState.YAW_MAX_RAD, st.angPosY, 1e-4f)
    assertTrue(st.angPosX in SimDriverHeadState.PITCH_MIN_RAD..SimDriverHeadState.PITCH_MAX_RAD)
    assertTrue(st.angPosZ in -SimDriverHeadState.ROLL_MAX_RAD..SimDriverHeadState.ROLL_MAX_RAD)
  }

  @Test
  fun skidMarkTracker_emitsQuadsSplitsTeleportAndWrapsRingBuffer() {
    val list = SkidList(maxQuads = 4)
    val flat: (Float, Float) -> Float = { _, _ -> 10f }

    // Initial touch
    list.trackTire(0f, 0f, 10f, 1f, onGround = true, tireNum = 2, worldSpanFt = 512f, groundHeightFtAt = flat)
    assertEquals(0, list.permanentQuadCount)

    // Move > 1 ft to emit permanent quads and wrap past maxQuads=4
    for (i in 1..6) {
      list.trackTire(0f, i * 2f, 10f, 1f, onGround = true, tireNum = 2, worldSpanFt = 512f, groundHeightFtAt = flat)
    }
    assertEquals(4, list.permanentQuadCount)
    assertTrue(list.isWrapped)

    // Teleport > 16 ft must reset continuous ribbon instead of drawing huge stretched quad
    list.trackTire(0f, 100f, 10f, 1f, onGround = true, tireNum = 2, worldSpanFt = 512f, groundHeightFtAt = flat)
    val tracker = SkidMarkTracker(maxQuadsPerTire = 8)
    assertTrue(tracker.snapshotQuads().isEmpty())
  }

  @Test
  fun truckPhysics_wiresDrivetrainFieldsAndBodyDynamics() {
    val track = makeSyntheticTrack(gridSize = 16)
    val spec =
      EvoTruckSpec(
        name = "Turbo Evo",
        horsepower = 300f,
        torque = 340f,
        dryWeight = 3600f,
        transferCaseType = TransferCaseType.AWD_LSD,
        frontSlipDiffType = SlipDiffType.LIMITED_SLIP,
        rearSlipDiffType = SlipDiffType.SPOOL,
        aspiration = EngineAspiration.TURBOCHARGED,
        lowRangeRatio = 1.0f, // no low range
        modelRef = null,
        tireModelRef = null,
        specs = emptyList(),
      )
    val profile = TruckPhysicsProfile.fromSpec(spec)
    assertEquals("AWD", profile.driveTypeLabel)
    assertTrue(!profile.hasLowRange)
    assertEquals(1.0f, profile.lowRangeMultiplier, 1e-4f)
    assertEquals(EngineAspiration.TURBOCHARGED, profile.aspiration)
    assertEquals(SlipDiffType.SPOOL, profile.rearSlipDiffType)

    var st = TruckDrivePhysics.initialStateForTrack(track)
    repeat(30) {
      st =
        TruckDrivePhysics.step(
          state = st,
          input = TruckDriveInput(throttle = 1f, steer = 0.5f),
          profile = profile,
          track = track,
          dtSec = 0.016f,
        )
    }
    assertTrue("Truck should accelerate forward", st.bodyVelZ > 5f)
    assertTrue("Turbo should build boost under throttle", st.turboBoost > 0f)
    assertTrue("Driver head should track steering yaw", abs(st.driverHead.angPosY) > 0.01f)
  }

  @Test
  fun simMathH_unitAndFixedPointConversions() {
    assertEquals(60f, SimMath.fpsToMph(SimMath.mphToFps(60f)), 1e-3f)
    assertEquals(100f, SimMath.fpsToKph(SimMath.kphToFps(100f)), 1e-3f)
    assertEquals(55f, SimMath.kphToMph(SimMath.mphToKph(55f)), 1e-3f)
    assertEquals(12.5f, SimMath.fxd8ToFlt(SimMath.fltToFxd8(12.5f)), 1e-3f)
    assertEquals(3.25f, SimMath.fxd16ToFlt(SimMath.fltToFxd16(3.25f)), 1e-4f)
    assertEquals(9f, SimMath.simMax(3f, 9f), 1e-5f)
    assertEquals(3f, SimMath.simMin(3f, 9f), 1e-5f)
  }

  @Test
  fun simTireModel_slipLookupInertiaDiffAndShiftSpeed() {
    // Zero, peak, symmetry, and out-of-range clamping
    assertEquals(0f, SimTireModel.slipLookup(0f), 1e-4f)
    assertEquals(-1.0f, SimTireModel.slipLookup(0.3491f), 1e-3f)
    assertEquals(1.0f, SimTireModel.slipLookup(-0.3491f), 1e-3f)
    assertEquals(0f, SimTireModel.slipLookup(10f), 1e-4f)

    // Effective inertia increases with gear/final ratio
    val lowGearI = SimTireModel.effectiveInertia(3.58f, 4.10f)
    val highGearI = SimTireModel.effectiveInertia(0.81f, 4.10f)
    assertTrue(lowGearI > highGearI && highGearI > 11f)

    // Wheelspin increases when drive force exceeds critical traction, decays otherwise
    val spun =
      SimTireModel.stepSlipRatio(
        prevSlipRatio = 0f,
        rawDriveForce = 4500f,
        maxForce = 1800f,
        maxCF = 0.5f,
        bodySpeedMag = 5f,
        effInertia = 40f,
        onGround = true,
        dtSec = 0.05f,
      )
    assertTrue("Excess torque should spin wheel", spun > 0f)
    val decayed =
      SimTireModel.stepSlipRatio(
        prevSlipRatio = 25f,
        rawDriveForce = 100f,
        maxForce = 1800f,
        maxCF = 1.0f,
        bodySpeedMag = 20f,
        effInertia = 40f,
        onGround = true,
        dtSec = 0.05f,
      )
    assertTrue("Low torque should decay slip ratio", decayed < 25f)

    // Differential torque transfer: open (1), LSD (2), locked (0)
    val (openL, openR) = SimTireModel.deltaTorqueTransfer(1, 0f, 0f, 1200f, 800f)
    assertTrue("Open diff shifts torque away from higher-force side", openL < 0.5f && openR > 0.5f)
    assertEquals(1.0f, openL + openR, 1e-4f)

    val (lsdL, lsdR) = SimTireModel.deltaTorqueTransfer(2, 40f, 10f, 1000f, 1000f)
    assertTrue("LSD shifts torque away from faster-spinning wheel", lsdL < 0.5f && lsdR > 0.5f)
    assertEquals(1.0f, lsdL + lsdR, 1e-4f)

    val (lockL, lockR) = SimTireModel.deltaTorqueTransfer(0, 80f, 0f, 2000f, 100f)
    assertEquals(0.5f, lockL, 1e-4f)
    assertEquals(0.5f, lockR, 1e-4f)

    // Shift speed MPH & wheelspin angular velocity
    val mph = SimTireModel.shiftSpeedMph(1.6f, 5000f, 1.0f, 4.10f)
    assertTrue("Shift speed should be realistic", mph in 60f..140f)
    val omegaNoSlip = SimTireModel.wheelSpinOmegaRadPerSec(32f, 1.6f, 0f)
    val omegaSlip = SimTireModel.wheelSpinOmegaRadPerSec(32f, 1.6f, 20f)
    assertEquals(20f, omegaNoSlip, 1e-4f)
    assertEquals(26f, omegaSlip, 1e-4f)
  }

  @Test
  fun simC_exactGroundWeatherAndTireCutCfAndSkidCap() {
    assertEquals(1.0f, GroundTypes.resolveActions(GroundTypes.GROUND_CEMENT, WeatherType.CLEAR).gripScale, 1e-4f)
    assertEquals(0.9f, GroundTypes.resolveActions(GroundTypes.GROUND_DIRT, WeatherType.CLEAR).gripScale, 1e-4f)
    assertEquals(0.5f, GroundTypes.resolveActions(GroundTypes.GROUND_MUD, WeatherType.CLEAR).gripScale, 1e-4f)
    assertEquals(0.3f, GroundTypes.resolveActions(GroundTypes.GROUND_ICE, WeatherType.CLEAR).gripScale, 1e-4f)
    assertEquals(0.8f, GroundTypes.weatherCf(WeatherType.RAIN), 1e-4f)
    assertEquals(0.6f, GroundTypes.weatherCf(WeatherType.SNOW), 1e-4f)
    assertEquals(1.0f, GroundTypes.weatherCf(WeatherType.CLEAR), 1e-4f)
    assertEquals(
      0.9f * 0.8f,
      GroundTypes.resolveActions(GroundTypes.GROUND_DIRT, WeatherType.RAIN).gripScale,
      1e-4f,
    )
    assertEquals(1.0f, GroundTypes.groundTireCf(GroundTypes.GROUND_ICE, GroundTypes.TireCutType.STUD_CUT), 1e-4f)
    assertEquals(0.6f, GroundTypes.groundTireCf(GroundTypes.GROUND_ICE, GroundTypes.TireCutType.SHALLOW_CUT), 1e-4f)
    assertEquals(1.0f, GroundTypes.groundTireCf(GroundTypes.GROUND_MUD, GroundTypes.TireCutType.DEEP_CUT), 1e-4f)
    assertEquals(25, SkidList.ORIGINAL_1999_MAX_SKID_QUAD)
  }

  @Test
  fun envLgt_exactRgbColorsAndSubsteppingStability() {
    assertEquals(Triple(1.0f, 192f / 255f, 180f / 255f), TruckLightingState.YELLOW_HEADLIGHT_TINT)
    assertEquals(Triple(192f / 255f, 192f / 255f, 1.0f), TruckLightingState.BLUE_HEADLIGHT_TINT)
    assertEquals(Triple(1.0f, 1.0f, 1.0f), TruckLightingState.FOG_LIGHT_TINT)

    val parked =
      TruckDrivePhysics.computeLightingState(
        isBraking = false,
        headlightsEnabled = true,
        fogLightsInstalled = true,
        drivingLightsInstalled = true,
      )
    assertEquals(0.5f, parked.tailLightIntensity, 1e-4f)
    assertEquals(1.0f, parked.headlightIntensity, 1e-4f)
    assertEquals(1.0f, parked.fogLightIntensity, 1e-4f)
    assertEquals(TruckLightingState.BLUE_HEADLIGHT_TINT, parked.headlightTintRgb)

    // Large dtSec (> 1/30 s) triggers DT_THRESHOLD substepping without NaN or blowup
    val track = makeSyntheticTrack(gridSize = 16)
    val profile = TruckPhysicsProfile.fromSpec(null)
    val st =
      TruckDrivePhysics.step(
        state = TruckDrivePhysics.initialStateForTrack(track),
        input = TruckDriveInput(throttle = 1f, steer = 0.25f),
        profile = profile,
        track = track,
        dtSec = 0.08f,
      )
    assertTrue(st.speedFtPerSec.isFinite() && st.speedFtPerSec > 0f)
    assertTrue(st.leftTorquePct + st.rightTorquePct in 0.99f..1.01f)
  }

  @Test
  fun vehicleH_defaultsDiffCodesGearInertiaAndGroundHConstants() {
    // Exact VEHICLE.H ESlipDiffType order (0=Locked, 1=Open, 2=Limited)
    assertEquals(SlipDiffType.SPOOL, SlipDiffType.fromCode(0))
    assertEquals(SlipDiffType.OPEN, SlipDiffType.fromCode(1))
    assertEquals(SlipDiffType.LIMITED_SLIP, SlipDiffType.fromCode(2))

    // Exact VEHICLE.CPP defaults & helper formulas
    assertEquals(1.9f, SimVehicleDefaults.TIRE_RADIUS_FT, 1e-4f)
    assertEquals(1.5f, SimVehicleDefaults.TORQUE_BOOST, 1e-4f)
    assertEquals(2.685f, SimVehicleDefaults.CG_HEIGHT_FT, 1e-4f)
    assertEquals(1.3f, SimVehicleDefaults.gearInertiaForGearIndex(-1), 1e-4f)
    assertEquals(1.1f, SimVehicleDefaults.gearInertiaForGearIndex(1), 1e-4f)
    assertEquals(0.1f, SimVehicleDefaults.gearInertiaForGearIndex(6), 1e-4f)
    assertEquals(350f, SimVehicleDefaults.dampingCoeffForSpringRate(10000f), 1e-3f)

    val lights = SimVehicleDefaults.groundLightParams(drivingLights = true, fogLightsBushBar = true, fogLightsRoof = true)
    assertEquals(5.0f, lights.intensity, 1e-4f)
    assertEquals(200.0f, lights.falloffFt, 1e-4f)
    assertEquals(100.0f, lights.fovDeg, 1e-4f)

    // Verify TrackAndTruckParser reads xm.gearInertia[]
    val trkText =
      """
      version
      5
      truckName
      Test Truck
      xm.maxGear
      9
      xm.gearInertia[]
      0.0
      1.45
      0.0
      1.22
      0.95
      0.75
      0.55
      0.35
      0.15
      faxle.slipDiffType
      2
      raxle.slipDiffType
      0
      """.trimIndent()
    val parsed = TrackAndTruckParser.parseTruckSpec("test.trk", trkText)
    assertEquals(9, parsed.gearInertias.size)
    assertEquals(1.22f, SimVehicleDefaults.gearInertiaForGearIndex(1, parsed.gearInertias), 1e-4f)
    assertEquals(SlipDiffType.LIMITED_SLIP, parsed.frontSlipDiffType)
    assertEquals(SlipDiffType.SPOOL, parsed.rearSlipDiffType)

    // GROUND.H constants
    assertEquals(2047, GroundTypes.MAX_ALT)
    assertEquals(32, GroundTypes.ALT_SCALE)
    assertEquals(128, GroundTypes.ALT_SCALE_WATER)
    assertEquals(11, GroundTypes.GROUND_WRAP_SHIFT)
    assertEquals(3, GroundTypes.SCRUB_DENSE)
  }

  @Test
  fun boxH_andBox3D_collidabilityAndRayIntersection() {
    assertTrue(!SimBoxTypes.isCollidable(SimBoxTypes.BOX_CHECKPOINT))
    assertTrue(!SimBoxTypes.isCollidable(SimBoxTypes.BOX_NON_COLLIDE))
    assertTrue(!SimBoxTypes.isCollidable(SimBoxTypes.BOX_NON_COLLIDE_FACING))
    assertTrue(!SimBoxTypes.isCollidable(SimBoxTypes.BOX_TREASURE))
    assertTrue(SimBoxTypes.isCollidable(SimBoxTypes.BOX_DEFAULT))
    assertTrue(SimBoxTypes.isCollidable(SimBoxTypes.BOX_BARRICADE))

    val box = SimBox3D(min = Vec3(-2f, -2f, -2f), max = Vec3(2f, 2f, 2f))
    assertTrue(box.contains(Vec3(0f, 0f, 0f)))
    assertTrue(!box.contains(Vec3(3f, 0f, 0f)))
    assertEquals(Vec3(2f, 1f, -2f), box.closestPoint(Vec3(5f, 1f, -4f)))
    assertTrue(box.intersectSphere(Vec3(3f, 0f, 0f), 1.1f))
    assertTrue(!box.intersectSphere(Vec3(3f, 0f, 0f), 0.9f))
    assertTrue(box.intersects(SimBox3D(Vec3(1f, 1f, 1f), Vec3(4f, 4f, 4f))))

    val hit = box.rayIntersect(p = Vec3(-6f, 0f, 0f), delta = Vec3(10f, 0f, 0f))
    assertNotNull(hit)
    assertEquals(0.4f, hit!!.t, 1e-4f)
    assertEquals(-1f, hit.nx, 1e-4f)
    assertNull(box.rayIntersect(p = Vec3(-6f, 5f, 0f), delta = Vec3(10f, 0f, 0f)))

    // Ensure BOX_CHECKPOINT does not block the truck in TruckDrivePhysics.step
    val base = makeSyntheticTrack(gridSize = 16)
    val startTile = 8f
    val startZFt = startTile * 32f
    val startXFt = startTile * 32f
    val groundY = TerrainSplineProcessor.sampleSubdividedHeightFt(base.terrainData!!, startTile, startTile)
    val triggerTrack =
      base.copy(
        collisionBoxes =
          listOf(
            TrackCollisionBox(
              index = 1,
              x = startXFt,
              y = groundY,
              z = startZFt - 2f,
              lengthFt = 12f,
              widthFt = 12f,
              heightFt = 12f,
              yawDeg = 0f,
              pitchDeg = 0f,
              rollDeg = 0f,
              boxType = SimBoxTypes.BOX_CHECKPOINT,
            ),
          ),
      )
    val stTrigger =
      TruckDrivePhysics.step(
        state = TruckDrivePhysics.initialStateForTrack(triggerTrack),
        input = TruckDriveInput(throttle = 1f),
        profile = TruckPhysicsProfile.fromSpec(null),
        track = triggerTrack,
        dtSec = 0.016f,
      )
    assertTrue("Checkpoint trigger box must not collide", !stTrigger.isColliding)

    val solidTrack = triggerTrack.copy(collisionBoxes = triggerTrack.collisionBoxes.map { it.copy(boxType = SimBoxTypes.BOX_DEFAULT) })
    val stSolid =
      TruckDrivePhysics.step(
        state = TruckDrivePhysics.initialStateForTrack(solidTrack),
        input = TruckDriveInput(throttle = 1f),
        profile = TruckPhysicsProfile.fromSpec(null),
        track = solidTrack,
        dtSec = 0.016f,
      )
    assertTrue("Default solid box must collide", stSolid.isColliding)
  }

  @Test
  fun weatherCpp_lightingFogUvAndAudioParity() {
    assertEquals(0.35f, SimWeather.ambientLight(TimeOfDay.DAY), 1e-4f)
    assertEquals(0.10f, SimWeather.ambientLight(TimeOfDay.DUSK), 1e-4f)
    assertEquals(0.05f, SimWeather.ambientLight(TimeOfDay.NIGHT), 1e-4f)
    assertEquals(1f / 255f, SimWeather.ambientLight(TimeOfDay.PITCH_BLACK), 1e-5f)

    assertEquals(0.65f, SimWeather.lightScalar(TimeOfDay.DAY), 1e-4f)
    assertEquals(0.50f, SimWeather.lightScalar(TimeOfDay.DUSK), 1e-4f)
    assertEquals(0.25f, SimWeather.lightScalar(TimeOfDay.NIGHT), 1e-4f)

    assertEquals(0, SimWeather.wouldLightsShowUp(TimeOfDay.DAY, WeatherType.CLEAR))
    assertEquals(1, SimWeather.wouldLightsShowUp(TimeOfDay.DAY, WeatherType.RAIN))
    assertEquals(1, SimWeather.wouldLightsShowUp(TimeOfDay.DUSK, WeatherType.CLEAR))
    assertEquals(2, SimWeather.wouldLightsShowUp(TimeOfDay.NIGHT, WeatherType.CLEAR))
    assertEquals(2, SimWeather.wouldLightsShowUp(TimeOfDay.PITCH_BLACK, WeatherType.SNOW))

    val rainFog = SimWeather.fogColorRgb(TimeOfDay.DAY, WeatherType.RAIN)
    assertEquals((72f * 0.65f) / 255f, rainFog.first, 1e-4f)
    assertEquals((74f * 0.65f) / 255f, rainFog.third, 1e-4f)

    val (fogStart, fogEnd) = SimWeather.fogDistanceFt(WeatherType.FOG, visibilityTiles = 30f)
    assertEquals(0f, fogStart, 1e-4f)
    assertEquals(320f, fogEnd, 1e-3f)
    val (denseStart, denseEnd) = SimWeather.fogDistanceFt(WeatherType.DENSE_FOG, visibilityTiles = 30f)
    assertEquals(0f, denseStart, 1e-4f)
    assertEquals(160f, denseEnd, 1e-3f)
    val (_, underEnd) = SimWeather.fogDistanceFt(WeatherType.CLEAR, visibilityTiles = 30f, underwater = true)
    assertEquals(96f, underEnd, 1e-3f)

    val flake0 = SimWeather.snowFlakeUvInset(0)
    assertEquals(8f / 256f, flake0[0], 1e-5f)
    assertEquals(56f / 256f, flake0[2], 1e-5f)
    assertEquals(0.6f, SimWeather.rainAudioPitch(underwater = true), 1e-4f)
    assertEquals(1.0f, SimWeather.rainAudioPitch(underwater = false), 1e-4f)
    assertEquals(200, SimWeather.RETAIL_MAX_PRECIP)
    assertEquals(160f, SimWeather.RAIN_FALL_SPEED_FT_S, 1e-4f)
    assertEquals(80f, SimWeather.SNOW_FALL_SPEED_FT_S, 1e-4f)
  }

  @Test
  fun lightC_diffuseSpecularThresholdAndMrglLookup() {
    // Directly lit surface (normal opposing light vector) -> full 1.0 diffuse
    val fullDiff = SimLight.calcDiffuse(0f, 1f, 0f, 0f, -1f, 0f, ambient = 0.2f)
    assertEquals(1.0f, fullDiff, 1e-4f)

    // Back-lit surface -> ambient floor only
    val ambOnly = SimLight.calcDiffuse(0f, 1f, 0f, 0f, 1f, 0f, ambient = 0.2f)
    assertEquals(0.2f, ambOnly, 1e-4f)

    // Reflection vector r = (0, -1, 0); view vector opposing r (0, +1, 0) triggers specular spike
    val specPeak =
      SimLight.calcLight(
        nx = 0f, ny = 1f, nz = 0f,
        lx = 0f, ly = -1f, lz = 0f,
        vx = 0f, vy = 1f, vz = 0f,
        ambient = 0.5f,
        model = SimLight.LIGHT_MODEL_SPECULAR,
      )
    assertTrue("Aligned view/reflection should produce specular highlight", specPeak > 1.5f)

    // Sub-threshold specular angle returns diffuse only (1.0)
    val subThresh =
      SimLight.calcLight(
        nx = 0f, ny = 1f, nz = 0f,
        lx = 0f, ly = -1f, lz = 0f,
        vx = 0.8f, vy = 0.6f, vz = 0f,
        ambient = 0.5f,
        model = SimLight.LIGHT_MODEL_SPECULAR,
      )
    assertEquals(1.0f, subThresh, 1e-4f)

    // MRGL lookup index at 1.0 intensity: 65536 / 16 + 0x100 = 4352
    assertEquals(4352, SimLight.toMrglLookupIndex(1.0f))
  }

  @Test
  fun truckC_lightOffsetsFogTexturesStockPartsAndDimensions() {
    // Detail level & light type enums
    assertEquals(3, SimTruckSpecs.MAX_TRUCK_DETAIL_LEVELS)
    assertEquals(0, SimTruckSpecs.DETAIL_LOW)
    assertEquals(2, SimTruckSpecs.DETAIL_HIGH)
    assertEquals(0, SimTruckSpecs.TRUCK_LIGHT_HEAD)
    assertEquals(1, SimTruckSpecs.TRUCK_LIGHT_BRAKE)
    assertEquals(5, SimTruckSpecs.TRUCK_LIGHT_REVERSE)

    // Anti-z-fighting offsets from TRUCK.C::setupTruckModelLightParts()
    assertEquals(Vec3(0.0f, 0.0f, -0.04f), SimTruckSpecs.lightPartOffset("LIGHTBC"))
    assertEquals(Vec3(-0.02f, 0.0f, -0.04f), SimTruckSpecs.lightPartOffset("lightbl"))
    assertEquals(Vec3(0.02f, 0.0f, -0.04f), SimTruckSpecs.lightPartOffset("LIGHTBR"))
    assertEquals(Vec3(0.0f, 0.0f, 0.02f), SimTruckSpecs.lightPartOffset("LIGHTFL"))
    assertEquals(Vec3(0.0f, 0.0f, 0.02f), SimTruckSpecs.lightPartOffset("LIGHTFR"))
    assertEquals(Vec3(-0.02f, 0.0f, 0.04f), SimTruckSpecs.lightPartOffset("LIGHTHL"))
    assertEquals(Vec3(0.02f, 0.0f, 0.04f), SimTruckSpecs.lightPartOffset("LIGHTHR"))
    assertEquals(Vec3(-0.02f, 0.0f, -0.04f), SimTruckSpecs.lightPartOffset("LIGHTRL"))
    assertEquals(Vec3(0.02f, 0.0f, -0.04f), SimTruckSpecs.lightPartOffset("LIGHTRR"))
    assertEquals(Vec3(0.0f, 0.0f, 0.0f), SimTruckSpecs.lightPartOffset("BODY"))

    // Fog sprite selection & radius scaling
    assertEquals("FogS.raw", SimTruckSpecs.fogLightTextureForAspect(4.0f / 3.0f))
    assertEquals("FogR.raw", SimTruckSpecs.fogLightTextureForAspect(1.0f))
    assertEquals(1.5f, SimTruckSpecs.fogLightRadiusFt(1.0f), 1e-4f)

    // Headlight & brakelight default specs
    assertEquals(75.0f, SimTruckSpecs.HEADLIGHT_CONE_LENGTH_FT, 1e-4f)
    assertEquals(0.65f, SimTruckSpecs.HEADLIGHT_MODEL_CONE_BASE_RADIUS_FT, 1e-4f)
    assertEquals(11.0f, SimTruckSpecs.HEADLIGHT_CONE_RIM_RADIUS_FT, 1e-4f)
    assertEquals(-10.0f, SimTruckSpecs.HEADLIGHT_PITCH_DEG, 1e-4f)
    assertEquals("lgtcnew1.raw", SimTruckSpecs.HEADLIGHT_CONE_TEXTURE)
    assertEquals("lgtsrcw1.raw", SimTruckSpecs.HEADLIGHT_SOURCE_TEXTURE)
    assertEquals("lgtcner1.raw", SimTruckSpecs.BRAKELIGHT_CONE_TEXTURE)
    assertEquals("lgtsrcr1.raw", SimTruckSpecs.BRAKELIGHT_SOURCE_TEXTURE)

    // Stock body part visibility (21 stock parts + high-detail interior parts)
    assertEquals(21, SimTruckSpecs.STOCK_BODY_PARTS.size)
    assertTrue(SimTruckSpecs.isStockPartVisible("BODY", SimTruckSpecs.DETAIL_HIGH))
    assertTrue(SimTruckSpecs.isStockPartVisible("COCKPIT", SimTruckSpecs.DETAIL_HIGH))
    assertFalse(SimTruckSpecs.isStockPartVisible("COCKPIT", SimTruckSpecs.DETAIL_MEDIUM))
    assertTrue(SimTruckSpecs.isStockPartVisible("BODYL", SimTruckSpecs.DETAIL_LOW))
    assertFalse(SimTruckSpecs.isStockPartVisible("BODY", SimTruckSpecs.DETAIL_LOW))

    // Dimension formulas including MTM1 width==4.0 correction
    assertEquals(13.5f, SimTruckSpecs.totalLengthFt(-6.0f, 7.0f, 5.6f, -4.0f, 1.9f), 1e-4f)
    assertEquals(11.0f, SimTruckSpecs.totalWidthFt(4.0f, 4.0f, truckVersion = 1), 1e-4f)
    assertEquals(12.0f, SimTruckSpecs.totalWidthFt(4.0f, 4.0f, truckVersion = 2), 1e-4f)
    assertEquals(9.9f, SimTruckSpecs.totalHeightFt(4.0f, -4.0f, 1.9f), 1e-4f)
    assertEquals(9.67f, SimTruckSpecs.wheelbaseFt(5.67f, -4.0f), 1e-4f)
  }

  @Test
  fun simC_6dof_fixed30HzDeterminism() {
    val track = makeSyntheticTrack(gridSize = 32)
    val profile = TruckPhysicsProfile.fromSpec(null)
    val input = TruckDriveInput(throttle = 0.85f, steer = 0.35f)

    // 30 steps at exact 30 Hz (1/30 s) == 1.0 s simulated time
    var state30 = TruckDrivePhysics.initialStateForTrack(track)
    repeat(30) {
      state30 = TruckDrivePhysics.step(state30, input, profile, track, 1f / 30f)
    }

    // 60 frames at 60 Hz (1/60 s) == 1.0 s simulated time (must match exact 30 Hz integration!)
    var state60 = TruckDrivePhysics.initialStateForTrack(track)
    repeat(60) {
      state60 = TruckDrivePhysics.step(state60, input, profile, track, 1f / 60f)
    }

    assertEquals(state30.tileX, state60.tileX, 1e-3f)
    assertEquals(state30.tileZ, state60.tileZ, 1e-3f)
    assertEquals(state30.speedFtPerSec, state60.speedFtPerSec, 0.1f)
    assertEquals(state30.headingDeg, state60.headingDeg, 0.25f)
    assertEquals(state30.pitchDeg, state60.pitchDeg, 0.1f)
    assertEquals(state30.rollDeg, state60.rollDeg, 0.1f)
    assertEquals(state30.rpm, state60.rpm, 10f)
  }

  @Test
  fun simC_6dof_pitchSquatDiveRollAndLateralSlip() {
    val base = makeSyntheticTrack(gridSize = 32)
    val flatHeights = FloatArray(32 * 32) { 10f }
    val track =
      base.copy(
        heights = flatHeights,
        terrainData =
          base.terrainData!!.copy(
            heightMapFt = flatHeights,
            minHeightFt = 10f,
            maxHeightFt = 10f,
          ),
      )
    val profile = TruckPhysicsProfile.fromSpec(null)

    // 1. Resting flat ground stays settled with zero explosion or sinking
    var parked = TruckDrivePhysics.initialStateForTrack(track)
    repeat(60) {
      parked = TruckDrivePhysics.step(parked, TruckDriveInput(), profile, track, 1f / 30f)
    }
    assertEquals(0f, parked.speedFtPerSec, 0.5f)
    assertEquals(0f, parked.pitchDeg, 0.5f)
    assertEquals(0f, parked.rollDeg, 0.5f)
    assertTrue("Resting truck should not sink through terrain", abs(parked.verticalPosFt) < 0.25f)
    assertTrue("Resting FL wheel offset should be positively compressed within [0, maxcompr] (was ${parked.wheelOffsetFlModel})", parked.wheelOffsetFlModel > 0.1f && parked.wheelOffsetFlModel <= profile.frontMaxCompressionFt + 1e-4f)
    assertTrue("Resting FR wheel offset should be positively compressed within [0, maxcompr] (was ${parked.wheelOffsetFrModel})", parked.wheelOffsetFrModel > 0.1f && parked.wheelOffsetFrModel <= profile.frontMaxCompressionFt + 1e-4f)
    assertTrue("Resting RL wheel offset should be positively compressed within [0, maxcompr] (was ${parked.wheelOffsetRlModel})", parked.wheelOffsetRlModel > 0.1f && parked.wheelOffsetRlModel <= profile.rearMaxCompressionFt + 1e-4f)
    assertTrue("Resting RR wheel offset should be positively compressed within [0, maxcompr] (was ${parked.wheelOffsetRrModel})", parked.wheelOffsetRrModel > 0.1f && parked.wheelOffsetRrModel <= profile.rearMaxCompressionFt + 1e-4f)

    // 2. Hard throttle from stop causes genuine 6-DOF nose-up squat (pitchDeg > 0)
    var accel = TruckDrivePhysics.initialStateForTrack(track)
    var maxSquatPitch = Float.NEGATIVE_INFINITY
    repeat(20) {
      accel = TruckDrivePhysics.step(accel, TruckDriveInput(throttle = 1f), profile, track, 1f / 30f)
      if (accel.pitchDeg > maxSquatPitch) maxSquatPitch = accel.pitchDeg
    }
    assertTrue("Hard throttle should accelerate forward (speed=${accel.speedFtPerSec})", accel.speedFtPerSec > 10f)
    assertTrue("Hard throttle should squat rear / lift nose (maxPitch=$maxSquatPitch)", maxSquatPitch > 0.2f)

    // 3. Hard braking causes genuine 6-DOF nose dive (pitchDeg < 0) and deceleration
    val preBrakeSpeed = accel.speedFtPerSec
    var braked = accel
    var minDivePitch = Float.POSITIVE_INFINITY
    repeat(15) {
      braked = TruckDrivePhysics.step(braked, TruckDriveInput(brakeReverse = 1f), profile, track, 1f / 30f)
      if (braked.pitchDeg < minDivePitch) minDivePitch = braked.pitchDeg
    }
    assertTrue("Braking must reduce speed (pre=$preBrakeSpeed post=${braked.speedFtPerSec})", braked.speedFtPerSec < preBrakeSpeed)
    assertTrue("Hard braking should dive nose downward (minPitch=$minDivePitch)", minDivePitch < -0.2f)

    // 4. Hard right steering at speed turns clockwise (+headingDeg), induces real lateral slip & body roll
    var turn = TruckDrivePhysics.initialStateForTrack(track)
    repeat(25) {
      turn = TruckDrivePhysics.step(turn, TruckDriveInput(throttle = 1f), profile, track, 1f / 30f)
    }
    var maxRoll = Float.NEGATIVE_INFINITY
    var maxLatSlip = 0f
    repeat(20) {
      turn = TruckDrivePhysics.step(turn, TruckDriveInput(throttle = 0.6f, steer = 1f), profile, track, 1f / 30f)
      if (turn.rollDeg > maxRoll) maxRoll = turn.rollDeg
      if (abs(turn.bodyVelX) > maxLatSlip) maxLatSlip = abs(turn.bodyVelX)
    }
    assertTrue("Right steer must turn clockwise (+headingDeg=${turn.headingDeg})", turn.headingDeg > 3f)
    assertTrue("Right steer must lean roof left / lift right side (+rollDeg=$maxRoll)", maxRoll > 0.2f)
    assertTrue("High-speed turning must produce real 6-DOF lateral slip (maxBodyVelX=$maxLatSlip)", maxLatSlip > 0.05f)
  }

  @Test
  fun simC_6dof_airborneDropAndLandingRebound() {
    val track = makeSyntheticTrack(gridSize = 16)
    val profile = TruckPhysicsProfile.fromSpec(null)
    val groundY = TerrainSplineProcessor.sampleSubdividedHeightFt(track.terrainData!!, 8f, 8f)
    val resting =
      SimVehicleRigidBody.createRestingState(
        profile = profile,
        groundCenterFt = groundY,
        headingDeg = 0f,
        terrainPitchDeg = 0f,
        terrainRollDeg = 0f,
      )
    // Start 6 feet in the air
    var st =
      TruckDrivePhysics.initialStateForTrack(track).copy(
        rigidBody = resting.copy(wPosY = resting.wPosY + 6.0f),
        verticalPosFt = 6.0f,
        isAirborne = true,
      )
    // Early steps must be airborne and falling under gravity
    repeat(6) {
      st = TruckDrivePhysics.step(st, TruckDriveInput(), profile, track, 1f / 30f)
    }
    assertTrue("Truck dropped from 6 ft should still be airborne after 0.2s", st.isAirborne)
    assertTrue("Gravity should accelerate truck downward (vy=${st.verticalVelFtPerSec})", st.verticalVelFtPerSec < -2f)
    assertEquals("Airborne FL wheel must stay at static_bpos (0) with no negative droop", 0f, st.wheelOffsetFlModel, 1e-4f)
    assertEquals("Airborne FR wheel must stay at static_bpos (0) with no negative droop", 0f, st.wheelOffsetFrModel, 1e-4f)
    assertEquals("Airborne RL wheel must stay at static_bpos (0) with no negative droop", 0f, st.wheelOffsetRlModel, 1e-4f)
    assertEquals("Airborne RR wheel must stay at static_bpos (0) with no negative droop", 0f, st.wheelOffsetRrModel, 1e-4f)

    // After 1.5s total it should land and settle smoothly onto its suspension
    repeat(39) {
      st = TruckDrivePhysics.step(st, TruckDriveInput(), profile, track, 1f / 30f)
    }
    assertFalse("Truck should have landed after 1.5s", st.isAirborne)
    assertTrue("Truck should settle near ground (y=${st.verticalPosFt})", abs(st.verticalPosFt) < 1.0f)
    assertTrue("All values must remain finite", st.verticalPosFt.isFinite() && st.pitchDeg.isFinite() && st.rollDeg.isFinite())
  }

  @Test
  fun simC_6dof_neverClipsOrGetsStuckUnderTerrain() {
    val grid = 32
    val heights = FloatArray(grid * grid)
    var minH = Float.POSITIVE_INFINITY
    var maxH = Float.NEGATIVE_INFINITY
    for (z in 0 until grid) {
      for (x in 0 until grid) {
        // Steep berm/ridge (10 ft -> 36 ft over 2 tiles) plus undulating valley
        val ridge = if (z in 10..14) 26f * kotlin.math.sin(((z - 10) / 4.0) * PI).toFloat() else 0f
        val h = 10f + ridge + 3.5f * kotlin.math.sin(x * 0.6f)
        heights[z * grid + x] = h
        if (h < minH) minH = h
        if (h > maxH) maxH = h
      }
    }
    val terrain =
      TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = minH,
        maxHeightFt = maxH,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    val track =
      makeSyntheticTrack(gridSize = grid).copy(
        heights = heights,
        terrainData = terrain,
        startWorldPos = Vec3(16f * 32f, 0f, 16f * 32f),
      )
    val profile = TruckPhysicsProfile.fromSpec(null)

    // 1. Charge full-throttle straight into the steep ridge and over the crest (120 steps = 4 s)
    var driveSt = TruckDrivePhysics.initialStateForTrack(track)
    val maxAllowedPen = profile.maxCompressionFt.coerceAtLeast(1.4f) + 0.35f
    repeat(120) { stepIdx ->
      driveSt = TruckDrivePhysics.step(driveSt, TruckDriveInput(throttle = 1f), profile, track, 1f / 30f)
      val rb = driveSt.rigidBody!!
      val groundAtCenter = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, driveSt.tileX, driveSt.tileZ)
      assertTrue("Step $stepIdx: body origin fell under terrain (wPosY=${rb.wPosY}, ground=$groundAtCenter)", rb.wPosY > groundAtCenter - 0.5f)
      assertTrue("Step $stepIdx: visual verticalPosFt sunk deeply (${driveSt.verticalPosFt})", driveSt.verticalPosFt > -maxAllowedPen)
      assertTrue("Step $stepIdx: front right compression exceeded maxcompr (${rb.fRtire.compression} > ${profile.frontMaxCompressionFt})", rb.fRtire.compression <= profile.frontMaxCompressionFt + 1e-4f)
      assertTrue("Step $stepIdx: front left compression exceeded maxcompr (${rb.fLtire.compression} > ${profile.frontMaxCompressionFt})", rb.fLtire.compression <= profile.frontMaxCompressionFt + 1e-4f)
      assertTrue("Step $stepIdx: rear right compression exceeded maxcompr (${rb.rRtire.compression} > ${profile.rearMaxCompressionFt})", rb.rRtire.compression <= profile.rearMaxCompressionFt + 1e-4f)
      assertTrue("Step $stepIdx: rear left compression exceeded maxcompr (${rb.rLtire.compression} > ${profile.rearMaxCompressionFt})", rb.rLtire.compression <= profile.rearMaxCompressionFt + 1e-4f)
      assertTrue("Step $stepIdx: front axle angle exceeded maxangle rad (${rb.frontAxleAngleRad})", abs(rb.frontAxleAngleRad) <= profile.frontMaxAngleRad + 1e-4f)
      assertTrue("Step $stepIdx: rear axle angle exceeded maxangle rad (${rb.rearAxleAngleRad})", abs(rb.rearAxleAngleRad) <= profile.rearMaxAngleRad + 1e-4f)
      assertTrue("Step $stepIdx: visual FL offset out of [0, maxcompr] (${driveSt.wheelOffsetFlModel})", driveSt.wheelOffsetFlModel in -1e-4f..(profile.frontMaxCompressionFt + 1e-4f))
      assertTrue("Step $stepIdx: visual FR offset out of [0, maxcompr] (${driveSt.wheelOffsetFrModel})", driveSt.wheelOffsetFrModel in -1e-4f..(profile.frontMaxCompressionFt + 1e-4f))
      assertTrue("Step $stepIdx: visual RL offset out of [0, maxcompr] (${driveSt.wheelOffsetRlModel})", driveSt.wheelOffsetRlModel in -1e-4f..(profile.rearMaxCompressionFt + 1e-4f))
      assertTrue("Step $stepIdx: visual RR offset out of [0, maxcompr] (${driveSt.wheelOffsetRrModel})", driveSt.wheelOffsetRrModel in -1e-4f..(profile.rearMaxCompressionFt + 1e-4f))
      assertTrue("Step $stepIdx: non-finite physics state", rb.wPosY.isFinite() && driveSt.speedFtPerSec.isFinite())
    }
    assertTrue("Truck must continue driving after crossing steep ridge (speed=${driveSt.speedFtPerSec})", driveSt.speedFtPerSec > 8f)

    // 2. Hard 18 ft drop onto a sloped hill must not tunnel below bump stops or get stuck
    var dropSt =
      TruckDrivePhysics.initialStateForTrack(track).let { base ->
        val groundH = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, 12f, 12f)
        val resting = SimVehicleRigidBody.createRestingState(profile, groundH, 0f, 0f, 0f)
        base.copy(
          tileX = 12f,
          tileZ = 12f,
          rigidBody = resting.copy(wPosY = resting.wPosY + 18f, bvel = SimVehicleRigidBody.Vec3f(0f, -20f, 35f)),
          speedFtPerSec = 35f,
          verticalPosFt = 18f,
          isAirborne = true,
        )
      }
    repeat(60) { stepIdx ->
      dropSt = TruckDrivePhysics.step(dropSt, TruckDriveInput(throttle = 0.8f), profile, track, 1f / 30f)
      val rb = dropSt.rigidBody!!
      val groundH = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, dropSt.tileX, dropSt.tileZ)
      assertTrue("Hard drop step $stepIdx clipped underground (wPosY=${rb.wPosY}, ground=$groundH)", rb.wPosY > groundH - 0.5f)
      assertTrue("Hard drop step $stepIdx visual offset sunk (${dropSt.verticalPosFt})", dropSt.verticalPosFt > -maxAllowedPen)
      assertTrue("Hard drop step $stepIdx front compression exceeded maxcompr (${rb.fRtire.compression})", rb.fRtire.compression <= profile.frontMaxCompressionFt + 1e-4f)
      assertTrue("Hard drop step $stepIdx rear compression exceeded maxcompr (${rb.rRtire.compression})", rb.rRtire.compression <= profile.rearMaxCompressionFt + 1e-4f)
      assertTrue("Hard drop step $stepIdx front axle angle exceeded maxangle (${rb.frontAxleAngleRad})", abs(rb.frontAxleAngleRad) <= profile.frontMaxAngleRad + 1e-4f)
      assertTrue("Hard drop step $stepIdx rear axle angle exceeded maxangle (${rb.rearAxleAngleRad})", abs(rb.rearAxleAngleRad) <= profile.rearMaxAngleRad + 1e-4f)
      assertTrue("Hard drop step $stepIdx visual FL offset out of [0, maxcompr] (${dropSt.wheelOffsetFlModel})", dropSt.wheelOffsetFlModel in -1e-4f..(profile.frontMaxCompressionFt + 1e-4f))
      assertTrue("Hard drop step $stepIdx visual FR offset out of [0, maxcompr] (${dropSt.wheelOffsetFrModel})", dropSt.wheelOffsetFrModel in -1e-4f..(profile.frontMaxCompressionFt + 1e-4f))
      assertTrue("Hard drop step $stepIdx visual RL offset out of [0, maxcompr] (${dropSt.wheelOffsetRlModel})", dropSt.wheelOffsetRlModel in -1e-4f..(profile.rearMaxCompressionFt + 1e-4f))
      assertTrue("Hard drop step $stepIdx visual RR offset out of [0, maxcompr] (${dropSt.wheelOffsetRrModel})", dropSt.wheelOffsetRrModel in -1e-4f..(profile.rearMaxCompressionFt + 1e-4f))
    }
    assertTrue("Truck must recover and keep driving after hard landing (speed=${dropSt.speedFtPerSec})", dropSt.speedFtPerSec > 10f)

    // 3. Inverted vehicle (rolled 155 deg upside-down) must NOT get sucked underground and must auto-right
    val flatGround = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, 8f, 8f)
    val baseRest = SimVehicleRigidBody.createRestingState(profile, flatGround, 0f, 0f, 0f)
    var invertedSt =
      TruckDrivePhysics.initialStateForTrack(track).copy(
        tileX = 8f,
        tileZ = 8f,
        rigidBody = baseRest.copy(phi = 2.7f, wPosY = flatGround + 3.5f),
      )
    repeat(55) { stepIdx ->
      invertedSt = TruckDrivePhysics.step(invertedSt, TruckDriveInput(), profile, track, 1f / 30f)
      val rb = invertedSt.rigidBody!!
      val g = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, invertedSt.tileX, invertedSt.tileZ)
      assertTrue("Inverted step $stepIdx must not clip under terrain (wPosY=${rb.wPosY}, ground=$g)", rb.wPosY >= g - 0.2f)
    }
    val recoveredSm = SimVehicleRigidBody.genMatrix(invertedSt.rigidBody!!.theta, invertedSt.rigidBody!!.phi, invertedSt.rigidBody!!.psi)
    assertTrue("Upside-down truck must self-right via heliTimer (m5=${recoveredSm.m5})", recoveredSm.m5 > 0.7f)
  }

  @Test
  fun simC_turnStability_noOneSidedSuspensionLockoutOrPersistentSidewaysSlide() {
    val base = makeSyntheticTrack(gridSize = 64)
    val flatHeights = FloatArray(64 * 64) { 10f }
    val flatTerrain =
      base.terrainData!!.copy(
        heightMapFt = flatHeights,
        minHeightFt = 10f,
        maxHeightFt = 10f,
      )
    val flatTrack =
      base.copy(
        heights = flatHeights,
        terrainData = flatTerrain,
        startWorldPos = Vec3(32f * 32f, 10f, 32f * 32f),
      )

    val xtrkFile =
      listOf(java.io.File("../DemoData/XTRKB1.TRK"), java.io.File("DemoData/XTRKB1.TRK"))
        .first { it.exists() }
    val xtrkSpec = TrackAndTruckParser.parseTruckSpec("XTRKB1.TRK", xtrkFile.readText())
    val profiles =
      listOf(
        "Default4x4" to TruckPhysicsProfile.fromSpec(null),
        "XTRKB1" to TruckPhysicsProfile.fromSpec(xtrkSpec),
      )

    for ((label, profile) in profiles) {
      var st = TruckDrivePhysics.initialStateForTrack(flatTrack)
      repeat(45) {
        st = TruckDrivePhysics.step(st, TruckDriveInput(throttle = 1f), profile, flatTrack, 1f / 30f)
      }

      var maxAbsPhiDeg = 0f
      var minRightCompression = Float.POSITIVE_INFINITY
      repeat(60) {
        st = TruckDrivePhysics.step(st, TruckDriveInput(throttle = 1f, steer = 1f), profile, flatTrack, 1f / 30f)
        val rb = st.rigidBody!!
        val phiDeg = abs(rb.phi * (180f / PI.toFloat()))
        if (phiDeg > maxAbsPhiDeg) maxAbsPhiDeg = phiDeg
        if (rb.fRtire.compression < minRightCompression) minRightCompression = rb.fRtire.compression
      }
      assertTrue("$label should not roll over or lock suspension during turn (maxPhi=$maxAbsPhiDeg)", maxAbsPhiDeg < 25f)
      assertTrue("$label inside front wheel should remain loaded without full blowout (minCompr=$minRightCompression)", minRightCompression > 0.15f)

      // Release steer and continue driving straight for 2.5s; roll and lateral slip must damp back cleanly
      repeat(75) {
        st = TruckDrivePhysics.step(st, TruckDriveInput(throttle = 0.8f, steer = 0f), profile, flatTrack, 1f / 30f)
      }
      val endRb = st.rigidBody!!
      val endPhiDeg = abs(endRb.phi * (180f / PI.toFloat()))
      assertTrue("$label roll must recover near level after releasing steer (endPhi=$endPhiDeg)", endPhiDeg < 1.5f)
      assertTrue("$label must not keep sliding sideways after releasing steer (bx=${endRb.bvel.x})", abs(endRb.bvel.x) < 0.8f)
      assertTrue(
        "$label left/right suspension must re-balance cleanly (R=${endRb.fRtire.compression}, L=${endRb.fLtire.compression})",
        abs(endRb.fRtire.compression - endRb.fLtire.compression) < 0.15f,
      )
    }
  }

  @Test
  fun simC_transmission_usesTrkShiftPointsAndShiftsThroughAllGears() {
    val base = makeSyntheticTrack(gridSize = 64)
    val flatHeights = FloatArray(64 * 64) { 10f }
    val flatTrack =
      base.copy(
        heights = flatHeights,
        terrainData =
          base.terrainData!!.copy(
            heightMapFt = flatHeights,
            minHeightFt = 10f,
            maxHeightFt = 10f,
          ),
        startWorldPos = Vec3(32f * 32f, 10f, 32f * 32f),
      )

    val xtrkFile =
      listOf(java.io.File("../DemoData/XTRKB1.TRK"), java.io.File("DemoData/XTRKB1.TRK"))
        .first { it.exists() }
    val xtrkSpec = TrackAndTruckParser.parseTruckSpec("XTRKB1.TRK", xtrkFile.readText())
    val xtrkProfile = TruckPhysicsProfile.fromSpec(xtrkSpec)

    // Verify parsed .TRK shift points, inertial properties, and axle geometry
    assertEquals(4500f, xtrkProfile.upshiftRpm, 1f)
    assertEquals(2000f, xtrkProfile.downshiftRpm, 1f)
    assertEquals(5501f, xtrkProfile.redlineRpm, 1f)
    assertEquals(4.636f, xtrkProfile.effectiveFinalDrive, 0.01f)
    assertEquals(2500f, xtrkProfile.ixx, 1f)
    assertEquals(-0.70f, xtrkProfile.frontAxleStaticYFt, 0.01f)
    assertEquals(-0.70f, xtrkProfile.rearAxleStaticYFt, 0.01f)
    assertEquals(1.375f, xtrkProfile.tireRadiusFt, 0.05f)
    assertEquals(1.25f, xtrkProfile.frontMaxCompressionFt, 0.001f)
    assertEquals(1.25f, xtrkProfile.rearMaxCompressionFt, 0.001f)
    assertEquals(0.50f, xtrkProfile.frontMaxAngleRad, 0.001f)
    assertEquals(0.50f, xtrkProfile.rearMaxAngleRad, 0.001f)
    assertEquals(5.0f, xtrkProfile.frontRightSpringArm, 0.001f)
    assertEquals(-5.0f, xtrkProfile.frontLeftSpringArm, 0.001f)
    assertEquals(5.0f, xtrkProfile.rearRightSpringArm, 0.001f)
    assertEquals(-5.0f, xtrkProfile.rearLeftSpringArm, 0.001f)
    assertEquals(1.75f, xtrkProfile.frontRightTireCF, 0.001f)
    assertEquals(1.75f, xtrkProfile.frontLeftTireCF, 0.001f)
    assertEquals(1.75f, xtrkProfile.rearRightTireCF, 0.001f)
    assertEquals(1.75f, xtrkProfile.rearLeftTireCF, 0.001f)
    assertEquals(0.0f, xtrkProfile.brakeBalance, 0.001f)
    assertEquals(0.0f, xtrkProfile.fuelWeightLbs, 0.001f)
    assertEquals(0.0f, xtrkProfile.drivetrainPctLoss, 0.001f)
    assertEquals(0.0f, xtrkProfile.engineFrictionCf, 0.001f)
    assertEquals(30.0f, xtrkProfile.redlineTimer, 0.001f)

    // Verify assembly-measured tire radius overrides the fallback when supplied
    val dummyModel =
      EvoModel3D(
        name = "xterray",
        formatLabel = "SMF",
        subMeshes = emptyList(),
        textureRefs = emptyList(),
        minBounds = Vec3(-3f, -1f, -7f),
        maxBounds = Vec3(3f, 5f, 7f),
        rawSummary = "",
      )
    val withBiggerTire =
      TruckPhysicsProfile.fromSpec(
        xtrkSpec,
        TruckAssemblyResult(
          spec = xtrkSpec,
          model = dummyModel,
          texturesByName = emptyMap(),
          primaryTexture = null,
          detailLevel = TruckDetailLevel.HIGH,
          activeFrontSuspType = SuspensionType.INDEPENDENT,
          activeRearSuspType = SuspensionType.LIVE_AXLE,
          activeFrontSpringType = SpringType.COIL_OVER_SHOCK,
          activeRearSpringType = SpringType.LEAF_SPRING,
          frontAxleSourceLabel = "front",
          rearAxleSourceLabel = "rear",
          bodyAssetFound = true,
          leftTireAssetFound = true,
          rightTireAssetFound = true,
          resolvedBodyName = "xterray.smf",
          resolvedLeftTireName = "xtire.smf",
          resolvedRightTireName = "xtire.smf",
          resolvedTireRadiusFt = 1.65f,
        ),
      )
    assertEquals(1.65f, withBiggerTire.tireRadiusFt, 0.01f)

    // Verify progressive upshifting 1 -> 2 -> 3 -> 4 and braking downshifts on both XTRKB1 and Default4x4
    for ((label, profile) in listOf("Default4x4" to TruckPhysicsProfile.fromSpec(null), "XTRKB1" to xtrkProfile)) {
      var st = TruckDrivePhysics.initialStateForTrack(flatTrack)
      val seenGears = linkedSetOf(st.gearIndex)
      repeat(300) {
        st = TruckDrivePhysics.step(st, TruckDriveInput(throttle = 1f), profile, flatTrack, 1f / 30f)
        seenGears += st.gearIndex
      }
      assertTrue("$label should shift progressively up into at least 4th gear (seen=$seenGears)", seenGears.containsAll(listOf(1, 2, 3, 4)))
      val topAccelGear = st.gearIndex
      assertTrue("$label should finish strong at high speed (mph=${st.mph})", st.mph > 65f)

      // Brake/decelerate until downshifting occurs
      repeat(120) {
        st = TruckDrivePhysics.step(st, TruckDriveInput(brakeReverse = 0.8f), profile, flatTrack, 1f / 30f)
      }
      assertTrue("$label should downshift from gear $topAccelGear during braking (now=${st.gearIndex})", st.gearIndex < topAccelGear)
    }

    // Custom .TRK shift point override (lower upshift_rpm -> shifts into 2nd earlier than XTRKB1's 4500 RPM)
    val earlyShiftSpec = xtrkSpec.copy(upshiftRpm = 3500f, downshiftRpm = 1600f)
    val earlyProfile = TruckPhysicsProfile.fromSpec(earlyShiftSpec)
    assertEquals(3500f, earlyProfile.upshiftRpm, 1f)
    assertEquals(1600f, earlyProfile.downshiftRpm, 1f)
    var sEarly = TruckDrivePhysics.initialStateForTrack(flatTrack)
    var sStd = TruckDrivePhysics.initialStateForTrack(flatTrack)
    var earlyShiftStep = -1
    var stdShiftStep = -1
    for (step in 1..90) {
      sEarly = TruckDrivePhysics.step(sEarly, TruckDriveInput(throttle = 1f), earlyProfile, flatTrack, 1f / 30f)
      sStd = TruckDrivePhysics.step(sStd, TruckDriveInput(throttle = 1f), xtrkProfile, flatTrack, 1f / 30f)
      if (earlyShiftStep < 0 && sEarly.gearIndex >= 2) earlyShiftStep = step
      if (stdShiftStep < 0 && sStd.gearIndex >= 2) stdShiftStep = step
    }
    assertTrue("Both should shift to 2nd (early=$earlyShiftStep, std=$stdShiftStep)", earlyShiftStep in 1 until stdShiftStep)
  }
}

