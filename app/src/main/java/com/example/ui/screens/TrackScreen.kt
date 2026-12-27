package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import com.example.render.TerrainCullStats
import com.example.render.TerrainSplineProcessor
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

@Composable
fun TrackScreen(
  uiState: EvoStudioUiState,
  onImportFiles: () -> Unit,
  onSelectTrack: (EvoAssetItem) -> Unit,
  onToggleWireframe: () -> Unit,
  onToggleGrid: () -> Unit,
  onMoveTerrain: (Float, Float) -> Unit,
  onJumpTerrainToStart: () -> Unit,
  onChangeTerrainRadius: (Int) -> Unit,
  onChangeDistantRadius: (Int) -> Unit,
  onChangeDetailTexSize: (Int) -> Unit,
  onChangeDistantTexSize: (Int) -> Unit,
  onToggleCameraCulling: () -> Unit,
  onTerrainCullStats: (TerrainCullStats) -> Unit,
  onResetGraphicsDefaults: () -> Unit,
  onToggleTerrainShadows: () -> Unit,
  onToggleTrackProps: () -> Unit,
  onToggleTrackWaypoints: () -> Unit,
  onToggleCollisionBoxes: () -> Unit,
  onToggleFreeCamera: () -> Unit,
  onStepFreeCamera: (Float, Float, Float, Float, Float, Float) -> Unit,
  onChangeSurfaceMode: (TerrainSurfaceMode) -> Unit,
  onChangeSkyboxProjection: (SkyboxProjection) -> Unit,
  onChangeTimeOfDay: (TimeOfDay) -> Unit,
  onChangeWeather: (WeatherType) -> Unit,
  onChangeRainDropCount: (Int) -> Unit,
  onChangeSnowFlakeCount: (Int) -> Unit,
  onOpenSource: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val trackItems =
    remember(uiState.catalog) {
      uiState.catalog
        .filter { it.type == EvoAssetType.TRACK_DEF }
        .sortedBy { if (it.extension.equals("sit", ignoreCase = true)) 0 else 1 }
    }

  val activeTrack = uiState.activeTrack
  var showTrackPanel by remember(activeTrack?.name) { mutableStateOf(activeTrack?.terrainData != null) }
  var showGraphicsSheet by remember(activeTrack?.name) { mutableStateOf(false) }

  Box(modifier = modifier.fillMaxSize()) {
    if (activeTrack != null) {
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
        terrainCenterX = uiState.terrainCenterX,
        terrainCenterZ = uiState.terrainCenterZ,
        terrainRadius = uiState.terrainRenderRadius,
        terrainDistantRadius = uiState.terrainDistantRadius,
        distantTerrainBitmap = uiState.activeTrackDistantBitmap,
        distantTerrainVersion = uiState.activeTrackDistantVersion,
        cameraCullingEnabled = uiState.terrainCameraCullingEnabled,
        onTerrainCullStats = onTerrainCullStats,
        showTerrainShadows = uiState.showTerrainShadows,
        showTrackProps = uiState.showTrackProps,
        showTrackWaypoints = uiState.showTrackWaypoints,
        showCollisionBoxes = uiState.showCollisionBoxes,
        propAssets = uiState.activeTrackPropAssets,
        terrainSurfaceMode = uiState.terrainSurfaceMode,
        terrainSubdivision = uiState.terrainSubdivision,
        freeCameraEnabled = uiState.freeCameraEnabled,
        freeCameraYawDeg = uiState.freeCameraYawDeg,
        freeCameraPitchDeg = uiState.freeCameraPitchDeg,
        freeCameraHeightOffset = uiState.freeCameraHeightOffset,
        skyboxProjection = uiState.skyboxProjection,
        skyboxTexture = uiState.activeSkyboxTexture,
        timeOfDay = uiState.timeOfDay,
        weather = uiState.weather,
        rainDropCount = uiState.rainDropCount,
        snowFlakeCount = uiState.snowFlakeCount,
        weatherTextures = uiState.weatherSpriteTextures,
        modifier = Modifier.fillMaxSize().testTag("track_gl_viewport"),
      )
    }

    // Top Track Selector & Options Bar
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
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Default.Terrain,
                contentDescription = null,
                tint = SageTeal,
              )
              Column {
                Text(
                  text = activeTrack?.name ?: "No Track Selected",
                  style = MaterialTheme.typography.titleMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text =
                    activeTrack?.formatLabel
                      ?: "Load a .SIT or .LVL track to explore endless terrain",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
            Text(
              text =
                if (uiState.freeCameraEnabled) {
                  "Sticks: Move & Look"
                } else {
                  "Drag: Orbit • Pinch: Zoom"
                },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          if (trackItems.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              items(trackItems, key = { it.id }) { item ->
                val isSelected = item.id == uiState.activeTrackItem?.id
                FilterChip(
                  selected = isSelected,
                  onClick = { onSelectTrack(item) },
                  label = { Text(item.name, maxLines = 1) },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = SageTeal.copy(alpha = 0.24f),
                      selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                    ),
                  modifier = Modifier.testTag("track_select_chip_${item.name}"),
                )
              }
            }
          }

          if (activeTrack != null) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (activeTrack.terrainData != null) {
                val effMode = TerrainSplineProcessor.resolveEffectiveMode(uiState.terrainSurfaceMode, activeTrack.sitVersion)
                val nextMode =
                  when (effMode) {
                    TerrainSurfaceMode.SPLINE_EVO -> TerrainSurfaceMode.FLATTEN_MTM
                    TerrainSurfaceMode.FLATTEN_MTM -> TerrainSurfaceMode.RAW
                    TerrainSurfaceMode.RAW,
                    TerrainSurfaceMode.AUTO -> TerrainSurfaceMode.SPLINE_EVO
                  }
                item {
                  FilterChip(
                    selected = effMode != TerrainSurfaceMode.RAW,
                    onClick = { onChangeSurfaceMode(nextMode) },
                    leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Smooth: ${effMode.shortLabel}") },
                    colors =
                      FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TrailAmber.copy(alpha = 0.24f),
                        selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                      ),
                    modifier = Modifier.testTag("track_cycle_smoothing_chip"),
                  )
                }
                item {
                  FilterChip(
                    selected = uiState.freeCameraEnabled,
                    onClick = {
                      onToggleFreeCamera()
                      if (!uiState.freeCameraEnabled) {
                        showTrackPanel = false
                        showGraphicsSheet = false
                      }
                    },
                    leadingIcon = { Icon(Icons.Default.Videocam, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Free Cam") },
                    colors =
                      FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TelemetryBlue.copy(alpha = 0.28f),
                        selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                      ),
                    modifier = Modifier.testTag("track_free_cam_chip"),
                  )
                }
                if (activeTrack.collisionBoxes.isNotEmpty()) {
                  item {
                    FilterChip(
                      selected = uiState.showCollisionBoxes,
                      onClick = onToggleCollisionBoxes,
                      leadingIcon = { Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(16.dp)) },
                      label = { Text("Boxes (${activeTrack.collisionBoxes.size})") },
                      colors =
                        FilterChipDefaults.filterChipColors(
                          selectedContainerColor = TrailAmber.copy(alpha = 0.24f),
                          selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                        ),
                      modifier = Modifier.testTag("track_collision_boxes_chip"),
                    )
                  }
                }
                item {
                  FilterChip(
                    selected = showTrackPanel,
                    onClick = {
                      val next = !showTrackPanel
                      showTrackPanel = next
                      if (next) showGraphicsSheet = false
                    },
                    leadingIcon = { Icon(Icons.Default.Terrain, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Explore") },
                    colors =
                      FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SageTeal.copy(alpha = 0.24f),
                        selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                      ),
                    modifier = Modifier.testTag("toggle_track_panel_chip"),
                  )
                }
              }
              item {
                FilterChip(
                  selected = uiState.trackWireframeEnabled,
                  onClick = onToggleWireframe,
                  leadingIcon = { Icon(Icons.Default.Polyline, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Wireframe") },
                  modifier = Modifier.testTag("track_toggle_wireframe_chip"),
                )
              }
              item {
                FilterChip(
                  selected = uiState.trackShowGridEnabled,
                  onClick = onToggleGrid,
                  leadingIcon = { Icon(Icons.Default.GridOn, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Grid") },
                  modifier = Modifier.testTag("track_toggle_grid_chip"),
                )
              }
              if (uiState.activeTrackItem != null) {
                item {
                  FilterChip(
                    selected = false,
                    onClick = onOpenSource,
                    leadingIcon = { Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Source") },
                    modifier = Modifier.testTag("track_open_source_chip"),
                  )
                }
              }
            }
          }
        }
      }
    }

    // Empty state centered when no track is loaded
    if (activeTrack == null) {
      Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier =
          Modifier.align(Alignment.Center)
            .padding(24.dp)
            .fillMaxWidth()
            .testTag("tracks_empty_card"),
      ) {
        Column(
          modifier = Modifier.padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Terrain,
            contentDescription = null,
            tint = SageTeal,
            modifier = Modifier.size(40.dp),
          )
          Text("No Tracks Loaded", style = MaterialTheme.typography.titleLarge)
          Text(
            text = "Open a game folder or archive containing world/*.SIT, levels/*.LVL, and data/*.RAW files.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Button(
            onClick = onImportFiles,
            modifier = Modifier.testTag("tracks_import_button"),
          ) {
            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Import Track / POD")
          }
        }
      }
    }

    // Bottom Dock: Endless Terrain Explorer + Track Telemetry
    if (activeTrack != null) {
      Column(
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        AnimatedVisibility(visible = uiState.freeCameraEnabled && activeTrack.terrainData != null) {
          FreeCamJoystickOverlay(
            onStepCamera = onStepFreeCamera,
            modifier = Modifier.padding(bottom = 4.dp),
          )
        }

        AnimatedVisibility(visible = showGraphicsSheet && !uiState.freeCameraEnabled && activeTrack.terrainData != null) {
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

        AnimatedVisibility(visible = showTrackPanel && !showGraphicsSheet && !uiState.freeCameraEnabled && activeTrack.terrainData != null) {
          TrackExplorerPanel(
            track = activeTrack,
            uiState = uiState,
            onMove = onMoveTerrain,
            onJumpToStart = onJumpTerrainToStart,
            onChangeRadius = onChangeTerrainRadius,
            onToggleShadows = onToggleTerrainShadows,
            onToggleProps = onToggleTrackProps,
            onToggleWaypoints = onToggleTrackWaypoints,
            onToggleCollisionBoxes = onToggleCollisionBoxes,
            onChangeSurfaceMode = onChangeSurfaceMode,
            onOpenGraphicsSettings = {
              showTrackPanel = false
              showGraphicsSheet = true
            },
            onClose = { showTrackPanel = false },
          )
        }

        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (activeTrack.terrainData != null) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "${uiState.timeOfDay.label} • ${uiState.weather.label} (${uiState.weather.fogStartUnits.toInt()}–${uiState.weather.fogEndUnits.toInt()}u)",
                  style = MaterialTheme.typography.labelMedium,
                  color = SageTeal,
                  fontWeight = FontWeight.Medium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                FilterChip(
                  selected = showGraphicsSheet,
                  onClick = {
                    val next = !showGraphicsSheet
                    showGraphicsSheet = next
                    if (next) showTrackPanel = false
                  },
                  leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Graphics") },
                  shape = RoundedCornerShape(10.dp),
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = TrailAmber.copy(alpha = 0.28f),
                      selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                    ),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("track_graphics_settings_chip"),
                )
              }
              HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              if (activeTrack.terrainData != null) {
                TrackTelemetryStat(
                  "RANGE",
                  if (uiState.weather.disablesDistantMesh) {
                    "${uiState.terrainRenderRadius}/OFF"
                  } else {
                    "${uiState.terrainRenderRadius}/${uiState.terrainDistantRadius}"
                  },
                  SageTeal,
                )
                TrackTelemetryStat("TEX", "${uiState.terrainDetailTexSize}p", TelemetryBlue)
                TrackTelemetryStat("FAR TEX", "${uiState.terrainDistantTexSize}", TrailAmber)
                TrackTelemetryStat(
                  "CULLED",
                  if (uiState.terrainCameraCullingEnabled) "${uiState.terrainCullStats.culledPercent}%" else "OFF",
                  SageTeal,
                )
                TrackTelemetryStat(
                  "SMF",
                  if (activeTrack.totalUniquePropModelCount > 0) {
                    "${activeTrack.loadedPropModelCount}/${activeTrack.totalUniquePropModelCount}"
                  } else {
                    "${activeTrack.placedObjects.size}"
                  },
                  MaterialTheme.colorScheme.onSurface,
                )
              } else {
                TrackTelemetryStat("GRID", "${activeTrack.terrainGridSize}²", SageTeal)
                TrackTelemetryStat(
                  "HEIGHTMAP",
                  if (activeTrack.hasRealHeightmap) "RAW" else "CONTOUR",
                  TrailAmber,
                )
                TrackTelemetryStat("PROPS", "${activeTrack.placedObjects.size}", TelemetryBlue)
                TrackTelemetryStat("WAYPOINTS", "${activeTrack.waypoints.size}", MaterialTheme.colorScheme.onSurface)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TrackTelemetryStat(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.titleMedium, color = color)
  }
}
