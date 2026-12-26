package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.render.Evo3DViewport
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

@Composable
fun ViewportScreen(
  uiState: EvoStudioUiState,
  onSelectAsset: (EvoAssetItem) -> Unit,
  onToggleWireframe: () -> Unit,
  onToggleAutoRotate: () -> Unit,
  onToggleGrid: () -> Unit,
  onClearStageTexture: () -> Unit,
  onOpenSource: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val sceneItems =
    uiState.catalog.filter {
      it.type == EvoAssetType.MODEL_3D || it.type == EvoAssetType.TRACK_DEF
    }

  val activeModel = uiState.activeModel
  val activeTrack = uiState.activeTrack

  Box(modifier = modifier.fillMaxSize()) {
    // OpenGL ES 2.0 3D Viewport
    Evo3DViewport(
      model = activeModel,
      track = activeTrack,
      texture = uiState.stageTexture,
      subMeshTextures = uiState.stageSubMeshTextures,
      wireframe = uiState.wireframeEnabled,
      autoRotate = uiState.autoRotateEnabled,
      showGrid = uiState.showGridEnabled,
      modifier = Modifier.fillMaxSize().testTag("gl_3d_viewport"),
    )

    // Top Floating Controls & Scene Switcher
    Column(
      modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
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
                imageVector = if (activeTrack != null) Icons.Default.Terrain else Icons.Default.ViewInAr,
                contentDescription = null,
                tint = if (activeTrack != null) SageTeal else TrailAmber,
              )
              Column {
                Text(
                  text = activeTrack?.name ?: activeModel?.name ?: "No 3D Asset Selected",
                  style = MaterialTheme.typography.titleMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = activeTrack?.formatLabel ?: activeModel?.formatLabel ?: "Pick an .SMF model or .LVL track",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Text(
              text = "Drag: Orbit • Pinch: Zoom",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          if (sceneItems.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              items(sceneItems, key = { it.id }) { item ->
                val isSelected =
                  item.id == uiState.activeModelItem?.id || item.id == uiState.activeTrackItem?.id
                FilterChip(
                  selected = isSelected,
                  onClick = { onSelectAsset(item) },
                  label = { Text(item.name, maxLines = 1) },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                      selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
              }
            }
          }

          // Render option toggles
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
              FilterChip(
                selected = uiState.wireframeEnabled,
                onClick = onToggleWireframe,
                leadingIcon = { Icon(Icons.Default.Polyline, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Wireframe") },
                modifier = Modifier.testTag("toggle_wireframe_chip"),
              )
            }
            item {
              FilterChip(
                selected = uiState.autoRotateEnabled,
                onClick = onToggleAutoRotate,
                leadingIcon = { Icon(Icons.Default.Autorenew, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Turntable") },
                modifier = Modifier.testTag("toggle_autorotate_chip"),
              )
            }
            item {
              FilterChip(
                selected = uiState.showGridEnabled,
                onClick = onToggleGrid,
                leadingIcon = { Icon(Icons.Default.GridOn, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Grid") },
                modifier = Modifier.testTag("toggle_grid_chip"),
              )
            }
            if (uiState.stageTexture != null) {
              item {
                FilterChip(
                  selected = true,
                  onClick = onClearStageTexture,
                  leadingIcon = { Icon(Icons.Default.LayersClear, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Tex: ${uiState.stageTexture.name}") },
                )
              }
            }
            if (uiState.activeTextItem != null) {
              item {
                FilterChip(
                  selected = false,
                  onClick = onOpenSource,
                  leadingIcon = { Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Source") },
                )
              }
            }
          }
        }
      }
    }

    // Bottom Telemetry Strip
    Surface(
      shape = MaterialTheme.shapes.medium,
      color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
    ) {
      if (activeModel != null) {
        val dx = activeModel.maxBounds.x - activeModel.minBounds.x
        val dy = activeModel.maxBounds.y - activeModel.minBounds.y
        val dz = activeModel.maxBounds.z - activeModel.minBounds.z
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          TelemetryStat("VERTICES", "${activeModel.totalVertices}", TrailAmber)
          TelemetryStat("FACES", "${activeModel.totalFaces}", SageTeal)
          TelemetryStat("MESHES", "${activeModel.subMeshes.size}", TelemetryBlue)
          TelemetryStat("EXTENT", String.format("%.1f×%.1f×%.1f", dx, dy, dz), MaterialTheme.colorScheme.onSurface)
        }
      } else if (activeTrack != null) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          TelemetryStat("GRID", "${activeTrack.terrainGridSize}²", SageTeal)
          TelemetryStat("HEIGHTMAP", if (activeTrack.hasRealHeightmap) "RAW" else "CONTOUR", TrailAmber)
          TelemetryStat("PROPS", "${activeTrack.placedObjects.size}", TelemetryBlue)
          TelemetryStat("WAYPOINTS", "${activeTrack.waypoints.size}", MaterialTheme.colorScheme.onSurface)
        }
      } else {
        Row(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          Icon(Icons.Default.Texture, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
          Spacer(Modifier.width(8.dp))
          Text(
            text = "Open an .SMF model or .LVL track from Archive to inspect in 3D.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
private fun TelemetryStat(label: String, value: String, color: androidx.compose.ui.graphics.Color) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.titleMedium, color = color)
  }
}
