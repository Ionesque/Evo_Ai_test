package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.SkyboxProjection
import com.example.model.TerrainSurfaceMode
import com.example.model.TimeOfDay
import com.example.model.WeatherType
import com.example.render.Evo3DViewport
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.SageTeal
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber
import kotlin.math.roundToInt

private enum class DrivePickerTarget {
  TRUCK,
  TRACK,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestDriveScreen(
  uiState: EvoStudioUiState,
  onImportFiles: () -> Unit,
  onSelectTruck: (EvoAssetItem) -> Unit,
  onSelectTrack: (EvoAssetItem) -> Unit,
  onStepDrive: (throttle: Float, brakeReverse: Float, steer: Float, dtSec: Float) -> Unit,
  onResetDrive: () -> Unit,
  onToggleLowRange: () -> Unit,
  onToggleHeadlights: () -> Unit,
  onToggleChaseCamera: () -> Unit,
  onToggleCollisionBoxes: () -> Unit,
  onChangeTerrainRadius: (Int) -> Unit,
  onChangeDistantRadius: (Int) -> Unit,
  onChangeDetailTexSize: (Int) -> Unit,
  onChangeDistantTexSize: (Int) -> Unit,
  onChangeSurfaceMode: (TerrainSurfaceMode) -> Unit,
  onChangeSkyboxProjection: (SkyboxProjection) -> Unit,
  onChangeTimeOfDay: (TimeOfDay) -> Unit,
  onChangeWeather: (WeatherType) -> Unit,
  onChangeRainDropCount: (Int) -> Unit,
  onChangeSnowFlakeCount: (Int) -> Unit,
  onToggleCameraCulling: () -> Unit,
  onResetGraphicsDefaults: () -> Unit,
  skidMarks: com.example.data.SkidMarkTracker? = null,
  modifier: Modifier = Modifier,
) {
  val truckItems =
    remember(uiState.catalog) {
      uiState.catalog.filter { it.type == EvoAssetType.TRUCK_DEF }
    }
  val trackItems =
    remember(uiState.catalog) {
      uiState.catalog
        .filter { it.type == EvoAssetType.TRACK_DEF }
        .sortedBy { if (it.extension.equals("sit", ignoreCase = true)) 0 else 1 }
    }

  val activeTrack = uiState.activeTrack
  val hasDrivableTerrain = activeTrack?.terrainData != null
  val profile = uiState.drivePhysicsProfile
  val driveState = uiState.driveState

  var steerInput by remember { mutableFloatStateOf(0f) }
  var throttlePressed by remember { mutableStateOf(false) }
  var brakePressed by remember { mutableStateOf(false) }
  var pickerTarget by remember { mutableStateOf<DrivePickerTarget?>(null) }
  var showGraphicsSheet by remember(activeTrack?.name) { mutableStateOf(false) }

  val latestOnStep by rememberUpdatedState(onStepDrive)

  LaunchedEffect(hasDrivableTerrain, uiState.isTrackLoading) {
    if (!hasDrivableTerrain || uiState.isTrackLoading) return@LaunchedEffect
    var lastNanos = withFrameNanos { it }
    while (true) {
      val now = withFrameNanos { it }
      val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
      lastNanos = now
      latestOnStep(
        if (throttlePressed) 1f else 0f,
        if (brakePressed) 1f else 0f,
        steerInput,
        dtSec,
      )
    }
  }

  Box(modifier = modifier.fillMaxSize()) {
    if (activeTrack != null && hasDrivableTerrain) {
      Evo3DViewport(
        model = null,
        track = activeTrack,
        texture = uiState.activeTrackTexture,
        terrainDetailTexture = uiState.activeTerrainDetailTexture,
        subMeshTextures = emptyMap(),
        hiddenPartIndices = emptySet(),
        wireframe = uiState.trackWireframeEnabled,
        autoRotate = false,
        showGrid = uiState.trackShowGridEnabled,
        terrainCenterX = driveState.tileX,
        terrainCenterZ = driveState.tileZ,
        terrainRadius = uiState.terrainRenderRadius,
        terrainDistantRadius = uiState.terrainDistantRadius,
        distantTerrainBitmap = uiState.activeTrackDistantBitmap,
        distantTerrainVersion = uiState.activeTrackDistantVersion,
        cameraCullingEnabled = uiState.terrainCameraCullingEnabled,
        showTerrainShadows = uiState.showTerrainShadows,
        showTrackProps = uiState.showTrackProps,
        showTrackWaypoints = uiState.showTrackWaypoints,
        showCollisionBoxes = uiState.showCollisionBoxes,
        propAssets = uiState.activeTrackPropAssets,
        terrainSurfaceMode = uiState.terrainSurfaceMode,
        terrainSubdivision = uiState.terrainSubdivision,
        freeCameraEnabled = false,
        playerModel = uiState.truckAssembly?.model,
        playerTexture = uiState.truckAssembly?.primaryTexture,
        playerSubMeshTextures = uiState.truckAssembly?.texturesByName ?: emptyMap(),
        playerYawDeg = driveState.headingDeg,
        playerPitchDeg = driveState.pitchDeg,
        playerRollDeg = driveState.rollDeg,
        playerYOffsetWorld = driveState.yOffsetWorld,
        playerArticulation =
          com.example.render.TruckArticulationState(
            wheelSteerDeg = driveState.wheelSteerDeg,
            wheelSpinDeg = driveState.wheelSpinDeg,
            wheelOffsetFlModel = driveState.wheelOffsetFlModel,
            wheelOffsetFrModel = driveState.wheelOffsetFrModel,
            wheelOffsetRlModel = driveState.wheelOffsetRlModel,
            wheelOffsetRrModel = driveState.wheelOffsetRrModel,
            frontAxleHeaveModel = driveState.frontAxleHeaveModel,
            frontAxleRollDeg = driveState.frontAxleRollDeg,
            rearAxleHeaveModel = driveState.rearAxleHeaveModel,
            rearAxleRollDeg = driveState.rearAxleRollDeg,
            frontSuspType = profile.frontSuspType,
            rearSuspType = profile.rearSuspType,
            tailLightIntensity =
              com.example.data.TruckDrivePhysics.computeTailLightIntensity(
                isBraking = driveState.isBraking,
                headlightsEnabled = uiState.driveHeadlightsEnabled,
              ),
            headlightsEnabled = uiState.driveHeadlightsEnabled,
            fogLightsInstalled = uiState.truckAssembly?.fogLightsInstalled == true,
            drivingLightsInstalled = uiState.truckAssembly?.drivingLightsInstalled == true,
            antennaPitchDeg = driveState.antenna.angPosZ * com.example.data.SimMath.RAD_TO_DEG,
            antennaRollDeg = -driveState.antenna.angPosX * com.example.data.SimMath.RAD_TO_DEG,
            driverHeadPitchDeg = driveState.driverHead.pitchDeg,
            driverHeadYawDeg = driveState.driverHead.yawDeg,
            driverHeadRollDeg = driveState.driverHead.rollDeg,
            driverHeadOffsetYModel = driveState.driverHead.offsetYFt,
          ),
        chaseCameraEnabled = uiState.driveChaseCameraEnabled,
        skyboxProjection = uiState.skyboxProjection,
        skyboxTexture = uiState.activeSkyboxTexture,
        timeOfDay = uiState.timeOfDay,
        weather = uiState.weather,
        rainDropCount = uiState.rainDropCount,
        snowFlakeCount = uiState.snowFlakeCount,
        weatherTextures = uiState.weatherSpriteTextures,
        skidMarks = skidMarks,
        skidMarksVersion = uiState.skidMarksVersion,
        modifier = Modifier.fillMaxSize().testTag("drive_gl_viewport"),
      )
    }

    // Top Truck & Track Switcher + Physics Profile HUD
    Column(
      modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            DriveSelectorPill(
              icon = Icons.Default.DirectionsCar,
              title = "Truck",
              value = uiState.activeTruckSpec?.name ?: uiState.activeTruckItem?.name ?: "Select Truck",
              accent = TrailAmber,
              onClick = { pickerTarget = DrivePickerTarget.TRUCK },
              modifier = Modifier.weight(1f).testTag("drive_change_truck_button"),
            )
            DriveSelectorPill(
              icon = Icons.Default.Terrain,
              title = "Track",
              value = activeTrack?.name ?: uiState.activeTrackItem?.name ?: "Select Track",
              accent = SageTeal,
              onClick = { pickerTarget = DrivePickerTarget.TRACK },
              modifier = Modifier.weight(1f).testTag("drive_change_track_button"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text =
                "${profile.horsepower.roundToInt()} HP • ${profile.dryWeightLbs.roundToInt()} lb • " +
                  "${profile.driveTypeLabel} • Top ~${profile.estimatedTopMph.roundToInt()} mph",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f).testTag("drive_physics_summary"),
            )
          }

          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
              FilterChip(
                selected = driveState.lowRange,
                onClick = onToggleLowRange,
                leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(if (driveState.lowRange) "4LO" else "4HI") },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = TrailAmber.copy(alpha = 0.28f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.testTag("drive_low_range_chip"),
              )
            }
            item {
              val drivingLightsOn = uiState.truckAssembly?.drivingLightsInstalled == true
              FilterChip(
                selected = uiState.driveHeadlightsEnabled,
                onClick = onToggleHeadlights,
                leadingIcon = { Icon(Icons.Default.LightMode, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = {
                  Text(
                    when {
                      !uiState.driveHeadlightsEnabled -> "Lights"
                      drivingLightsOn -> "Lights • Blue"
                      else -> "Lights On"
                    },
                  )
                },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = (if (drivingLightsOn) TelemetryBlue else TrailAmber).copy(alpha = 0.28f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.testTag("drive_headlights_chip"),
              )
            }
            item {
              FilterChip(
                selected = uiState.driveChaseCameraEnabled,
                onClick = onToggleChaseCamera,
                leadingIcon = { Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(if (uiState.driveChaseCameraEnabled) "Chase Cam" else "Orbit Cam") },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = TelemetryBlue.copy(alpha = 0.26f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.testTag("drive_chase_cam_chip"),
              )
            }
            if ((activeTrack?.collisionBoxes?.size ?: 0) > 0) {
              item {
                FilterChip(
                  selected = uiState.showCollisionBoxes,
                  onClick = onToggleCollisionBoxes,
                  leadingIcon = { Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Boxes") },
                  modifier = Modifier.testTag("drive_boxes_chip"),
                )
              }
            }
            item {
              FilterChip(
                selected = false,
                onClick = onResetDrive,
                leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Reset") },
                modifier = Modifier.testTag("drive_reset_chip"),
              )
            }
          }
        }
      }
    }

    // Empty state if no endless .SIT/.LVL track terrain is loaded
    if (!hasDrivableTerrain) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier =
          Modifier
            .align(Alignment.Center)
            .padding(24.dp)
            .fillMaxWidth()
            .testTag("drive_empty_card"),
      ) {
        Column(
          modifier = Modifier.padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Default.DirectionsCar,
            contentDescription = null,
            tint = TrailAmber,
            modifier = Modifier.size(40.dp),
          )
          Text("Test Drive Ready", style = MaterialTheme.typography.titleLarge)
          Text(
            text = "Select a 256×256 .SIT/.LVL track and a .TRK vehicle to test-drive with real-time .TRK drivetrain & suspension physics.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (trackItems.isNotEmpty()) {
              Button(
                onClick = { pickerTarget = DrivePickerTarget.TRACK },
                modifier = Modifier.testTag("drive_empty_pick_track"),
              ) {
                Icon(Icons.Default.Terrain, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Choose Track")
              }
            }
            Button(
              onClick = onImportFiles,
              modifier = Modifier.testTag("drive_empty_import"),
            ) {
              Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Import Files")
            }
          }
        }
      }
    }

    // Bottom Graphics Drawer + Telemetry + Multi-Touch Steer & Pedals
    if (hasDrivableTerrain && activeTrack != null) {
      Column(
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        AnimatedVisibility(visible = showGraphicsSheet) {
          TerrainGraphicsSettingsSheet(
            track = activeTrack,
            uiState = uiState,
            onChangeDetailDistance = onChangeTerrainRadius,
            onChangeDistantDistance = onChangeDistantRadius,
            onChangeDetailTexSize = onChangeDetailTexSize,
            onChangeDistantTexSize = onChangeDistantTexSize,
            onChangeSurfaceMode = onChangeSurfaceMode,
            onChangeSkyboxProjection = onChangeSkyboxProjection,
            onChangeTimeOfDay = onChangeTimeOfDay,
            onChangeWeather = onChangeWeather,
            onChangeRainDropCount = onChangeRainDropCount,
            onChangeSnowFlakeCount = onChangeSnowFlakeCount,
            onToggleCameraCulling = onToggleCameraCulling,
            onResetDefaults = onResetGraphicsDefaults,
            onClose = { showGraphicsSheet = false },
          )
        }

        AnimatedVisibility(visible = !showGraphicsSheet) {
          // Multi-touch Driving Controls: Left Steer Slider Pad, Right Brake/Rev + Gas Pedals
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
          ) {
            SteeringBarControl(
              steerValue = steerInput,
              onSteerChanged = { steerInput = it },
              modifier = Modifier.width(172.dp).testTag("drive_steer_pad"),
            )

            Row(
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.Bottom,
            ) {
              PedalHoldButton(
                label = if (driveState.speedFtPerSec > 2.5f) "BRAKE" else "REV",
                active = brakePressed,
                activeColor = SignalCrimson,
                contentDesc = "Brake or reverse pedal",
                onPressedChanged = { brakePressed = it },
                modifier = Modifier.testTag("drive_brake_button"),
              )
              PedalHoldButton(
                label = "GAS",
                active = throttlePressed,
                activeColor = SageTeal,
                contentDesc = "Throttle gas pedal",
                onPressedChanged = { throttlePressed = it },
                modifier = Modifier.testTag("drive_throttle_button"),
              )
            }
          }
        }

        // Live Telemetry Strip + Bottom Graphics Menu Action
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              val isFrozenIce = uiState.weather == WeatherType.SNOW && activeTrack.hasActiveWaterPlane
              Text(
                text =
                  if (isFrozenIce) {
                    "${uiState.timeOfDay.label} • ${uiState.weather.label} • Frozen Water"
                  } else {
                    "${uiState.timeOfDay.label} • ${uiState.weather.label} (${uiState.weather.fogStartUnits.toInt()}–${uiState.weather.fogEndUnits.toInt()}u)"
                  },
                style = MaterialTheme.typography.labelMedium,
                color = SageTeal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              FilterChip(
                selected = showGraphicsSheet,
                onClick = { showGraphicsSheet = !showGraphicsSheet },
                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Graphics") },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = TrailAmber.copy(alpha = 0.28f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("drive_bottom_graphics_button"),
              )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              DriveTelemetryCell("MPH", "${driveState.mph.roundToInt()}", SageTeal, Modifier.testTag("drive_mph_value"))
              DriveTelemetryCell(
                "GEAR",
                if (driveState.lowRange && driveState.gearIndex > 0) "${driveState.gearLabel}L" else driveState.gearLabel,
                TrailAmber,
                Modifier.testTag("drive_gear_value"),
              )
              DriveTelemetryCell("RPM", "${driveState.rpm.roundToInt()}", TelemetryBlue, Modifier.testTag("drive_rpm_value"))
              DriveTelemetryCell("SLOPE", "${driveState.slopeDeg.roundToInt()}°", MaterialTheme.colorScheme.onSurface)
              if (driveState.isColliding) {
                DriveTelemetryCell("IMPACT", "HIT", SignalCrimson)
              } else if (driveState.isAirborne) {
                DriveTelemetryCell("AIR", "JUMP", TrailAmber)
              }
            }
            val rpmFraction = (driveState.rpm / profile.redlineRpm.coerceAtLeast(1000f)).coerceIn(0f, 1f)
            LinearProgressIndicator(
              progress = { rpmFraction },
              color = if (rpmFraction > 0.86f) SignalCrimson else TelemetryBlue,
              trackColor = MaterialTheme.colorScheme.surfaceVariant,
              modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
            )
          }
        }
      }
    }

    // Truck / Track Picker Modal Bottom Sheet
    pickerTarget?.let { target ->
      ModalBottomSheet(
        onDismissRequest = { pickerTarget = null },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = if (target == DrivePickerTarget.TRUCK) "Select Truck (.TRK)" else "Select Track (.SIT / .LVL)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
          )
          val itemsList = if (target == DrivePickerTarget.TRUCK) truckItems else trackItems
          if (itemsList.isEmpty()) {
            Text(
              text = "No matching assets in workspace. Import a game folder or .POD archive first.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(vertical = 12.dp),
            )
          } else {
            LazyColumn(
              modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              items(itemsList, key = { it.id }) { item ->
                val isSelected =
                  if (target == DrivePickerTarget.TRUCK) {
                    item.id == uiState.activeTruckItem?.id
                  } else {
                    item.id == uiState.activeTrackItem?.id
                  }
                ListItem(
                  headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                  supportingContent = { Text(item.relativePath, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                  leadingContent = {
                    Icon(
                      imageVector = if (target == DrivePickerTarget.TRUCK) Icons.Default.DirectionsCar else Icons.Default.Terrain,
                      contentDescription = null,
                      tint = if (isSelected) SageTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  },
                  trailingContent = {
                    if (isSelected) {
                      Icon(Icons.Default.Check, contentDescription = "Selected", tint = SageTeal)
                    }
                  },
                  modifier =
                    Modifier
                      .clip(RoundedCornerShape(12.dp))
                      .clickable {
                        pickerTarget = null
                        if (target == DrivePickerTarget.TRUCK) {
                          onSelectTruck(item)
                        } else {
                          onSelectTrack(item)
                        }
                      }
                      .testTag(
                        if (target == DrivePickerTarget.TRUCK) {
                          "drive_pick_truck_${item.name}"
                        } else {
                          "drive_pick_track_${item.name}"
                        },
                      ),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DriveSelectorPill(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  value: String,
  accent: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.86f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    modifier = modifier.heightIn(min = 48.dp),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(18.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
          text = value,
          style = MaterialTheme.typography.labelLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Icon(
        imageVector = Icons.Default.SwapHoriz,
        contentDescription = "Change $title",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun SteeringBarControl(
  steerValue: Float,
  onSteerChanged: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  var dragging by remember { mutableStateOf(false) }
  val bg = MaterialTheme.colorScheme.surface.copy(alpha = if (dragging) 0.82f else 0.68f)
  val border = if (dragging) TelemetryBlue else MaterialTheme.colorScheme.outlineVariant

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
    modifier = modifier,
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxWidth()
          .height(64.dp)
          .semantics { contentDescription = "Steering slider pad" }
          .pointerInput(Unit) {
            awaitEachGesture {
              val down = awaitFirstDown(requireUnconsumed = false)
              val pointerId = down.id
              val halfW = (this.size.width * 0.42f).coerceAtLeast(1f)
              val centerX = this.size.width * 0.5f

              fun updateX(posX: Float) {
                val norm = ((posX - centerX) / halfW).coerceIn(-1f, 1f)
                onSteerChanged(norm)
              }

              dragging = true
              down.consume()
              updateX(down.position.x)

              try {
                while (true) {
                  val event = awaitPointerEvent()
                  val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                  if (!change.pressed) {
                    change.consume()
                    break
                  }
                  change.consume()
                  updateX(change.position.x)
                }
              } finally {
                dragging = false
                onSteerChanged(0f)
              }
            }
          },
    ) {
      Canvas(modifier = Modifier.matchParentSize()) {
        val r = 16.dp.toPx()
        drawRoundRect(
          color = bg,
          cornerRadius = CornerRadius(r, r),
        )
        drawRoundRect(
          color = border,
          cornerRadius = CornerRadius(r, r),
          style = Stroke(width = 2.dp.toPx()),
        )
        val midY = size.height * 0.5f
        val pad = 26.dp.toPx()
        val trackLeft = pad
        val trackRight = size.width - pad
        drawLine(
          color = Color.White.copy(alpha = 0.25f),
          start = Offset(trackLeft, midY),
          end = Offset(trackRight, midY),
          strokeWidth = 3.dp.toPx(),
        )
        val centerX = size.width * 0.5f
        drawLine(
          color = Color.White.copy(alpha = 0.4f),
          start = Offset(centerX, midY - 10.dp.toPx()),
          end = Offset(centerX, midY + 10.dp.toPx()),
          strokeWidth = 1.5.dp.toPx(),
        )
        val knobX = centerX + steerValue * ((trackRight - trackLeft) * 0.5f)
        val knobR = 20.dp.toPx()
        drawCircle(
          color = TelemetryBlue.copy(alpha = if (dragging) 0.92f else 0.72f),
          radius = knobR,
          center = Offset(knobX, midY),
        )
        drawCircle(
          color = Color.White.copy(alpha = 0.85f),
          radius = knobR,
          center = Offset(knobX, midY),
          style = Stroke(width = 1.5.dp.toPx()),
        )
      }
    }
    Text(
      text = "STEER",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
    )
  }
}

@Composable
private fun PedalHoldButton(
  label: String,
  active: Boolean,
  activeColor: Color,
  contentDesc: String,
  onPressedChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = if (active) activeColor.copy(alpha = 0.88f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
    border = BorderStroke(2.dp, if (active) activeColor else MaterialTheme.colorScheme.outlineVariant),
    modifier =
      modifier
        .size(width = 76.dp, height = 76.dp)
        .semantics { contentDescription = contentDesc }
        .pointerInput(Unit) {
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            onPressedChanged(true)
            try {
              do {
                val event = awaitPointerEvent()
              } while (event.changes.any { it.pressed })
            } finally {
              onPressedChanged(false)
            }
          }
        },
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = if (active) Color.Black else MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun DriveTelemetryCell(
  label: String,
  value: String,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color)
  }
}
