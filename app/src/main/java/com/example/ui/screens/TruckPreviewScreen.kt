package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TruckDetailLevel
import com.example.render.Evo3DViewport
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.CanyonRust
import com.example.ui.theme.SageTeal
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TruckPreviewScreen(
  uiState: EvoStudioUiState,
  onImportTrkOrPod: () -> Unit,
  onSelectTruck: (EvoAssetItem) -> Unit,
  onSelectDetailLevel: (TruckDetailLevel) -> Unit,
  onSelectFrontSusp: (SuspensionType) -> Unit,
  onSelectRearSusp: (SuspensionType) -> Unit,
  onSelectFrontSpring: (SpringType) -> Unit,
  onSelectRearSpring: (SpringType) -> Unit,
  onResetSuspensionToSpec: () -> Unit,
  onSelectPaintIndex: (Int) -> Unit,
  onTogglePaintTint: () -> Unit,
  onToggleOpaPaintMask: () -> Unit,
  onChangeSteeringAngle: (Float) -> Unit,
  onResetSteeringAngle: () -> Unit,
  onToggleEquippedPart: (String) -> Unit,
  onResetEquippedParts: () -> Unit,
  onToggleWireframe: () -> Unit,
  onToggleHeadlights: () -> Unit,
  onToggleBrakePreview: () -> Unit,
  onOpenFullStage: () -> Unit,
  onOpenSource: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val truckAssets = uiState.catalog.filter { it.type == EvoAssetType.TRUCK_DEF }
  val assembly = uiState.truckAssembly
  val spec = assembly?.spec

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("truck_preview_list"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Truck Loader & Preview", style = MaterialTheme.typography.headlineSmall)
          Text(
            text = "${truckAssets.size} .TRK definition(s) in workspace",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        OutlinedButton(
          onClick = onImportTrkOrPod,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          modifier = Modifier.testTag("import_trk_button"),
        ) {
          Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Load .TRK / .POD")
        }
      }
    }

    if (truckAssets.isNotEmpty()) {
      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(truckAssets, key = { it.id }) { item ->
            val selected = item.id == uiState.activeTruckItem?.id
            FilterChip(
              selected = selected,
              onClick = { onSelectTruck(item) },
              leadingIcon = {
                Icon(Icons.Default.DirectionsCar, contentDescription = null, modifier = Modifier.size(16.dp))
              },
              label = { Text(item.name, maxLines = 1) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = TrailAmber.copy(alpha = 0.24f),
                  selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
              modifier = Modifier.testTag("truck_chip_${item.name}"),
            )
          }
        }
      }
    }

    if (assembly != null && spec != null) {
      item {
        Card(
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .aspectRatio(16f / 11f)
                  .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)),
            ) {
              Evo3DViewport(
                model = assembly.model,
                track = null,
                texture = assembly.primaryTexture,
                subMeshTextures = assembly.texturesByName,
                hiddenPartIndices = emptySet(),
                wireframe = uiState.wireframeEnabled,
                autoRotate = uiState.autoRotateEnabled,
                showGrid = uiState.showGridEnabled,
                previewWheelSteerDeg = uiState.truckSteeringAngle * 30f,
                previewTailLightIntensity =
                  com.example.data.TruckDrivePhysics.computeTailLightIntensity(
                    isBraking = uiState.truckPreviewBrakeActive,
                    headlightsEnabled = uiState.truckPreviewHeadlightsEnabled,
                  ),
                previewHeadlightsEnabled = uiState.truckPreviewHeadlightsEnabled,
                previewFogLightsInstalled = assembly.fogLightsInstalled,
                previewDrivingLightsInstalled = assembly.drivingLightsInstalled,
                modifier = Modifier.fillMaxSize().testTag("truck_gl_viewport"),
              )
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
              ) {
                Text(
                  text = assembly.model.formatLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color = if (assembly.bodyAssetFound) SageTeal else TrailAmber,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
              }
            }

            Column(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(spec.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  val subtitle =
                    listOfNotNull(
                      spec.year.takeIf { it.isNotEmpty() },
                      spec.make.takeIf { it.isNotEmpty() },
                      spec.truckClass.takeIf { it.isNotEmpty() },
                      spec.quickClass?.let { "Class $it" },
                    ).joinToString(" • ")
                  if (subtitle.isNotEmpty()) {
                    Text(subtitle, style = MaterialTheme.typography.labelMedium, color = TelemetryBlue)
                  }
                }
                spec.cost?.let { c ->
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = TrailAmber.copy(alpha = 0.16f),
                  ) {
                    Text(
                      text = "$$c",
                      style = MaterialTheme.typography.labelLarge,
                      color = TrailAmber,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                  }
                }
              }

              // Detail Level (LOD) selector: High (body + 16L/R), Med (body0 + 12L/R), Low (body0 + 08L/R)
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                  text = "Detail Level (LOD)",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  TruckDetailLevel.entries.forEach { level ->
                    val selected = uiState.truckDetailLevel == level
                    val bodySuffix = if (level.usesLowDetailBody) "0" else ""
                    FilterChip(
                      selected = selected,
                      onClick = { onSelectDetailLevel(level) },
                      label = {
                        Text("${level.label} (body$bodySuffix + ${level.tireSuffixCode}L/R)")
                      },
                      colors =
                        FilterChipDefaults.filterChipColors(
                          selectedContainerColor = TelemetryBlue.copy(alpha = 0.22f),
                          selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                        ),
                      modifier = Modifier.testTag("truck_lod_${level.name.lowercase()}"),
                    )
                  }
                }
              }

              // Resolution status for chassis body and Left / Right LOD tires
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                AssetResolveBadge(
                  label = "Body: ${assembly.resolvedBodyName ?: (spec.modelRef ?: "none")}",
                  resolved = assembly.bodyAssetFound,
                )
                AssetResolveBadge(
                  label = "L Tire: ${assembly.resolvedLeftTireName ?: (spec.tireModelRef?.let { "${it}${uiState.truckDetailLevel.tireSuffixCode}L" } ?: "none")}",
                  resolved = assembly.leftTireAssetFound,
                )
                AssetResolveBadge(
                  label = "R Tire: ${assembly.resolvedRightTireName ?: (spec.tireModelRef?.let { "${it}${uiState.truckDetailLevel.tireSuffixCode}R" } ?: "none")}",
                  resolved = assembly.rightTireAssetFound,
                )
              }

              // Paint Swatches & .OPA Paint Mask Controls
              if (spec.paintColors.isNotEmpty()) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  spec.paintColors.forEachIndexed { idx, paint ->
                    val active = idx == uiState.selectedPaintIndex && uiState.applyTruckPaintTint
                    FilterChip(
                      selected = active,
                      onClick = { onSelectPaintIndex(idx) },
                      leadingIcon = {
                        Box(
                          modifier =
                            Modifier.size(16.dp)
                              .clip(CircleShape)
                              .background(Color(paint.r, paint.g, paint.b)),
                        )
                      },
                      label = { Text("Paint #${idx + 1}") },
                    )
                  }
                  FilterChip(
                    selected = uiState.applyTruckPaintTint,
                    onClick = onTogglePaintTint,
                    leadingIcon = { Icon(Icons.Default.ColorLens, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Tint") },
                  )
                  FilterChip(
                    selected = uiState.opaAsPaintMask,
                    onClick = onToggleOpaPaintMask,
                    leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text(if (uiState.opaAsPaintMask) "OPA: Mask" else "OPA: Alpha") },
                  )
                }
              }

              // Driver & Steering Wheel Rig Controls (helmet, torso, larmst, rarmst/ramrst, stwheel)
              if (assembly.driverPartsFound.isNotEmpty() || spec.driverHeadPos != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  val headText =
                    spec.driverHeadPos?.let { String.format("(%.2f, %.2f, %.2f)", it.x, it.y, it.z) }
                      ?: "default cab anchor"
                  Text(
                    text = "Driver & Steering Rig • initBPos: $headText",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  if (assembly.driverPartsFound.isNotEmpty()) {
                    FlowRow(
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                      verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                      assembly.driverPartsFound.forEach { partName ->
                        AssetResolveBadge(label = partName, resolved = true)
                      }
                    }
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                      val pct = kotlin.math.round(uiState.truckSteeringAngle * 100f).toInt()
                      val dirLabel =
                        when {
                          pct < 0 -> "Left ${-pct}%"
                          pct > 0 -> "Right $pct%"
                          else -> "Center"
                        }
                      Text(
                        text = "Steer: $dirLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = TrailAmber,
                      )
                      Slider(
                        value = uiState.truckSteeringAngle,
                        onValueChange = onChangeSteeringAngle,
                        valueRange = -1f..1f,
                        modifier = Modifier.weight(1f).testTag("truck_steering_slider"),
                      )
                      if (pct != 0) {
                        OutlinedButton(
                          onClick = onResetSteeringAngle,
                          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                          modifier = Modifier.testTag("reset_steering_button"),
                        ) {
                          Text("Center")
                        }
                      }
                    }
                  } else {
                    Text(
                      text = "Load helmet.smf, torso.smf, larmst.smf, rarmst.smf, stwheel.smf to attach driver.",
                      style = MaterialTheme.typography.labelSmall,
                      color = TrailAmber,
                    )
                  }
                }
              }

              // Action row
              FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
              ) {
                Button(
                  onClick = onOpenFullStage,
                  colors = ButtonDefaults.buttonColors(containerColor = TrailAmber),
                  modifier = Modifier.testTag("open_truck_stage_button"),
                ) {
                  Icon(Icons.Default.OpenInFull, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Full 3D Stage & Parts")
                }
                FilterChip(
                  selected = uiState.truckPreviewHeadlightsEnabled,
                  onClick = onToggleHeadlights,
                  leadingIcon = { Icon(Icons.Default.LightMode, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = {
                    Text(
                      when {
                        !uiState.truckPreviewHeadlightsEnabled -> "Lights"
                        assembly.drivingLightsInstalled -> "Lights • Blue"
                        else -> "Lights On"
                      },
                    )
                  },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor =
                        (if (assembly.drivingLightsInstalled) TelemetryBlue else TrailAmber).copy(alpha = 0.26f),
                      selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                    ),
                  modifier = Modifier.testTag("truck_preview_lights_chip"),
                )
                FilterChip(
                  selected = uiState.truckPreviewBrakeActive,
                  onClick = onToggleBrakePreview,
                  leadingIcon = { Icon(Icons.Default.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Brake") },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = SignalCrimson.copy(alpha = 0.26f),
                      selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                    ),
                  modifier = Modifier.testTag("truck_preview_brake_chip"),
                )
                FilterChip(
                  selected = uiState.wireframeEnabled,
                  onClick = onToggleWireframe,
                  leadingIcon = { Icon(Icons.Default.Polyline, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text("Wire") },
                )
                OutlinedButton(
                  onClick = onOpenSource,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                  Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text(".TRK")
                }
              }
            }
            Spacer(Modifier.height(4.dp))
          }
        }
      }

      // Suspension & Springs Card (Front/Rear SuspType 0..2 + SpringType 0..3)
      item {
        val hasOverrides =
          uiState.frontSuspOverride != null ||
            uiState.rearSuspOverride != null ||
            uiState.frontSpringOverride != null ||
            uiState.rearSpringOverride != null
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Suspension & Spring Setup", style = MaterialTheme.typography.titleMedium, color = TelemetryBlue)
                Text(
                  text = "Front: ${assembly.frontAxleSourceLabel} • Rear: ${assembly.rearAxleSourceLabel}",
                  style = MaterialTheme.typography.labelSmall,
                  color = SageTeal,
                )
              }
              if (hasOverrides) {
                OutlinedButton(
                  onClick = onResetSuspensionToSpec,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                  Text("Reset .TRK")
                }
              }
            }

            SuspensionSelectorRow(
              title = "Front Suspension (.TRK=${spec.frontSuspType.code})",
              options = SuspensionType.entries.map { it.label to (assembly.activeFrontSuspType == it) },
              onSelectIdx = { idx -> onSelectFrontSusp(SuspensionType.entries[idx]) },
            )
            SuspensionSelectorRow(
              title = "Front Spring/Shock (.TRK=${spec.frontSuspSpringType.code})",
              options = SpringType.entries.map { it.label to (assembly.activeFrontSpringType == it) },
              onSelectIdx = { idx -> onSelectFrontSpring(SpringType.entries[idx]) },
            )
            SuspensionSelectorRow(
              title = "Rear Suspension (.TRK=${spec.rearSuspType.code})",
              options = SuspensionType.entries.map { it.label to (assembly.activeRearSuspType == it) },
              onSelectIdx = { idx -> onSelectRearSusp(SuspensionType.entries[idx]) },
            )
            SuspensionSelectorRow(
              title = "Rear Spring/Shock (.TRK=${spec.rearSuspSpringType.code})",
              options = SpringType.entries.map { it.label to (assembly.activeRearSpringType == it) },
              onSelectIdx = { idx -> onSelectRearSpring(SpringType.entries[idx]) },
            )
          }
        }
      }

      // Telemetry & Dimensions Card
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Vehicle Telemetry & Stance", style = MaterialTheme.typography.titleMedium, color = CanyonRust)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              SpecMetric("POWER", spec.horsepower?.let { "${it.toInt()} HP" } ?: "—", TrailAmber)
              SpecMetric("TORQUE", spec.torque?.let { "${it.toInt()} lb-ft" } ?: "—", SageTeal)
              SpecMetric("WEIGHT", spec.dryWeight?.let { "${it.toInt()} lb" } ?: "—", TelemetryBlue)
              SpecMetric("WHEELS", "${spec.wheelMounts.size}", MaterialTheme.colorScheme.onSurface)
            }
            Text(
              text = String.format("Dimensions: %.2f ft L × %.2f ft W × %.2f ft H", spec.lengthFt, spec.widthFt, spec.heightFt),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            spec.wheelMounts.forEach { mount ->
              Text(
                text = String.format("• %s: (%.2f, %.2f, %.2f)", mount.label, mount.x, mount.y, mount.z),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      // Model-Available Addon Parts, Tires Replacement & Auto-Enabled SMF Submeshes
      item {
        val baseTrkTireRef =
          if (assembly.partsResolution?.activeTireModelOverride != null) {
            null
          } else {
            spec.tireModelRef
          }
        TruckPartsResolutionCard(
          spec = spec,
          baseTrkTireRef = baseTrkTireRef ?: spec.tireModelRef,
          resolution = assembly.partsResolution,
          detailLevel = uiState.truckDetailLevel,
          hasCustomOverrides = uiState.equippedTruckPartIds != null,
          onToggleEquippedPart = onToggleEquippedPart,
          onResetEquippedParts = onResetEquippedParts,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    } else {
      item {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = TrailAmber, modifier = Modifier.size(42.dp))
            Text("No .TRK Truck Loaded", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Load a Build 5 .TRK file (such as XTRKB1.TRK) or mount a .POD containing truck definitions, .SMF/.BIN models, and .RAW/.OPA textures to assemble and preview.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
              onClick = onImportTrkOrPod,
              colors = ButtonDefaults.buttonColors(containerColor = TrailAmber),
            ) {
              Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Import .TRK / .POD")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AssetResolveBadge(
  label: String,
  resolved: Boolean,
  modifier: Modifier = Modifier,
) {
  val accent = if (resolved) SageTeal else TrailAmber
  Surface(
    shape = RoundedCornerShape(8.dp),
    color = accent.copy(alpha = 0.12f),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = if (resolved) Icons.Default.CheckCircle else Icons.Default.Warning,
        contentDescription = null,
        tint = accent,
        modifier = Modifier.size(15.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = accent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun SpecMetric(label: String, value: String, color: Color) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.titleMedium, color = color)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuspensionSelectorRow(
  title: String,
  options: List<Pair<String, Boolean>>,
  onSelectIdx: (Int) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      options.forEachIndexed { idx, (label, selected) ->
        FilterChip(
          selected = selected,
          onClick = { onSelectIdx(idx) },
          label = { Text(label, maxLines = 1) },
          colors =
            FilterChipDefaults.filterChipColors(
              selectedContainerColor = TrailAmber.copy(alpha = 0.22f),
              selectedLabelColor = MaterialTheme.colorScheme.onSurface,
            ),
        )
      }
    }
  }
}
