package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.TireRepair
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.TruckPartsResolution
import com.example.model.EvoTruckSpec
import com.example.model.TruckDetailLevel
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TruckPartsResolutionCard(
  spec: EvoTruckSpec,
  baseTrkTireRef: String?,
  resolution: TruckPartsResolution?,
  detailLevel: TruckDetailLevel,
  hasCustomOverrides: Boolean,
  onToggleEquippedPart: (String) -> Unit,
  onResetEquippedParts: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (resolution == null || !resolution.hasPartsCatalog) {
    if (spec.stockParts.isNotEmpty()) {
      Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.Build, contentDescription = null, tint = SageTeal, modifier = Modifier.size(18.dp))
            Text("Stock Build Parts (${spec.stockParts.size})", style = MaterialTheme.typography.titleMedium)
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            spec.stockParts.forEach { part ->
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = SageTeal.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, SageTeal.copy(alpha = 0.35f)),
              ) {
                Text(
                  text = part,
                  style = MaterialTheme.typography.labelSmall,
                  color = SageTeal,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
              }
            }
          }
        }
      }
    }
    return
  }

  var showUnavailable by remember { mutableStateOf(false) }
  val unavailableWithReason =
    remember(resolution.unavailableParts) {
      resolution.unavailableParts
    }

  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.testTag("truck_model_parts_card"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(Icons.Default.Build, contentDescription = null, tint = SageTeal, modifier = Modifier.size(18.dp))
          Column {
            Text("Model-Available Addon Parts", style = MaterialTheme.typography.titleMedium)
            Text(
              text =
                "${resolution.availableParts.size} available • ${unavailableWithReason.size} missing in SMF",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        if (hasCustomOverrides) {
          OutlinedButton(
            onClick = onResetEquippedParts,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.testTag("reset_truck_parts_button"),
          ) {
            Text("Reset Stock")
          }
        }
      }

      // 3D Model-matched addon parts (e.g. MUDFLPS -> MudFlaps)
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "SMF Mesh Addons (${resolution.availableModelParts.size})",
          style = MaterialTheme.typography.labelMedium,
          color = TelemetryBlue,
        )
        if (resolution.availableModelParts.isNotEmpty()) {
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            resolution.availableModelParts.forEach { part ->
              val equipped = part.id in resolution.equippedPartIds
              val modelTag = part.models.joinToString("/")
              FilterChip(
                selected = equipped,
                onClick = { onToggleEquippedPart(part.id) },
                leadingIcon =
                  if (equipped) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                  } else {
                    null
                  },
                label = { Text("${part.displayName} ($modelTag)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = SageTeal.copy(alpha = 0.24f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.testTag("truck_part_chip_${part.id}"),
              )
            }
          }
        } else {
          Text(
            text = "No parts.txt mesh tokens matched submeshes in this truck model.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      // Lighting upgrades without dedicated SMF geometry (e.g. DrivingLights -> blueish headlight tint)
      if (resolution.availableLightingParts.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "Lighting Upgrades (${resolution.availableLightingParts.size})",
            style = MaterialTheme.typography.labelMedium,
            color = TelemetryBlue,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            resolution.availableLightingParts.forEach { lightPart ->
              val equipped = resolution.isPartEquipped(lightPart.id)
              FilterChip(
                selected = equipped,
                onClick = { onToggleEquippedPart(lightPart.id) },
                leadingIcon =
                  if (equipped) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                  } else {
                    null
                  },
                label = { Text(lightPart.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = TelemetryBlue.copy(alpha = 0.24f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.testTag("truck_part_chip_${lightPart.id}"),
              )
            }
          }
        }
      }

      // Tire exception: replaces .TRK tire base model (e.g. 31x10_16L/R, 12L/R, 08L/R)
      if (resolution.availableTireParts.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Default.TireRepair, contentDescription = null, tint = TrailAmber, modifier = Modifier.size(16.dp))
            Text(
              text =
                if (resolution.activeTireModelOverride != null) {
                  "Tires: ${resolution.activeTireModelOverride}${detailLevel.tireSuffixCode}L/R (replaces .TRK tire)"
                } else {
                  "Replacement Tires (Stock: ${baseTrkTireRef ?: "none"})"
                },
              style = MaterialTheme.typography.labelMedium,
              color = TrailAmber,
            )
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            resolution.availableTireParts.forEach { tirePart ->
              val equipped = tirePart.id in resolution.equippedPartIds
              val prefix = tirePart.models.firstOrNull() ?: tirePart.id
              FilterChip(
                selected = equipped,
                onClick = { onToggleEquippedPart(tirePart.id) },
                leadingIcon =
                  if (equipped) {
                    { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                  } else {
                    null
                  },
                label = { Text("${tirePart.displayName} ($prefix)", maxLines = 1) },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = TrailAmber.copy(alpha = 0.24f),
                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                  ),
                modifier = Modifier.testTag("truck_part_chip_${tirePart.id}"),
              )
            }
          }
        }
      }

      // Auto-enabled submeshes in the SMF not mentioned in parts.txt
      if (resolution.autoEnabledSubMeshNames.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "Auto-Enabled SMF Parts (${resolution.autoEnabledSubMeshNames.size} unlisted in parts.txt)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            resolution.autoEnabledSubMeshNames.forEach { meshName ->
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = SageTeal.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, SageTeal.copy(alpha = 0.30f)),
              ) {
                Text(
                  text = meshName,
                  style = MaterialTheme.typography.labelSmall,
                  color = SageTeal,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
              }
            }
          }
        }
      }

      // Missing / unavailable parts toggle
      if (unavailableWithReason.isNotEmpty()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Unavailable for this model (${unavailableWithReason.size})",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          TextButton(
            onClick = { showUnavailable = !showUnavailable },
            modifier = Modifier.testTag("toggle_unavailable_parts_button"),
          ) {
            Text(if (showUnavailable) "Hide" else "Show")
          }
        }
        if (showUnavailable) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            unavailableWithReason.forEach { item ->
              Text(
                text = "• ${item.part.displayName} (${item.part.id}) — ${item.reason}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}
