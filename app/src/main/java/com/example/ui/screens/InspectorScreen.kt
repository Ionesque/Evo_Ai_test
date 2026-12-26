package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.CanyonRust
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber
import kotlinx.coroutines.launch

private data class NumberedTextLine(
  val lineNumber: Int,
  val text: String,
)

@Composable
fun InspectorScreen(
  uiState: EvoStudioUiState,
  onSelectTextAsset: (EvoAssetItem) -> Unit,
  onExportActiveFile: (EvoAssetItem) -> Unit,
  modifier: Modifier = Modifier,
) {
  val textAssets =
    uiState.catalog.filter {
      it.type == EvoAssetType.MODEL_3D ||
        it.type == EvoAssetType.TRACK_DEF ||
        it.type == EvoAssetType.TRUCK_DEF ||
        it.type == EvoAssetType.PLAIN_TEXT
    }

  var filterQuery by remember(uiState.activeTextItem?.id) { mutableStateOf("") }
  val listState = rememberLazyListState()
  val scope = rememberCoroutineScope()

  // Full file lines — no 500-line truncation; LazyColumn only composes visible rows.
  val allLines =
    remember(uiState.activeTextContent) {
      if (uiState.activeTextContent.isEmpty()) {
        emptyList()
      } else {
        uiState.activeTextContent.lines().mapIndexed { idx, s -> NumberedTextLine(idx + 1, s) }
      }
    }

  val displayedLines =
    remember(allLines, filterQuery) {
      val q = filterQuery.trim()
      if (q.isEmpty()) {
        allLines
      } else {
        allLines.filter { it.text.contains(q, ignoreCase = true) || it.lineNumber.toString() == q }
      }
    }

  val maxLineDigits = remember(allLines.size) { allLines.size.coerceAtLeast(1).toString().length }
  val gutterWidth = remember(maxLineDigits) { (maxLineDigits * 9 + 14).coerceAtLeast(42).dp }

  LazyColumn(
    state = listState,
    modifier = modifier.fillMaxSize().testTag("source_inspector_list"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (textAssets.isNotEmpty()) {
      item {
        Text("Plain-Text Definition Files", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(textAssets, key = { it.id }) { item ->
            FilterChip(
              selected = item.id == uiState.activeTextItem?.id,
              onClick = { onSelectTextAsset(item) },
              label = { Text(item.name, maxLines = 1) },
            )
          }
        }
      }
    }

    val truckSpec = uiState.activeTruckSpec
    if (truckSpec != null) {
      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, CanyonRust.copy(alpha = 0.4f)),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = CanyonRust)
              Text(truckSpec.name, style = MaterialTheme.typography.titleLarge)
            }
            truckSpec.modelRef?.let {
              Text("Chassis Model: $it", style = MaterialTheme.typography.labelMedium, color = TrailAmber)
            }
            truckSpec.tireModelRef?.let {
              Text("Tire Model: $it", style = MaterialTheme.typography.labelMedium, color = SageTeal)
            }
            truckSpec.specs.take(8).forEach { (k, v) ->
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(v, style = MaterialTheme.typography.labelMedium)
              }
            }
          }
        }
      }
    }

    if (allLines.isNotEmpty()) {
      item {
        Surface(
          shape = MaterialTheme.shapes.medium,
          color = MaterialTheme.colorScheme.background,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = uiState.activeTextItem?.name ?: "Plain-Text Source",
                  style = MaterialTheme.typography.titleMedium,
                  color = TrailAmber,
                )
                val countNote =
                  if (filterQuery.isBlank()) {
                    "${allLines.size} lines (full file)"
                  } else {
                    "${displayedLines.size} of ${allLines.size} lines matched"
                  }
                Text(
                  text = "$countNote • ${uiState.activeTextItem?.relativePath ?: ""}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              uiState.activeTextItem?.let { activeItem ->
                OutlinedButton(
                  onClick = { onExportActiveFile(activeItem) },
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                  modifier = Modifier.testTag("export_source_file_button"),
                ) {
                  Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Export", style = MaterialTheme.typography.labelMedium)
                }
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              OutlinedTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                singleLine = true,
                placeholder = { Text("Filter text or line #") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon =
                  if (filterQuery.isNotEmpty()) {
                    {
                      IconButton(onClick = { filterQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear filter", modifier = Modifier.size(18.dp))
                      }
                    }
                  } else {
                    null
                  },
                modifier = Modifier.weight(1f).testTag("inspector_filter_input"),
              )
              IconButton(
                onClick = { scope.launch { listState.scrollToItem(0) } },
                modifier = Modifier.testTag("inspector_scroll_top_button"),
              ) {
                Icon(Icons.Default.ArrowUpward, contentDescription = "Jump to top", modifier = Modifier.size(20.dp))
              }
              IconButton(
                onClick = {
                  val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                  scope.launch { listState.scrollToItem(lastIdx) }
                },
                modifier = Modifier.testTag("inspector_scroll_bottom_button"),
              ) {
                Icon(Icons.Default.ArrowDownward, contentDescription = "Jump to bottom", modifier = Modifier.size(20.dp))
              }
            }
          }
        }
      }

      itemsIndexed(displayedLines, key = { _, entry -> entry.lineNumber }) { _, entry ->
        val trimmed = entry.text.trim()
        val lineColor = syntaxColorForLine(trimmed, MaterialTheme.colorScheme.onSurface)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          verticalAlignment = Alignment.Top,
        ) {
          Text(
            text = entry.lineNumber.toString().padStart(maxLineDigits, ' '),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.width(gutterWidth),
          )
          Text(
            text = entry.text,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily as FontFamily),
            color = lineColor,
          )
        }
      }
    } else {
      item {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Default.Code, contentDescription = null, tint = TelemetryBlue, modifier = Modifier.size(38.dp))
            Text("No Plain-Text File Selected", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Choose any .SMF, .LVL, .SIT, .TRK, .TEX, or .TXT asset to inspect its full plain-text contents.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

private fun syntaxColorForLine(trimmed: String, defaultColor: Color): Color {
  val lower = trimmed.lowercase()
  return when {
    trimmed.startsWith("//") || trimmed.startsWith(";") || trimmed.startsWith("#") -> Color(0xFF788296)
    trimmed.startsWith("[") && trimmed.endsWith("]") -> TrailAmber
    trimmed.startsWith("***") -> CanyonRust
    lower.startsWith("numverts") ||
      lower.startsWith("numfaces") ||
      lower.startsWith("part ") ||
      lower.startsWith("texture") ||
      lower.startsWith("heightmap") ||
      lower.startsWith("skybox") ||
      lower.startsWith("addmodel") -> SageTeal
    trimmed.contains("=") -> TelemetryBlue
    else -> defaultColor
  }
}
