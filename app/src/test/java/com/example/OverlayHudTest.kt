package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.SimBoxTypes
import com.example.data.SimRaceOverlayEngine
import com.example.data.TruckDriveInput
import com.example.data.TruckDrivePhysics
import com.example.data.TruckPhysicsProfile
import com.example.model.EvoTrackData
import com.example.model.TimeOfDay
import com.example.model.TrackCollisionBox
import com.example.model.TrackTerrainData
import com.example.model.TrackWaypoint
import com.example.ui.screens.DrivingBottomGaugesRow
import com.example.ui.screens.DrivingUpperOverlayRow
import com.example.ui.theme.Evo4x4Theme
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class OverlayHudTest {

  @get:Rule val composeTestRule = createComposeRule()

  private fun makeFlatLoopTrack(): EvoTrackData {
    val grid = 32
    val heights = FloatArray(grid * grid) { 10f }
    val terrain =
      TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = 10f,
        maxHeightFt = 10f,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    val cpBoxes =
      listOf(
        TrackCollisionBox(
          index = 0,
          x = 16f * 32f,
          y = 10f,
          z = 14f * 32f,
          lengthFt = 64f,
          widthFt = 64f,
          heightFt = 20f,
          yawDeg = 0f,
          pitchDeg = 0f,
          rollDeg = 0f,
          boxType = SimBoxTypes.BOX_CHECKPOINT,
        ),
        TrackCollisionBox(
          index = 1,
          x = 16f * 32f,
          y = 10f,
          z = 12f * 32f,
          lengthFt = 64f,
          widthFt = 64f,
          heightFt = 20f,
          yawDeg = 0f,
          pitchDeg = 0f,
          rollDeg = 0f,
          boxType = SimBoxTypes.BOX_CHECKPOINT,
        ),
      )
    return EvoTrackData(
      name = "Loop Track",
      formatLabel = "Test",
      heightmapName = null,
      groundTextureName = null,
      skyboxName = null,
      sunColor = null,
      fogColor = null,
      fogDistance = null,
      terrainGridSize = grid,
      terrainScaleXZ = 32f,
      terrainScaleY = 1f,
      heights = heights,
      hasRealHeightmap = true,
      placedObjects = emptyList(),
      waypoints =
        listOf(
          TrackWaypoint(1, 16f * 32f, 10f, 14f * 32f),
          TrackWaypoint(2, 16f * 32f, 10f, 12f * 32f),
        ),
      metadataPairs = emptyList(),
      terrainData = terrain,
      collisionBoxes = cpBoxes,
      sitVersion = 3,
    )
  }

  @Test
  fun simOverlay_formatsTimeAndOdometerExactParity() {
    assertEquals("00:00.000", SimRaceOverlayEngine.formatTime(0f))
    assertEquals("01:05.250", SimRaceOverlayEngine.formatTime(65.25f))
    assertEquals("+00:02.500", SimRaceOverlayEngine.formatTime(2.5f, includePlusOrMinus = true))
    assertEquals("-00:01.125", SimRaceOverlayEngine.formatTime(-1.125f, includePlusOrMinus = true))

    assertEquals("000001.5", SimRaceOverlayEngine.formatOdometer(5280.0 * 1.5, useMetricUnits = false))
    assertEquals("000001.6", SimRaceOverlayEngine.formatOdometer(5280.0, useMetricUnits = true))
  }

  @Test
  fun simOverlay_finderArrowPointsAndSwitchesGreenToRed() {
    // Heading North (0 deg -> -tileZ): target ahead (-tileZ) -> 0 rad
    val ahead = SimRaceOverlayEngine.computeRelativeFinderAngle(dxFt = 0f, dzFt = -100f, headingDeg = 0f)
    assertEquals(0f, ahead, 1e-3f)

    // Target East (+tileX) while facing North -> +90 deg (+PI/2)
    val east = SimRaceOverlayEngine.computeRelativeFinderAngle(dxFt = 100f, dzFt = 0f, headingDeg = 0f)
    assertEquals((PI * 0.5).toFloat(), east, 1e-3f)

    val track = makeFlatLoopTrack()
    var overlay = SimRaceOverlayEngine.initialOverlayState(track, tileX = 16f, tileZ = 16f, headingDeg = 0f)
    assertTrue(overlay.finderIsAhead)

    // Spin 180 deg South and advance several 30 Hz frames so smoothed arrow swings behind -> red
    repeat(30) {
      overlay =
        SimRaceOverlayEngine.step30Hz(
          prev = overlay,
          track = track,
          prevTileX = 16f,
          prevTileZ = 16f,
          nextTileX = 16f,
          nextTileZ = 16f,
          headingDeg = 180f,
          dt = 1f / 30f,
        )
    }
    assertFalse("Finder arrow should turn red when next checkpoint is behind truck", overlay.finderIsAhead)
  }

  @Test
  fun simOverlay_checkpointsAdvanceLapUpdateFastestAndLeadTrail() {
    val track = makeFlatLoopTrack()
    val profile = TruckPhysicsProfile.fromSpec(null)
    var state = TruckDrivePhysics.initialStateForTrack(track)

    // Drive North through both checkpoints at 16,14 and 16,12
    for (step in 0 until 210) {
      state = TruckDrivePhysics.step(state, TruckDriveInput(throttle = 1f), profile, track, 1f / 30f)
    }

    assertTrue("Odometer should accumulate distance > 0", state.overlay.odometerFt > 50.0)
    assertTrue(
      "Expected truck to cross at least one checkpoint or lap",
      state.overlay.lapsFinished >= 1 || state.overlay.nextCheckpointIndex >= 1,
    )

    // Deterministic synthetic lap 1 -> lap 2 check for Lead/Trail timing
    var synthetic = SimRaceOverlayEngine.initialOverlayState(track, tileX = 16f, tileZ = 16f, headingDeg = 0f)
    // Lap 1: CP0 in 1.0s, CP1 in 1.0s -> total 2.0s
    repeat(30) {
      synthetic = SimRaceOverlayEngine.step30Hz(synthetic, track, 16f, 16f, 16f, 15.5f, 0f, 1f / 30f)
    }
    synthetic = SimRaceOverlayEngine.step30Hz(synthetic, track, 16f, 15.5f, 16f, 14f, 0f, 1f / 30f)
    assertEquals(1, synthetic.nextCheckpointIndex)
    repeat(29) {
      synthetic = SimRaceOverlayEngine.step30Hz(synthetic, track, 16f, 14f, 16f, 13.5f, 0f, 1f / 30f)
    }
    synthetic = SimRaceOverlayEngine.step30Hz(synthetic, track, 16f, 13.5f, 16f, 12f, 0f, 1f / 30f)
    assertEquals(1, synthetic.lapsFinished)
    assertEquals(0, synthetic.nextCheckpointIndex)
    assertTrue(synthetic.fastestLapTimeSec > 1.5f)

    // Lap 2: cross CP0 faster (0.5s instead of ~1.0s) -> positive LEAD differential
    repeat(14) {
      synthetic = SimRaceOverlayEngine.step30Hz(synthetic, track, 16f, 16f, 16f, 15.5f, 0f, 1f / 30f)
    }
    synthetic = SimRaceOverlayEngine.step30Hz(synthetic, track, 16f, 15.5f, 16f, 14f, 0f, 1f / 30f)
    assertTrue(synthetic.hasLeadTrail)
    assertTrue("Expected positive LEAD time on faster lap", synthetic.leadTrailSec > 0.1f)
  }

  @Test
  fun verticalHud_rendersAllOverlayElementsOnPortraitScreen() {
    val track = makeFlatLoopTrack()
    val profile = TruckPhysicsProfile.fromSpec(null)
    val initial = TruckDrivePhysics.initialStateForTrack(track)
    val state =
      initial.copy(
        mph = 52.4f,
        rpm = 3850f,
        gearIndex = 3,
        overlay =
          initial.overlay.copy(
            odometerFt = 5280.0 * 12.3,
            raceTimeSec = 75.4f,
            currentLapTimeSec = 24.125f,
            previousLapTimeSec = 51.275f,
            fastestLapTimeSec = 51.275f,
            lapsFinished = 1,
            nextCheckpointIndex = 1,
            totalCheckpoints = 2,
          ),
      )

    composeTestRule.setContent {
      Evo4x4Theme {
        Box(modifier = Modifier.fillMaxSize()) {
          DrivingUpperOverlayRow(
            track = track,
            driveState = state,
            timeOfDay = TimeOfDay.NIGHT,
            distantBitmap = null,
            useMetricUnits = false,
            showInfoOverlay = true,
            onToggleInfoOverlay = {},
            modifier = Modifier.align(Alignment.TopCenter),
          )
          DrivingBottomGaugesRow(
            profile = profile,
            driveState = state,
            timeOfDay = TimeOfDay.NIGHT,
            useMetricUnits = false,
            showGraphicsSheet = false,
            onToggleGraphics = {},
            modifier = Modifier.align(Alignment.BottomCenter),
          )
        }
      }
    }

    composeTestRule.onNodeWithTag("drive_overlay_lap_info").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_overlay_finder").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_overlay_map").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_overlay_speedo").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_overlay_odometer").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_overlay_tach").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_gear_value").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_mph_value").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_rpm_value").assertIsDisplayed()
    composeTestRule.onNodeWithText("00:24.125").assertIsDisplayed()
    composeTestRule.onNodeWithText("LAP 02/03").assertIsDisplayed()
    composeTestRule.onNodeWithTag("drive_overlay_map").performClick()
    composeTestRule.onNodeWithText("RADAR").assertIsDisplayed()
  }
}
