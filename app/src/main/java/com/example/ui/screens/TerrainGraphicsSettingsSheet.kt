package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.EvoTrackData
import com.example.model.SkyboxProjection
import com.example.model.TerrainGraphicsSettings
import com.example.model.TerrainSurfaceMode
import com.example.model.TimeOfDay
import com.example.model.WeatherType
import com.example.render.TerrainSplineProcessor
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TerrainGraphicsSettingsSheet(
  track: EvoTrackData,
  uiState: EvoStudioUiState,
  onChangeDetailDistance: (Int) -> Unit,
  onChangeDistantDistance: (Int) -> Unit,
  onChangeDetailTexSize: (Int) -> Unit,
  onChangeDistantTexSize: (Int) -> Unit,
  onChangeSurfaceMode: (TerrainSurfaceMode) -> Unit,
  onChangeSkyboxProjection: (SkyboxProjection) -> Unit,
  onChangeTimeOfDay: (TimeOfDay) -> Unit,
  onChangeWeather: (WeatherType) -> Unit,
  onChangeRainDropCount: (Int) -> Unit,
  onChangeSnowFlakeCount: (Int) -> Unit,
  onToggleCameraCulling: () -> Unit,
  onResetDefaults: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val detailDist = uiState.terrainRenderRadius
  val distantDist = uiState.terrainDistantRadius.coerceAtLeast(detailDist)
  val effectiveMode = TerrainSplineProcessor.resolveEffectiveMode(uiState.terrainSurfaceMode, track.sitVersion)
  val cullStats = uiState.terrainCullStats

  Surface(
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
    tonalElevation = 6.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    modifier = modifier.fillMaxWidth().testTag("terrain_graphics_settings_sheet"),
  ) {
    Column(
      modifier =
        Modifier.heightIn(max = 430.dp)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 14.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      // Header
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
            imageVector = Icons.Default.Tune,
            contentDescription = null,
            tint = TrailAmber,
            modifier = Modifier.size(20.dp),
          )
          Column {
            Text(
              text = "Graphics & Atmosphere",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "Time of day, weather, fog, skybox & terrain range",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          if (uiState.isRebuildingTerrainTextures) {
            CircularProgressIndicator(
              strokeWidth = 2.dp,
              color = TrailAmber,
              modifier = Modifier.size(16.dp).testTag("terrain_baking_indicator"),
            )
          }
        }
        TextButton(
          onClick = onResetDefaults,
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
          modifier = Modifier.heightIn(min = 48.dp).testTag("terrain_graphics_reset_button"),
        ) {
          Icon(Icons.Default.Refresh, contentDescription = "Reset to Evo 2 defaults", modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Evo 2", style = MaterialTheme.typography.labelMedium)
        }
        IconButton(
          onClick = onClose,
          modifier = Modifier.testTag("terrain_graphics_close_button"),
        ) {
          Icon(Icons.Default.Close, contentDescription = "Close graphics settings", modifier = Modifier.size(20.dp))
        }
      }

      HorizontalDivider()

      // Time of Day & Weather Settings
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SettingHeaderRow(
          title = "Time of Day",
          badge = uiState.timeOfDay.label,
          badgeColor = TrailAmber,
          subtitle = "Sky texture, ambient fill & sun lighting intensity",
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          TimeOfDay.entries.forEach { tod ->
            FilterChip(
              selected = uiState.timeOfDay == tod,
              onClick = { onChangeTimeOfDay(tod) },
              label = { Text(tod.label) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = TrailAmber.copy(alpha = 0.26f),
                  selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
              modifier = Modifier.testTag("tod_${tod.name.lowercase()}"),
            )
          }
        }

        Spacer(Modifier.height(2.dp))
        SettingHeaderRow(
          title = "Weather",
          badge = uiState.weather.summaryBadge,
          badgeColor = if (uiState.weather.disablesDistantMesh) TelemetryBlue else SageTeal,
          subtitle =
            if (uiState.weather.disablesDistantMesh) {
              "Fog ${uiState.weather.fogStartUnits.toInt()}–${uiState.weather.fogEndUnits.toInt()}u • distant terrain disabled"
            } else {
              "Distant haze ${uiState.weather.fogStartUnits.toInt()}–${uiState.weather.fogEndUnits.toInt()}u • clear view"
            },
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          WeatherType.entries.forEach { w ->
            FilterChip(
              selected = uiState.weather == w,
              onClick = { onChangeWeather(w) },
              label = { Text(w.label) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = TelemetryBlue.copy(alpha = 0.26f),
                  selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
              modifier = Modifier.testTag("weather_${w.name.lowercase()}"),
            )
          }
        }

        Spacer(Modifier.height(2.dp))
        Text("Skybox Projection", style = MaterialTheme.typography.labelMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          SkyboxProjection.entries.forEach { proj ->
            FilterChip(
              selected = uiState.skyboxProjection == proj,
              onClick = { onChangeSkyboxProjection(proj) },
              label = { Text(proj.label) },
              modifier = Modifier.testTag("skybox_proj_${proj.name.lowercase()}"),
            )
          }
        }
      }

      // Visible Raindrops & Snowflakes Density Sliders
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingHeaderRow(
          title = "Visible Raindrops",
          badge = "${uiState.rainDropCount}",
          badgeColor = TelemetryBlue,
          subtitle = "Falling rain streaks + ground & water splashes (rain4.wav loop)",
        )
        Slider(
          value = uiState.rainDropCount.toFloat(),
          onValueChange = { onChangeRainDropCount(it.roundToInt()) },
          valueRange =
            TerrainGraphicsSettings.RAIN_COUNT_MIN.toFloat()..
              TerrainGraphicsSettings.RAIN_COUNT_MAX.toFloat(),
          colors = SliderDefaults.colors(thumbColor = TelemetryBlue, activeTrackColor = TelemetryBlue),
          modifier = Modifier.fillMaxWidth().testTag("graphics_rain_count_slider"),
        )
      }

      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingHeaderRow(
          title = "Visible Snowflakes",
          badge = "${uiState.snowFlakeCount}",
          badgeColor = SageTeal,
          subtitle = "16-sprite lazy breeze snowfall • freezes track water solid",
        )
        Slider(
          value = uiState.snowFlakeCount.toFloat(),
          onValueChange = { onChangeSnowFlakeCount(it.roundToInt()) },
          valueRange =
            TerrainGraphicsSettings.SNOW_COUNT_MIN.toFloat()..
              TerrainGraphicsSettings.SNOW_COUNT_MAX.toFloat(),
          colors = SliderDefaults.colors(thumbColor = SageTeal, activeTrackColor = SageTeal),
          modifier = Modifier.fillMaxWidth().testTag("graphics_snow_count_slider"),
        )
      }

      HorizontalDivider()

      // Visual Dual-Ring & Camera Culling Radar
      TerrainRingDiagram(
        detailDistance = detailDist,
        distantDistance = distantDist,
        distantDisabledByWeather = uiState.weather.disablesDistantMesh,
        cullingEnabled = uiState.terrainCameraCullingEnabled,
        visibleDetailTiles = cullStats.visibleDetailTiles,
        visibleDistantTiles = cullStats.visibleDistantTiles,
        culledPercent = cullStats.culledPercent,
        detailTexSize = uiState.terrainDetailTexSize,
        distantTexSize = uiState.terrainDistantTexSize,
      )

      // Detail Distance (10 to 40 altitude points)
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingHeaderRow(
          title = "Detail Distance",
          badge = "$detailDist pts",
          badgeColor = SageTeal,
          subtitle = "High-detail terrain ring with per-tile textures",
        )
        Slider(
          value = detailDist.toFloat(),
          onValueChange = { onChangeDetailDistance(it.roundToInt()) },
          valueRange =
            TerrainGraphicsSettings.DETAIL_DISTANCE_MIN.toFloat()..
              TerrainGraphicsSettings.DETAIL_DISTANCE_MAX.toFloat(),
          steps =
            (TerrainGraphicsSettings.DETAIL_DISTANCE_MAX -
              TerrainGraphicsSettings.DETAIL_DISTANCE_MIN - 1).coerceAtLeast(0),
          colors = SliderDefaults.colors(thumbColor = SageTeal, activeTrackColor = SageTeal),
          modifier = Modifier.fillMaxWidth().testTag("graphics_detail_distance_slider"),
        )
      }

      // Distant Terrain Distance (detailDistance to 80 altitude points)
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val distantEnabled = !uiState.weather.disablesDistantMesh && distantDist > detailDist
        SettingHeaderRow(
          title = "Distant Terrain",
          badge =
            when {
              uiState.weather.disablesDistantMesh -> "Off (${uiState.weather.label})"
              distantEnabled -> "$detailDist–$distantDist pts"
              else -> "Off ($detailDist pts)"
            },
          badgeColor = TrailAmber,
          subtitle = "Full 360° mesh lowered vertically • auto-disabled in fog/rain/snow",
        )
        val minDistant = detailDist.toFloat()
        val maxDistant = TerrainGraphicsSettings.DISTANT_DISTANCE_MAX.toFloat()
        Slider(
          value = distantDist.toFloat().coerceIn(minDistant, maxDistant),
          onValueChange = { onChangeDistantDistance(it.roundToInt()) },
          valueRange = minDistant..maxDistant,
          enabled = !uiState.weather.disablesDistantMesh && minDistant < maxDistant,
          colors = SliderDefaults.colors(thumbColor = TrailAmber, activeTrackColor = TrailAmber),
          modifier = Modifier.fillMaxWidth().testTag("graphics_distant_distance_slider"),
        )
      }

      // Detail Terrain Textures (16, 32, 64 px)
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SettingHeaderRow(
          title = "Detail Tile Textures",
          badge = "${uiState.terrainDetailTexSize}×${uiState.terrainDetailTexSize}",
          badgeColor = SageTeal,
          subtitle = "Atlas cell size per tile inside detail range",
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          TerrainGraphicsSettings.DETAIL_TEX_SIZES.forEach { px ->
            FilterChip(
              selected = uiState.terrainDetailTexSize == px,
              onClick = { onChangeDetailTexSize(px) },
              label = { Text("${px} px") },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = SageTeal.copy(alpha = 0.26f),
                  selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
              modifier = Modifier.testTag("graphics_detail_tex_${px}"),
            )
          }
        }
      }

      // Distant Single Merged Texture Resolution (512 to 4096 powers of 2)
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val estMb =
          when (uiState.terrainDistantTexSize) {
            512 -> "0.5 MB"
            1024 -> "2 MB"
            2048 -> "8 MB"
            4096 -> "32 MB"
            else -> ""
          }
        SettingHeaderRow(
          title = "Distant Merged Texture",
          badge = "${uiState.terrainDistantTexSize}² ($estMb)",
          badgeColor = TrailAmber,
          subtitle = "Whole-world map (RGB565) for distant terrain",
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          TerrainGraphicsSettings.DISTANT_TEX_SIZES.forEach { px ->
            FilterChip(
              selected = uiState.terrainDistantTexSize == px,
              onClick = { onChangeDistantTexSize(px) },
              label = { Text("$px") },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = TrailAmber.copy(alpha = 0.26f),
                  selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
              modifier = Modifier.testTag("graphics_distant_tex_${px}"),
            )
          }
        }
      }

      // Surface Smoothing Mode
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SettingHeaderRow(
          title = "Surface Smoothing",
          badge = effectiveMode.shortLabel,
          badgeColor = MaterialTheme.colorScheme.onSurface,
          subtitle = effectiveMode.label,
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
              modifier = Modifier.testTag("graphics_surface_${mode.name.lowercase()}"),
            )
          }
        }
      }

      HorizontalDivider()

      // Detail-Only Behind-Camera Culling Toggle
      Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
          Text(
            text = "Detail Ring Culling",
            style = MaterialTheme.typography.titleSmall,
          )
          Text(
            text =
              if (uiState.terrainCameraCullingEnabled) {
                "Detail culling active (${cullStats.visibleDetailTiles}/${cullStats.totalDetailTiles}) • distant mesh stays 360°"
              } else {
                "Off (Recommended) — smooth 360° camera with zero rebuild stutter"
              },
            style = MaterialTheme.typography.labelSmall,
            color = if (uiState.terrainCameraCullingEnabled) SageTeal else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = uiState.terrainCameraCullingEnabled,
          onCheckedChange = { onToggleCameraCulling() },
          modifier = Modifier.testTag("graphics_camera_culling_switch"),
        )
      }
    }
  }
}

@Composable
private fun SettingHeaderRow(
  title: String,
  badge: String,
  badgeColor: androidx.compose.ui.graphics.Color,
  subtitle: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleSmall)
      Text(
        subtitle,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Surface(
      shape = RoundedCornerShape(8.dp),
      color = badgeColor.copy(alpha = 0.16f),
      border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
    ) {
      Text(
        text = badge,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = badgeColor,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      )
    }
  }
}

@Composable
private fun TerrainRingDiagram(
  detailDistance: Int,
  distantDistance: Int,
  distantDisabledByWeather: Boolean,
  cullingEnabled: Boolean,
  visibleDetailTiles: Int,
  visibleDistantTiles: Int,
  culledPercent: Int,
  detailTexSize: Int,
  distantTexSize: Int,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      val bgOverlay = MaterialTheme.colorScheme.surfaceContainerLow
      val outlineCol = MaterialTheme.colorScheme.outlineVariant
      Box(modifier = Modifier.size(72.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(72.dp)) {
          val cx = size.width * 0.5f
          val cy = size.height * 0.5f
          val maxHalf = size.minDimension * 0.46f
          val maxRange = TerrainGraphicsSettings.DISTANT_DISTANCE_MAX.toFloat()

          if (!distantDisabledByWeather) {
            val distantHalf = maxHalf * (distantDistance / maxRange)
            drawRect(
              color = TrailAmber.copy(alpha = 0.22f),
              topLeft = Offset(cx - distantHalf, cy - distantHalf),
              size = Size(distantHalf * 2f, distantHalf * 2f),
            )
            drawRect(
              color = TrailAmber.copy(alpha = 0.85f),
              topLeft = Offset(cx - distantHalf, cy - distantHalf),
              size = Size(distantHalf * 2f, distantHalf * 2f),
              style = Stroke(width = 1.4.dp.toPx()),
            )
          }

          // Detail square (10–40 pts)
          val detailHalf = maxHalf * (detailDistance / maxRange)
          drawRect(
            color = SageTeal.copy(alpha = 0.30f),
            topLeft = Offset(cx - detailHalf, cy - detailHalf),
            size = Size(detailHalf * 2f, detailHalf * 2f),
          )
          drawRect(
            color = SageTeal,
            topLeft = Offset(cx - detailHalf, cy - detailHalf),
            size = Size(detailHalf * 2f, detailHalf * 2f),
            style = Stroke(width = 1.6.dp.toPx()),
          )

          // Behind-camera culled zone overlay (detail ring only)
          if (cullingEnabled) {
            val culledPath =
              Path().apply {
                moveTo(cx, cy)
                lineTo(cx - detailHalf * 1.05f, cy + detailHalf * 0.28f)
                lineTo(cx - detailHalf * 1.05f, cy + detailHalf * 1.05f)
                lineTo(cx + detailHalf * 1.05f, cy + detailHalf * 1.05f)
                lineTo(cx + detailHalf * 1.05f, cy + detailHalf * 0.28f)
                close()
              }
            drawPath(culledPath, color = bgOverlay.copy(alpha = 0.72f))
            drawLine(
              color = outlineCol,
              start = Offset(cx, cy),
              end = Offset(cx - detailHalf, cy + detailHalf * 0.25f),
              strokeWidth = 1.dp.toPx(),
              cap = StrokeCap.Round,
            )
            drawLine(
              color = outlineCol,
              start = Offset(cx, cy),
              end = Offset(cx + detailHalf, cy + detailHalf * 0.25f),
              strokeWidth = 1.dp.toPx(),
              cap = StrokeCap.Round,
            )
          }

          // Camera dot + forward arrow
          drawCircle(color = TelemetryBlue, radius = 3.dp.toPx(), center = Offset(cx, cy))
          drawLine(
            color = TelemetryBlue,
            start = Offset(cx, cy),
            end = Offset(cx, cy - 11.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
          )
        }
      }

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = "Detail: 0–$detailDistance pts (${detailTexSize}px)",
          style = MaterialTheme.typography.labelSmall,
          color = SageTeal,
          fontWeight = FontWeight.Medium,
        )
        Text(
          text =
            if (distantDisabledByWeather) {
              "Distant: disabled by weather fog"
            } else {
              "Distant: 0–$distantDistance pts lowered (${distantTexSize}²)"
            },
          style = MaterialTheme.typography.labelSmall,
          color = TrailAmber,
          fontWeight = FontWeight.Medium,
        )
        Text(
          text = "Drawn: $visibleDetailTiles detail + $visibleDistantTiles distant",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = if (cullingEnabled) "Detail culled: $culledPercent% • distant unculled" else "Distant & detail: full 360° (no culling)",
          style = MaterialTheme.typography.labelSmall,
          color = if (cullingEnabled) TelemetryBlue else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
