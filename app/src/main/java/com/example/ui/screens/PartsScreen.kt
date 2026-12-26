package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PartsGraphBuilder
import com.example.data.PartsGraphData
import com.example.model.EvoAddonPart
import com.example.model.EvoPartsCatalog
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.CanyonRust
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

private enum class PartsViewMode { GRAPH, LIST }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PartsScreen(
  uiState: EvoStudioUiState,
  onOpenFolder: () -> Unit,
  onImportFiles: () -> Unit,
  onSelectCatalog: (Int) -> Unit,
  onSelectPart: (String) -> Unit,
  onToggleInstalled: (String) -> Unit,
  onResetSim: () -> Unit,
  onLoadTruckStock: () -> Unit,
  onOpenSourceFile: (EvoPartsCatalog) -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeCatalog = uiState.activePartsCatalog
  if (activeCatalog == null) {
    PartsEmptyState(
      onOpenFolder = onOpenFolder,
      onImportFiles = onImportFiles,
      modifier = modifier,
    )
    return
  }

  val graph = remember(activeCatalog) { PartsGraphBuilder.build(activeCatalog.parts) }
  var selectedCategory by remember(activeCatalog) { mutableStateOf("All") }
  var query by remember { mutableStateOf("") }
  var viewMode by remember { mutableStateOf(PartsViewMode.GRAPH) }

  val filteredParts =
    remember(activeCatalog, selectedCategory, query) {
      activeCatalog.parts.filter { p ->
        val catMatch = selectedCategory == "All" || p.category == selectedCategory
        val q = query.trim()
        val qMatch =
          q.isEmpty() ||
            p.displayName.contains(q, ignoreCase = true) ||
            p.id.contains(q, ignoreCase = true) ||
            p.category.contains(q, ignoreCase = true) ||
            p.prerequisites.any { it.contains(q, ignoreCase = true) }
        catMatch && qMatch
      }
    }
  val visibleIds = remember(filteredParts) { filteredParts.map { it.id }.toSet() }
  val selectedPart =
    remember(activeCatalog, uiState.selectedPartId) {
      activeCatalog.parts.firstOrNull { it.id == uiState.selectedPartId }
        ?: activeCatalog.parts.firstOrNull()
    }
  val installedIds = uiState.simulatedInstalledPartIds
  val hasTruckStock = uiState.activeTruckSpec?.stockParts?.isNotEmpty() == true

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("parts_screen_list"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Header
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Addon Parts Tree", style = MaterialTheme.typography.headlineSmall)
          Text(
            text = "${activeCatalog.sourcePath} • ${activeCatalog.formatLabel}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
        OutlinedButton(
          onClick = { onOpenSourceFile(activeCatalog) },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          modifier = Modifier.testTag("parts_open_source_button"),
        ) {
          Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Raw")
        }
      }
    }

    // Multiple parts.txt version selector (across PODs / loose overrides)
    if (uiState.partsCatalogs.size > 1) {
      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(uiState.partsCatalogs.size) { idx ->
            val cat = uiState.partsCatalogs[idx]
            FilterChip(
              selected = idx == uiState.activePartsCatalogIndex,
              onClick = { onSelectCatalog(idx) },
              label = {
                Text(
                  text = "${cat.sourcePath.substringBeforeLast('/', cat.sourceFileName)} (${cat.parts.size})",
                  maxLines = 1,
                )
              },
              modifier = Modifier.testTag("parts_catalog_chip_$idx"),
            )
          }
        }
      }
    }

    // Summary stats
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        PartsStatCard("PARTS", "${activeCatalog.parts.size}", Modifier.weight(1f))
        PartsStatCard("BASE", "${graph.rootCount}", Modifier.weight(1f))
        PartsStatCard("GATED", "${graph.gatedCount}", Modifier.weight(1f))
        PartsStatCard("TIERS", "${graph.columns.size}", Modifier.weight(1f))
      }
    }

    // View mode + simulator quick bar
    item {
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        FilterChip(
          selected = viewMode == PartsViewMode.GRAPH,
          onClick = { viewMode = PartsViewMode.GRAPH },
          label = { Text("Prereq Tree") },
          leadingIcon = {
            Icon(Icons.Default.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          modifier = Modifier.testTag("parts_mode_graph"),
        )
        FilterChip(
          selected = viewMode == PartsViewMode.LIST,
          onClick = { viewMode = PartsViewMode.LIST },
          label = { Text("Catalog List") },
          leadingIcon = {
            Icon(Icons.Default.FormatListBulleted, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          modifier = Modifier.testTag("parts_mode_list"),
        )
        if (hasTruckStock) {
          FilterChip(
            selected = false,
            onClick = onLoadTruckStock,
            label = { Text("Load Truck Stock") },
            leadingIcon = {
              Icon(Icons.Default.DirectionsCar, contentDescription = null, modifier = Modifier.size(16.dp))
            },
            modifier = Modifier.testTag("parts_load_truck_stock"),
          )
        }
        if (installedIds.isNotEmpty()) {
          TextButton(
            onClick = onResetSim,
            modifier = Modifier.testTag("parts_reset_sim"),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Clear Sim (${installedIds.size})")
          }
        }
      }
    }

    // Search & Category filters
    item {
      OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("Search part name, ID, or prerequisite...") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("parts_search_input"),
      )
    }

    item {
      val categories = remember(activeCatalog) { listOf("All") + activeCatalog.categories }
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(categories) { cat ->
          FilterChip(
            selected = selectedCategory == cat,
            onClick = { selectedCategory = cat },
            label = { Text(cat) },
            modifier = Modifier.testTag("parts_cat_$cat"),
          )
        }
      }
    }

    // Main visualization
    if (filteredParts.isEmpty()) {
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Text("No matching addon parts", style = MaterialTheme.typography.titleMedium)
            if (activeCatalog.parts.isEmpty()) {
              Text(
                text = "Found ${activeCatalog.sourceFileName}, but could not extract structured part rows. Tap Raw to inspect it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    } else if (viewMode == PartsViewMode.GRAPH) {
      item {
        PartsDependencyGraph(
          graph = graph,
          visiblePartIds = visibleIds,
          selectedPartId = selectedPart?.id,
          installedIds = installedIds,
          onSelectPart = onSelectPart,
        )
      }
    } else {
      items(
        items = filteredParts.sortedWith(compareBy({ graph.depthById[it.id] ?: 0 }, { it.category }, { it.cost ?: Int.MAX_VALUE })),
        key = { it.id },
      ) { part ->
        PartListRowCard(
          part = part,
          tier = graph.depthById[part.id] ?: 0,
          isSelected = part.id == selectedPart?.id,
          isInstalled = installedIds.any { it.equals(part.id, ignoreCase = true) },
          missingReqs = graph.missingPrereqsFor(part, installedIds),
          unlockCount = graph.dependentsById[part.id]?.size ?: 0,
          onClick = { onSelectPart(part.id) },
        )
      }
    }

    // Selected Part Detail Card
    if (selectedPart != null) {
      item {
        SelectedPartDetailCard(
          part = selectedPart,
          graph = graph,
          installedIds = installedIds,
          onJumpToPart = onSelectPart,
          onToggleInstalled = { onToggleInstalled(selectedPart.id) },
        )
      }
    }

    // Missing external references warning if any
    if (graph.missingPrereqRefs.isNotEmpty()) {
      item {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = CanyonRust.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, CanyonRust.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = CanyonRust, modifier = Modifier.size(18.dp))
            Text(
              text = "External / unresolved prerequisite refs: ${graph.missingPrereqRefs.take(6).joinToString(", ")}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedPartDetailCard(
  part: EvoAddonPart,
  graph: PartsGraphData,
  installedIds: Set<String>,
  onJumpToPart: (String) -> Unit,
  onToggleInstalled: () -> Unit,
) {
  val isInstalled = installedIds.any { it.equals(part.id, ignoreCase = true) }
  val missingReqs = graph.missingPrereqsFor(part, installedIds)
  val dependents = graph.dependentsById[part.id].orEmpty()
  val tier = graph.depthById[part.id] ?: 0

  Card(
    modifier = Modifier.fillMaxWidth().testTag("selected_part_detail_card"),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(part.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Text(
            text = "${part.id} • ${part.category} • Tier $tier",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        part.cost?.let { cost ->
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = TrailAmber.copy(alpha = 0.16f),
          ) {
            Text(
              text = formatCurrency(cost),
              style = MaterialTheme.typography.labelLarge,
              color = TrailAmber,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
      }

      if (part.description.isNotBlank()) {
        Text(
          text = part.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (part.statModifiers.isNotEmpty()) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          part.statModifiers.forEach { (k, v) ->
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
              Text(
                text = "$k: $v",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
        }
      }

      // Prerequisites
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = if (part.prerequisites.isEmpty()) "Prerequisites: None (base upgrade)" else "Requires (${part.prerequisites.size}):",
          style = MaterialTheme.typography.labelMedium,
          color = if (missingReqs.isEmpty()) SageTeal else TrailAmber,
        )
        if (part.prerequisites.isNotEmpty()) {
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            part.prerequisites.forEach { reqId ->
              val reqPart = graph.partsById.values.firstOrNull { it.id.equals(reqId, ignoreCase = true) }
              val met = installedIds.any { it.equals(reqId, ignoreCase = true) }
              FilterChip(
                selected = met,
                onClick = { if (reqPart != null) onJumpToPart(reqPart.id) },
                label = { Text(reqPart?.displayName ?: reqId, maxLines = 1) },
                leadingIcon = {
                  Icon(
                    imageVector = if (met) Icons.Default.CheckCircle else Icons.Default.Lock,
                    contentDescription = null,
                    tint = if (met) SageTeal else CanyonRust,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
          }
        }
      }

      // Unlocks
      if (dependents.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "Unlocks (${dependents.size}):",
            style = MaterialTheme.typography.labelMedium,
            color = TelemetryBlue,
          )
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            dependents.forEach { depId ->
              val depPart = graph.partsById[depId]
              FilterChip(
                selected = false,
                onClick = { onJumpToPart(depId) },
                label = { Text(depPart?.displayName ?: depId, maxLines = 1) },
                leadingIcon = {
                  Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = TelemetryBlue, modifier = Modifier.size(16.dp))
                },
              )
            }
          }
        }
      }

      // Incompatibles / Conflicts
      if (part.incompatibles.isNotEmpty()) {
        Text(
          text = "Conflicts with: ${part.incompatibles.joinToString(", ")}",
          style = MaterialTheme.typography.bodySmall,
          color = CanyonRust,
        )
      }

      part.compatibilityHint?.let { hint ->
        Text(
          text = "Compatibility: $hint",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = onToggleInstalled,
          colors =
            ButtonDefaults.buttonColors(
              containerColor = if (isInstalled) SageTeal else MaterialTheme.colorScheme.primary,
            ),
          modifier = Modifier.testTag("simulate_install_button"),
        ) {
          Icon(
            imageVector = if (isInstalled) Icons.Default.CheckCircle else Icons.Default.LockOpen,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text(if (isInstalled) "Installed in Sim" else "Simulate Install")
        }
      }
    }
  }
}

@Composable
private fun PartListRowCard(
  part: EvoAddonPart,
  tier: Int,
  isSelected: Boolean,
  isInstalled: Boolean,
  missingReqs: List<String>,
  unlockCount: Int,
  onClick: () -> Unit,
) {
  Surface(
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .clickable(onClick = onClick)
        .testTag("part_list_row_${part.id}"),
    shape = RoundedCornerShape(12.dp),
    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        imageVector =
          when {
            isInstalled -> Icons.Default.CheckCircle
            missingReqs.isEmpty() -> Icons.Default.LockOpen
            else -> Icons.Default.Lock
          },
        contentDescription = null,
        tint =
          when {
            isInstalled -> SageTeal
            missingReqs.isEmpty() -> TrailAmber
            else -> CanyonRust
          },
        modifier = Modifier.size(20.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(part.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
          text = "T$tier • ${part.category} • req:${part.prerequisites.size} • unlocks:$unlockCount",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
      }
      part.cost?.let { cost ->
        Text(
          text = formatCurrency(cost),
          style = MaterialTheme.typography.labelMedium,
          color = TrailAmber,
        )
      }
    }
  }
}

@Composable
private fun PartsStatCard(label: String, value: String, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun PartsEmptyState(
  onOpenFolder: () -> Unit,
  onImportFiles: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxSize().padding(28.dp),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = TrailAmber.copy(alpha = 0.14f),
      modifier = Modifier.size(64.dp),
    ) {
      Icon(
        imageVector = Icons.Default.Extension,
        contentDescription = null,
        tint = TrailAmber,
        modifier = Modifier.padding(16.dp),
      )
    }
    Spacer(Modifier.height(16.dp))
    Text("No parts.txt Loaded", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(8.dp))
    Text(
      text = "Select your 4x4 Evolution game folder (or import a .POD archive / parts.txt file) to automatically parse addon upgrades and visualize their prerequisite dependency tree.",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Button(
        onClick = onOpenFolder,
        modifier = Modifier.testTag("parts_empty_open_folder"),
      ) {
        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Open Folder")
      }
      OutlinedButton(
        onClick = onImportFiles,
        modifier = Modifier.testTag("parts_empty_import_files"),
      ) {
        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Import File")
      }
    }
  }
}
