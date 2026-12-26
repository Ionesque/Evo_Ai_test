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
import androidx.compose.material.icons.filled.Block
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
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

private enum class PartsViewMode { BY_TYPE, DEPENDENCIES }

private enum class PartQuickFilter(val label: String) {
  ALL("All"),
  HAS_PREREQ("Has Prereqs"),
  UNLOCKS_OTHERS("Unlocks Others"),
  CONFLICTS("Conflicts"),
  INSTALLED("Installed"),
}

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
    PartsNotFoundState(
      onOpenFolder = onOpenFolder,
      onImportFiles = onImportFiles,
      modifier = modifier,
    )
    return
  }

  val graph = remember(activeCatalog) { PartsGraphBuilder.build(activeCatalog.parts) }
  var selectedType by remember(activeCatalog) { mutableStateOf("All") }
  var quickFilter by remember { mutableStateOf(PartQuickFilter.ALL) }
  var query by remember { mutableStateOf("") }
  var viewMode by remember { mutableStateOf(PartsViewMode.BY_TYPE) }

  val installedIds = uiState.simulatedInstalledPartIds
  val hasTruckStock = uiState.activeTruckSpec?.stockParts?.isNotEmpty() == true

  val typeCounts =
    remember(activeCatalog) {
      activeCatalog.parts.groupingBy { it.category }.eachCount()
    }

  val filteredParts =
    remember(activeCatalog, selectedType, quickFilter, query, installedIds, graph) {
      val q = query.trim()
      activeCatalog.parts.filter { p ->
        val typeOk = selectedType == "All" || p.category == selectedType
        val quickOk =
          when (quickFilter) {
            PartQuickFilter.ALL -> true
            PartQuickFilter.HAS_PREREQ -> p.prerequisiteExpr != null || p.prerequisites.isNotEmpty()
            PartQuickFilter.UNLOCKS_OTHERS -> !graph.dependentsById[p.id].isNullOrEmpty()
            PartQuickFilter.CONFLICTS -> p.incompatibles.isNotEmpty()
            PartQuickFilter.INSTALLED -> graph.isInstalled(p.id, installedIds)
          }
        val searchOk =
          q.isEmpty() ||
            p.displayName.contains(q, ignoreCase = true) ||
            p.id.contains(q, ignoreCase = true) ||
            p.category.contains(q, ignoreCase = true) ||
            p.rawPrerequisiteExpr.contains(q, ignoreCase = true) ||
            p.models.any { it.contains(q, ignoreCase = true) }
        typeOk && quickOk && searchOk
      }
    }

  val selectedPart =
    remember(activeCatalog, uiState.selectedPartId) {
      activeCatalog.parts.firstOrNull { it.id == uiState.selectedPartId }
        ?: activeCatalog.parts.firstOrNull()
    }

  val groupedByType =
    remember(filteredParts) {
      filteredParts
        .groupBy { it.category }
        .toSortedMap()
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("parts_screen_list"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // Header
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Parts Catalog", style = MaterialTheme.typography.headlineSmall)
          Text(
            text = activeCatalog.sourcePath,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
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

    // Multiple parts.txt version switcher
    if (uiState.partsCatalogs.size > 1) {
      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(uiState.partsCatalogs.size) { idx ->
            val cat = uiState.partsCatalogs[idx]
            FilterChip(
              selected = idx == uiState.activePartsCatalogIndex,
              onClick = { onSelectCatalog(idx) },
              label = {
                Text("${cat.sourcePath.substringBeforeLast('/', cat.sourceFileName)} (${cat.parts.size})", maxLines = 1)
              },
              modifier = Modifier.testTag("parts_catalog_chip_$idx"),
            )
          }
        }
      }
    }

    // Compact summary strip
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        PartsStatCard("PARTS", "${activeCatalog.parts.size}", Modifier.weight(1f))
        PartsStatCard("TYPES", "${activeCatalog.categories.size}", Modifier.weight(1f))
        PartsStatCard("REQ RULES", "${graph.gatedCount}", Modifier.weight(1f))
        PartsStatCard("SIM ON", "${installedIds.size}", Modifier.weight(1f))
      }
    }

    // Primary view mode switch: Original game Type List vs Dependency Rules
    item {
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        FilterChip(
          selected = viewMode == PartsViewMode.BY_TYPE,
          onClick = { viewMode = PartsViewMode.BY_TYPE },
          label = { Text("By Type (List)") },
          leadingIcon = {
            Icon(Icons.Default.FormatListBulleted, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          modifier = Modifier.testTag("parts_mode_list"),
        )
        FilterChip(
          selected = viewMode == PartsViewMode.DEPENDENCIES,
          onClick = { viewMode = PartsViewMode.DEPENDENCIES },
          label = { Text("Dependencies (${graph.gatedCount})") },
          leadingIcon = {
            Icon(Icons.Default.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          modifier = Modifier.testTag("parts_mode_dependencies"),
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
            Text("Clear Sim")
          }
        }
      }
    }

    // Original game Type selector bar (Appearance, Brakes, Chassis, Engine, Lights, ...)
    item {
      val typeTabs = remember(activeCatalog) { listOf("All") + activeCatalog.categories }
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(typeTabs) { type ->
          val count = if (type == "All") activeCatalog.parts.size else (typeCounts[type] ?: 0)
          FilterChip(
            selected = selectedType == type,
            onClick = { selectedType = type },
            label = { Text("$type ($count)") },
            modifier = Modifier.testTag("parts_type_$type"),
          )
        }
      }
    }

    // Search + quick filters
    item {
      OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("Search name, code, model, or prerequisite...") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("parts_search_input"),
      )
    }

    if (viewMode == PartsViewMode.BY_TYPE) {
      item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(PartQuickFilter.entries) { f ->
            FilterChip(
              selected = quickFilter == f,
              onClick = { quickFilter = f },
              label = { Text(f.label) },
              modifier = Modifier.testTag("parts_filter_${f.name.lowercase()}"),
            )
          }
        }
      }
    }

    // Selected Part full Inspector Card pinned above the list when selected so users immediately see rules
    if (selectedPart != null) {
      item(key = "selected_detail_card") {
        SelectedPartDetailCard(
          part = selectedPart,
          graph = graph,
          installedIds = installedIds,
          onJumpToPart = onSelectPart,
          onToggleInstalled = { onToggleInstalled(selectedPart.id) },
        )
      }
    }

    if (activeCatalog.parts.isEmpty()) {
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
          Column(modifier = Modifier.padding(16.dp)) {
            Text("No parts parsed from ${activeCatalog.sourceFileName}", style = MaterialTheme.typography.titleSmall)
            Text(
              text = "Tap Raw to inspect the file format.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else if (viewMode == PartsViewMode.DEPENDENCIES) {
      val ruleParts =
        filteredParts.filter { it.prerequisiteExpr != null || it.prerequisites.isNotEmpty() }
      if (ruleParts.isEmpty()) {
        item {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
          ) {
            Text(
              text = "No prerequisite rules match the current filter.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(16.dp),
            )
          }
        }
      } else {
        val groupedRules = ruleParts.groupBy { it.category }.toSortedMap()
        groupedRules.forEach { (typeName, partsInType) ->
          item(key = "dep_hdr_$typeName") {
            TypeSectionHeader(typeName = typeName, count = partsInType.size)
          }
          items(partsInType, key = { "dep_${it.id}" }) { part ->
            DependencyRuleCard(
              part = part,
              graph = graph,
              isSelected = part.id == selectedPart?.id,
              installedIds = installedIds,
              onSelectPart = onSelectPart,
            )
          }
        }
      }
    } else {
      // Original-game Type-grouped text list
      if (filteredParts.isEmpty()) {
        item {
          Text(
            text = "No parts match the current filter.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
          )
        }
      } else {
        groupedByType.forEach { (typeName, partsInType) ->
          item(key = "hdr_$typeName") {
            TypeSectionHeader(typeName = typeName, count = partsInType.size)
          }
          items(partsInType, key = { it.id }) { part ->
            val isInstalled = graph.isInstalled(part.id, installedIds)
            val isUnlocked = graph.isUnlocked(part, installedIds)
            val activeConflicts = graph.activeConflictsFor(part, installedIds)
            val unlockCount = graph.dependentsById[part.id]?.size ?: 0
            PartTextListRow(
              part = part,
              isSelected = part.id == selectedPart?.id,
              isInstalled = isInstalled,
              isUnlocked = isUnlocked,
              hasActiveConflict = activeConflicts.isNotEmpty() && !isInstalled,
              unlockCount = unlockCount,
              onClick = { onSelectPart(part.id) },
            )
          }
        }
      }
    }

    if (graph.missingPrereqRefs.isNotEmpty()) {
      item {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = CanyonRust.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, CanyonRust.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = CanyonRust, modifier = Modifier.size(18.dp))
            Text(
              text = "Unresolved prerequisite codes: ${graph.missingPrereqRefs.joinToString(", ")}",
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TypeSectionHeader(typeName: String, count: Int) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = typeName.uppercase(),
      style = MaterialTheme.typography.labelLarge,
      fontWeight = FontWeight.Bold,
      color = TrailAmber,
    )
    Text(
      text = "($count)",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
  }
}

@Composable
private fun PartTextListRow(
  part: EvoAddonPart,
  isSelected: Boolean,
  isInstalled: Boolean,
  isUnlocked: Boolean,
  hasActiveConflict: Boolean,
  unlockCount: Int,
  onClick: () -> Unit,
) {
  val icon =
    when {
      isInstalled -> Icons.Default.CheckCircle
      hasActiveConflict -> Icons.Default.Block
      isUnlocked -> Icons.Default.LockOpen
      else -> Icons.Default.Lock
    }
  val iconTint =
    when {
      isInstalled -> SageTeal
      hasActiveConflict -> SignalCrimson
      isUnlocked -> MaterialTheme.colorScheme.onSurfaceVariant
      else -> CanyonRust
    }

  Surface(
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 52.dp)
        .clickable(onClick = onClick)
        .testTag("part_list_row_${part.id}"),
    shape = RoundedCornerShape(10.dp),
    color =
      if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
      else MaterialTheme.colorScheme.surfaceContainer,
    border =
      BorderStroke(
        width = if (isSelected) 1.5.dp else 1.dp,
        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
      ),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = part.displayName,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (part.prerequisiteExpr != null || part.prerequisites.isNotEmpty()) {
            TinyTagBadge("REQ", if (isUnlocked) SageTeal else TrailAmber)
          }
          if (unlockCount > 0) {
            TinyTagBadge("UNLK ×$unlockCount", TelemetryBlue)
          }
          if (part.incompatibles.isNotEmpty()) {
            TinyTagBadge("EXCL ${part.incompatibles.size}", CanyonRust)
          }
          if (part.models.isNotEmpty()) {
            TinyTagBadge("3D", MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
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
private fun TinyTagBadge(text: String, color: androidx.compose.ui.graphics.Color) {
  Surface(
    shape = RoundedCornerShape(5.dp),
    color = color.copy(alpha = 0.14f),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = color,
      modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
    )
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
  val isInstalled = graph.isInstalled(part.id, installedIds)
  val isUnlocked = graph.isUnlocked(part, installedIds)
  val activeConflicts = graph.activeConflictsFor(part, installedIds)
  val dependentLinks = graph.dependentLinksById[part.id].orEmpty()

  Card(
    modifier = Modifier.fillMaxWidth().testTag("selected_part_detail_card"),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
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
            text = "${part.category} • ${part.id}",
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

      if (part.notes.isNotBlank()) {
        Text(
          text = "Notes: ${part.notes}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      // Physics modifiers from PARTS.TXT
      val nonZeroStats =
        part.statModifiers.filter { (_, v) ->
          val num = v.toFloatOrNull()
          num == null || num != 0f
        }
      if (nonZeroStats.isNotEmpty()) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          nonZeroStats.forEach { (k, v) ->
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
              Text(
                text = "$k $v",
                style = MaterialTheme.typography.labelSmall,
                color = TelemetryBlue,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
        }
      }

      // Visual Boolean Prerequisite Tree
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text =
            when {
              part.prerequisiteExpr == null -> "Prerequisites: None (installable directly)"
              isUnlocked -> "Prerequisites: Satisfied"
              else -> "Prerequisites Required:"
            },
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold,
          color = if (isUnlocked) SageTeal else TrailAmber,
        )
        part.prerequisiteExpr?.let { expr ->
          PrereqLogicTree(
            expr = expr,
            graph = graph,
            installedIds = installedIds,
            onJumpToPart = onJumpToPart,
          )
        }
      }

      // Reverse Dependencies: what this part unlocks or contributes to
      if (dependentLinks.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "Used By / Unlocks (${dependentLinks.size}):",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = TelemetryBlue,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            dependentLinks.forEach { link ->
              val target = graph.partsById[link.targetId]
              FilterChip(
                selected = false,
                onClick = { onJumpToPart(link.targetId) },
                label = {
                  Text(
                    text = "${target?.displayName ?: link.targetId}${if (link.isStrictlyRequired) "" else " (OR)"}",
                    maxLines = 1,
                  )
                },
                leadingIcon = {
                  Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = TelemetryBlue,
                    modifier = Modifier.size(15.dp),
                  )
                },
              )
            }
          }
        }
      }

      // Mutually Exclusive / Incompatible parts
      if (part.incompatibles.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text =
              if (activeConflicts.isNotEmpty()) {
                "Incompatible (conflict with installed: ${activeConflicts.size}):"
              } else {
                "Mutually Exclusive / Replaces (${part.incompatibles.size}):"
              },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (activeConflicts.isNotEmpty()) SignalCrimson else CanyonRust,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            part.incompatibles.forEach { incCode ->
              val incPart = graph.findPart(incCode)
              val conflictsNow = graph.isInstalled(incCode, installedIds)
              FilterChip(
                selected = conflictsNow,
                onClick = { if (incPart != null) onJumpToPart(incPart.id) },
                label = { Text(incPart?.displayName ?: incCode, maxLines = 1) },
                leadingIcon = {
                  Icon(
                    Icons.Default.Block,
                    contentDescription = null,
                    tint = if (conflictsNow) SignalCrimson else CanyonRust,
                    modifier = Modifier.size(15.dp),
                  )
                },
              )
            }
          }
        }
      }

      // Attached 3D model refs
      if (part.models.isNotEmpty()) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(Icons.Default.ViewInAr, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
          Text(
            text = "3D Models: ${part.models.joinToString(", ")}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      part.compatibilityHint?.let { hint ->
        Text(
          text = hint,
          style = MaterialTheme.typography.labelSmall,
          color = CanyonRust,
        )
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Button(
          onClick = onToggleInstalled,
          colors =
            ButtonDefaults.buttonColors(
              containerColor =
                when {
                  isInstalled -> SageTeal
                  !isUnlocked || activeConflicts.isNotEmpty() -> CanyonRust
                  else -> MaterialTheme.colorScheme.primary
                },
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
        if (!isInstalled && !isUnlocked) {
          Text(
            text = "Prereqs missing",
            style = MaterialTheme.typography.labelSmall,
            color = TrailAmber,
          )
        } else if (!isInstalled && activeConflicts.isNotEmpty()) {
          Text(
            text = "Conflicts active",
            style = MaterialTheme.typography.labelSmall,
            color = SignalCrimson,
          )
        }
      }
    }
  }
}

@Composable
private fun PartsStatCard(label: String, value: String, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun PartsNotFoundState(
  onOpenFolder: () -> Unit,
  onImportFiles: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxSize().padding(28.dp).testTag("parts_not_found_state"),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      modifier = Modifier.size(64.dp),
    ) {
      Icon(
        imageVector = Icons.Default.Extension,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
      )
    }
    Spacer(Modifier.height(16.dp))
    Text("parts.txt not found", style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(8.dp))
    Text(
      text = "No parts.txt file was found in the loaded folder or mounted .POD archives.",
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
