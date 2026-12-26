package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EvoTrackData
import com.example.model.TerrainSubdivision
import com.example.model.TerrainSurfaceMode
import com.example.render.EndlessTerrainBuilder
import com.example.render.TerrainSplineProcessor
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber
import kotlin.math.floor
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackExplorerPanel(
  track: EvoTrackData,
  uiState: EvoStudioUiState,
  onMove: (dx: Float, dz: Float) -> Unit,
  onJumpToStart: () -> Unit,
  onChangeRadius: (Int) -> Unit,
  onToggleShadows: () -> Unit,
  onToggleProps: () -> Unit,
  onToggleWaypoints: () -> Unit,
  onToggleCollisionBoxes: () -> Unit,
  onRotateTextures: (Int) -> Unit,
  onShiftTextureIndex: (Int) -> Unit,
  onToggleFlipX: () -> Unit,
  onToggleFlipY: () -> Unit,
  onResetTextureDebug: () -> Unit,
  onChangeSurfaceMode: (TerrainSurfaceMode) -> Unit,
  onChangeSubdivision: (TerrainSubdivision) -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val terrain = track.terrainData ?: return
  val effectiveMode = TerrainSplineProcessor.resolveEffectiveMode(uiState.terrainSurfaceMode, track.sitVersion)
  val effectiveSteps =
    EndlessTerrainBuilder.effectiveSubdivisionSteps(effectiveMode, uiState.terrainSubdivision, uiState.terrainRenderRadius)
  val tileX = terrain.wrapCoord(floor(uiState.terrainCenterX.toDouble()).toInt())
  val tileZ = terrain.wrapCoord(floor(uiState.terrainCenterZ.toDouble()).toInt())
  val heightFt = terrain.heightAt(tileX, tileZ)
  val rawClrIdx = terrain.clrIndexAt(tileX, tileZ)
  val clrIdx = if (rawClrIdx >= 0) rawClrIdx + uiState.terrainTexIndexOffset else rawClrIdx
  val activeTexName =
    if (clrIdx in terrain.texEntries.indices) terrain.texEntries[clrIdx].fileName else "—"

  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.fillMaxWidth().testTag("track_explorer_panel"),
  ) {
    Column(
      modifier =
        Modifier.heightIn(max = 310.dp)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "${track.name}${track.locale?.let { " • $it" } ?: ""}",
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          val texStatus =
            if (track.loadedTileTextureCount > 0) {
              "${track.loadedTileTextureCount}/${track.totalTileTextureCount} ART tiles"
            } else {
              "0/${track.totalTileTextureCount} ART tiles (elevation + tile shade)"
            }
          Text(
            text = "Tile ($tileX, $tileZ) • ${String.format("%.1f", heightFt)} ft • $activeTexName • $texStatus",
            style = MaterialTheme.typography.labelSmall,
            color = SageTeal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(onClick = onClose) {
          Icon(Icons.Default.Close, contentDescription = "Close track controls", modifier = Modifier.size(18.dp))
        }
      }

      HorizontalDivider()

      // Endless wrapping movement controls
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          OutlinedButton(
            onClick = { onMove(0f, -8f) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_move_north"),
          ) {
            Icon(Icons.Default.ArrowUpward, contentDescription = "Move north", modifier = Modifier.size(16.dp))
            Text("N")
          }
          OutlinedButton(
            onClick = { onMove(0f, 8f) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_move_south"),
          ) {
            Icon(Icons.Default.ArrowDownward, contentDescription = "Move south", modifier = Modifier.size(16.dp))
            Text("S")
          }
          OutlinedButton(
            onClick = { onMove(-8f, 0f) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_move_west"),
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Move west", modifier = Modifier.size(16.dp))
            Text("W")
          }
          OutlinedButton(
            onClick = { onMove(8f, 0f) },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_move_east"),
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Move east", modifier = Modifier.size(16.dp))
            Text("E")
          }
        }
        OutlinedButton(
          onClick = onJumpToStart,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          modifier = Modifier.testTag("track_jump_start"),
        ) {
          Icon(Icons.Default.MyLocation, contentDescription = "Jump to start", modifier = Modifier.size(16.dp))
          Text("Start")
        }
      }

      // Dynamic render distance slider (default ~40 tiles)
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "Radius: ${uiState.terrainRenderRadius}",
          style = MaterialTheme.typography.labelSmall,
          color = TrailAmber,
        )
        Slider(
          value = uiState.terrainRenderRadius.toFloat(),
          onValueChange = { onChangeRadius(it.roundToInt()) },
          valueRange = 16f..64f,
          modifier = Modifier.weight(1f).testTag("track_radius_slider"),
        )
        Text(
          text = "${uiState.terrainRenderRadius * 2}² tiles",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      // Surface Smoothing (Evo 1/2 splineRange vs MTM 1/2 & EvoR flattenRange)
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "Surface: ${effectiveMode.label} (SIT v${track.sitVersion})",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          TerrainSurfaceMode.entries.forEach { mode ->
            FilterChip(
              selected = uiState.terrainSurfaceMode == mode,
              onClick = { onChangeSurfaceMode(mode) },
              label = { Text(mode.shortLabel) },
              modifier = Modifier.testTag("track_surface_${mode.name.lowercase()}"),
            )
          }
        }
      }

      // Tile Sub-Grid Resolution (native Evo/MTM is 4×4)
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = "Sub-grid (${effectiveSteps}×${effectiveSteps}):",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TerrainSubdivision.entries.forEach { sub ->
          FilterChip(
            selected = uiState.terrainSubdivision == sub,
            onClick = { onChangeSubdivision(sub) },
            label = { Text(sub.label) },
            modifier = Modifier.testTag("track_subdiv_${sub.steps}x${sub.steps}"),
          )
        }
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        if (track.hasShadowMap) {
          FilterChip(
            selected = uiState.showTerrainShadows,
            onClick = onToggleShadows,
            label = { Text("Shadows (.SDW)") },
            modifier = Modifier.testTag("track_toggle_shadows"),
          )
        }
        if (track.placedObjects.isNotEmpty()) {
          val modelLabel =
            if (track.totalUniquePropModelCount > 0) {
              "Props (${track.loadedPropModelCount}/${track.totalUniquePropModelCount} SMF)"
            } else {
              "Props (${track.placedObjects.size})"
            }
          FilterChip(
            selected = uiState.showTrackProps,
            onClick = onToggleProps,
            label = { Text(modelLabel) },
            modifier = Modifier.testTag("track_toggle_props"),
          )
        }
        if (track.collisionBoxes.isNotEmpty()) {
          FilterChip(
            selected = uiState.showCollisionBoxes,
            onClick = onToggleCollisionBoxes,
            label = { Text("Boxes (${track.collisionBoxes.size})") },
            modifier = Modifier.testTag("track_toggle_collision_boxes"),
          )
        }
        if (track.waypoints.isNotEmpty()) {
          FilterChip(
            selected = uiState.showTrackWaypoints,
            onClick = onToggleWaypoints,
            label = { Text("Course (${track.waypoints.size})") },
            modifier = Modifier.testTag("track_toggle_waypoints"),
          )
        }
        track.backdropModelName?.let { backdrop ->
          Surface(
            shape = MaterialTheme.shapes.small,
            color = TelemetryBlue.copy(alpha = 0.14f),
          ) {
            Text(
              text = "Backdrop: $backdrop",
              style = MaterialTheme.typography.labelSmall,
              color = TelemetryBlue,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
          }
        }
      }

      HorizontalDivider()

      // Live Texture Alignment Debug Controls
      val rotDeg = uiState.terrainTexRotationOffset * 90
      val idxOff = uiState.terrainTexIndexOffset
      val idxOffLabel = if (idxOff > 0) "+$idxOff" else "$idxOff"
      val flipLabel =
        buildString {
          if (uiState.terrainTexFlipX) append("X")
          if (uiState.terrainTexFlipY) append("Y")
        }.ifEmpty { "None" }
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "Texture Debug: Rot +${rotDeg}° • Idx $idxOffLabel • Flip: $flipLabel",
          style = MaterialTheme.typography.labelSmall,
          color = TrailAmber,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          OutlinedButton(
            onClick = { onRotateTextures(-1) },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_panel_rot_minus_90"),
          ) {
            Text("-90°")
          }
          OutlinedButton(
            onClick = { onRotateTextures(1) },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_panel_rot_plus_90"),
          ) {
            Icon(Icons.Default.RotateRight, contentDescription = "Rotate textures 90 degrees", modifier = Modifier.size(16.dp))
            Text("+90°")
          }
          OutlinedButton(
            onClick = { onShiftTextureIndex(-1) },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_panel_idx_minus_1"),
          ) {
            Text("Idx -1")
          }
          OutlinedButton(
            onClick = { onShiftTextureIndex(1) },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.testTag("track_panel_idx_plus_1"),
          ) {
            Text("Idx +1")
          }
          FilterChip(
            selected = uiState.terrainTexFlipX,
            onClick = onToggleFlipX,
            label = { Text("Flip X") },
            modifier = Modifier.testTag("track_panel_flip_x"),
          )
          FilterChip(
            selected = uiState.terrainTexFlipY,
            onClick = onToggleFlipY,
            label = { Text("Flip Y") },
            modifier = Modifier.testTag("track_panel_flip_y"),
          )
          if (rotDeg != 0 || idxOff != 0 || uiState.terrainTexFlipX || uiState.terrainTexFlipY) {
            OutlinedButton(
              onClick = onResetTextureDebug,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              modifier = Modifier.testTag("track_debug_reset"),
            ) {
              Icon(Icons.Default.Refresh, contentDescription = "Reset texture debug offsets", modifier = Modifier.size(16.dp))
              Text("Reset")
            }
          }
        }
      }
    }
  }
}
