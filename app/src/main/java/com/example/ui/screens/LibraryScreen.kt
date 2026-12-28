package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.MountedPodInfo
import com.example.ui.AssetFilterCategory
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.CanyonRust
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

@Composable
fun LibraryScreen(
  uiState: EvoStudioUiState,
  onOpenFolder: () -> Unit,
  onImportFiles: () -> Unit,
  onSelectCategory: (AssetFilterCategory) -> Unit,
  onSearchChange: (String) -> Unit,
  onOpenAsset: (EvoAssetItem) -> Unit,
  onInspectPod: (MountedPodInfo) -> Unit,
  onDismissPodDetail: () -> Unit,
  onBrowsePodEntries: (MountedPodInfo) -> Unit,
  onClearPodFilter: () -> Unit,
  onToggleSelectionMode: () -> Unit,
  onToggleAssetSelection: (EvoAssetItem) -> Unit,
  onSelectAllVisible: (List<EvoAssetItem>) -> Unit,
  onSelectAllInPod: (MountedPodInfo) -> Unit,
  onClearSelection: () -> Unit,
  onExtractToZip: () -> Unit,
  onExtractToFolder: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showAccessHelp by remember { mutableStateOf(false) }

  val filteredItems =
    remember(
      uiState.catalog,
      uiState.selectedCategory,
      uiState.searchQuery,
      uiState.activePodFilter,
    ) {
      val podFilter = uiState.activePodFilter
      uiState.catalog.filter { item ->
        val matchesPod =
          podFilter == null ||
            (item.type != EvoAssetType.ARCHIVE_POD &&
              (item.id.startsWith("${podFilter.id}:") ||
                item.relativePath.startsWith("${podFilter.sourceLabel}/", ignoreCase = true)))

        val matchesCategory =
          when (uiState.selectedCategory) {
            AssetFilterCategory.ALL -> true
            AssetFilterCategory.MODELS -> item.type == EvoAssetType.MODEL_3D
            AssetFilterCategory.TRUCKS -> item.type == EvoAssetType.TRUCK_DEF
            AssetFilterCategory.TRACKS -> item.type == EvoAssetType.TRACK_DEF
            AssetFilterCategory.TEXTURES ->
              item.type == EvoAssetType.TEXTURE_RAW ||
                item.type == EvoAssetType.TEXTURE_OPA ||
                item.type == EvoAssetType.TEXTURE_IMAGE ||
                item.type == EvoAssetType.PALETTE_ACT
            AssetFilterCategory.AUDIO ->
              item.type == EvoAssetType.AUDIO_WAV || item.type == EvoAssetType.AUDIO_PCM
            AssetFilterCategory.TEXT_SPECS ->
              item.type == EvoAssetType.TRUCK_DEF || item.type == EvoAssetType.PLAIN_TEXT
            AssetFilterCategory.ARCHIVES -> item.type == EvoAssetType.ARCHIVE_POD
          }
        val q = uiState.searchQuery.trim()
        val matchesQuery =
          q.isEmpty() ||
            item.name.contains(q, ignoreCase = true) ||
            item.relativePath.contains(q, ignoreCase = true)
        matchesPod && matchesCategory && matchesQuery
      }
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("library_lazy_column"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      HeroBannerCard(
        workspaceLabel = uiState.workspaceLabel,
        hasHomeFolder = uiState.hasHomeFolder,
        onOpenFolder = onOpenFolder,
        onImportFiles = onImportFiles,
        onShowAccessHelp = { showAccessHelp = true },
      )
    }

    item {
      AnimatedVisibility(visible = uiState.isLoading || uiState.isExtracting) {
        LinearProgressIndicator(
          modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
          color = TrailAmber,
        )
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = uiState.searchQuery,
          onValueChange = onSearchChange,
          enabled = uiState.hasHomeFolder,
          placeholder = { Text("Filter SMF, BIN, SIT, LVL, RAW, WAV, POD...") },
          leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search assets") },
          trailingIcon = {
            if (uiState.searchQuery.isNotEmpty()) {
              IconButton(onClick = { onSearchChange("") }, enabled = uiState.hasHomeFolder) {
                Icon(Icons.Default.Clear, contentDescription = "Clear search")
              }
            }
          },
          singleLine = true,
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier.weight(1f).testTag("asset_search_input"),
        )
        FilterChip(
          selected = uiState.isSelectionMode,
          enabled = uiState.hasHomeFolder,
          onClick = onToggleSelectionMode,
          leadingIcon = {
            Icon(Icons.Default.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
          },
          label = { Text(if (uiState.isSelectionMode) "Done" else "Select") },
          modifier = Modifier.testTag("toggle_select_mode_chip"),
        )
      }
    }

    item {
      AnimatedVisibility(visible = uiState.isSelectionMode) {
        ExtractionActionBar(
          selectedCount = uiState.selectedAssetIds.size,
          isExtracting = uiState.isExtracting,
          onSelectVisible = { onSelectAllVisible(filteredItems) },
          onClearSelection = onClearSelection,
          onExtractToFolder = onExtractToFolder,
          onExtractToZip = onExtractToZip,
        )
      }
    }

    item {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        uiState.activePodFilter?.let { pod ->
          item {
            FilterChip(
              selected = true,
              onClick = onClearPodFilter,
              leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null, modifier = Modifier.size(16.dp)) },
              trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Clear POD filter", modifier = Modifier.size(16.dp)) },
              label = { Text("POD: ${pod.archive.name}") },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = CanyonRust.copy(alpha = 0.25f),
                  selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
          }
        }
        items(AssetFilterCategory.entries) { category ->
          val selected = category == uiState.selectedCategory
          FilterChip(
            selected = selected,
            enabled = uiState.hasHomeFolder,
            onClick = { onSelectCategory(category) },
            label = { Text(category.label) },
            colors =
              FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
              ),
            modifier = Modifier.testTag("filter_chip_${category.name.lowercase()}"),
          )
        }
      }
    }

    if (uiState.mountedPods.isNotEmpty()) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = "Mounted .POD Archives (${uiState.mountedPods.size})",
            style = MaterialTheme.typography.labelLarge,
            color = CanyonRust,
          )
          LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(uiState.mountedPods, key = { it.id }) { pod ->
              val isActivePod = uiState.activePodFilter?.id == pod.id
              Surface(
                shape = MaterialTheme.shapes.small,
                color = if (isActivePod) CanyonRust.copy(alpha = 0.24f) else CanyonRust.copy(alpha = 0.14f),
                border =
                  BorderStroke(
                    width = if (isActivePod) 1.5.dp else 1.dp,
                    color = if (isActivePod) TrailAmber else CanyonRust.copy(alpha = 0.45f),
                  ),
                modifier =
                  Modifier.clip(MaterialTheme.shapes.small)
                    .clickable { onInspectPod(pod) }
                    .testTag("mounted_pod_${pod.archive.name}"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(Icons.Default.Archive, contentDescription = null, tint = CanyonRust, modifier = Modifier.size(18.dp))
                  Column {
                    Text(pod.archive.name, style = MaterialTheme.typography.labelLarge)
                    Text(
                      text = "${pod.archive.magic} • ${pod.archive.entries.size} files • ${formatBytes(pod.totalFileBytes)}",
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
    }

    if (filteredItems.isEmpty() && !uiState.isLoading) {
      item {
        EmptyLibraryCard(
          hasHomeFolder = uiState.hasHomeFolder,
          onOpenFolder = onOpenFolder,
        )
      }
    } else {
      items(filteredItems, key = { it.id }) { item ->
        val isSelected = item.id in uiState.selectedAssetIds
        AssetRowCard(
          item = item,
          selectionMode = uiState.isSelectionMode,
          isSelected = isSelected,
          onClick = {
            if (uiState.isSelectionMode && item.type != EvoAssetType.ARCHIVE_POD) {
              onToggleAssetSelection(item)
            } else {
              onOpenAsset(item)
            }
          },
          onLongClick = {
            if (item.type != EvoAssetType.ARCHIVE_POD) {
              onToggleAssetSelection(item)
            }
          },
        )
      }
    }
  }

  val podDetail = uiState.selectedPodDetail
  if (podDetail != null) {
    PodArchiveDetailDialog(
      pod = podDetail,
      onDismiss = onDismissPodDetail,
      onBrowseEntries = { onBrowsePodEntries(podDetail) },
      onSelectAllForExtract = { onSelectAllInPod(podDetail) },
    )
  }

  if (showAccessHelp) {
    AccessGuideDialog(
      onDismiss = { showAccessHelp = false },
      onOpenFolder = {
        showAccessHelp = false
        onOpenFolder()
      },
      onImportFiles = {
        showAccessHelp = false
        onImportFiles()
      },
    )
  }
}

@Composable
private fun ExtractionActionBar(
  selectedCount: Int,
  isExtracting: Boolean,
  onSelectVisible: () -> Unit,
  onClearSelection: () -> Unit,
  onExtractToFolder: () -> Unit,
  onExtractToZip: () -> Unit,
) {
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    border = BorderStroke(1.dp, TrailAmber.copy(alpha = 0.5f)),
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "$selectedCount file(s) staged for extraction",
          style = MaterialTheme.typography.titleMedium,
          color = TrailAmber,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          TextButton(onClick = onSelectVisible, enabled = !isExtracting) {
            Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Visible")
          }
          TextButton(onClick = onClearSelection, enabled = !isExtracting) {
            Text("Clear")
          }
        }
      }

      Text(
        text = "Files keep their <POD_Name>/<Path> subfolder so multiple versions never overwrite each other.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = onExtractToFolder,
          enabled = selectedCount > 0 && !isExtracting,
          colors = ButtonDefaults.buttonColors(containerColor = TrailAmber),
          modifier = Modifier.weight(1f).testTag("extract_to_folder_button"),
        ) {
          Icon(Icons.Default.DriveFileMove, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Extract to Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(
          onClick = onExtractToZip,
          enabled = selectedCount > 0 && !isExtracting,
          modifier = Modifier.weight(1f).testTag("extract_to_zip_button"),
        ) {
          Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Export .ZIP", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }
  }
}

@Composable
private fun PodArchiveDetailDialog(
  pod: MountedPodInfo,
  onDismiss: () -> Unit,
  onBrowseEntries: () -> Unit,
  onSelectAllForExtract: () -> Unit,
) {
  val archive = pod.archive
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Default.Archive, contentDescription = null, tint = CanyonRust) },
    title = { Text(archive.name) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(archive.format.label, style = MaterialTheme.typography.labelLarge, color = TrailAmber)
        if (archive.description.isNotBlank()) {
          Text("Description: ${archive.description}", style = MaterialTheme.typography.bodyMedium)
        }
        if (archive.author.isNotBlank()) {
          Text("Author: ${archive.author}", style = MaterialTheme.typography.bodyMedium)
        }
        if (archive.copyright.isNotBlank()) {
          Text("Copyright: ${archive.copyright}", style = MaterialTheme.typography.bodyMedium)
        }
        Text(
          text = "Entries: ${archive.entries.size} • Payload: ${formatBytes(archive.totalPayloadBytes)}",
          style = MaterialTheme.typography.labelMedium,
          color = SageTeal,
        )
        Text(
          text = "Directory Offset: 0x${archive.dirOffset.toString(16).uppercase()}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text("Sample Entries:", style = MaterialTheme.typography.labelMedium)
        archive.entries.take(5).forEach { entry ->
          Text(
            text = "• ${entry.name} (${formatBytes(entry.size)})",
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
    },
    confirmButton = {
      Button(onClick = onBrowseEntries, modifier = Modifier.testTag("browse_pod_entries_button")) {
        Text("Filter Entries")
      }
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = onSelectAllForExtract, modifier = Modifier.testTag("select_pod_extract_button")) {
          Text("Stage All")
        }
        TextButton(onClick = onDismiss) {
          Text("Close")
        }
      }
    },
  )
}

@Composable
private fun AccessGuideDialog(
  onDismiss: () -> Unit,
  onOpenFolder: () -> Unit,
  onImportFiles: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Default.FolderOpen, contentDescription = null, tint = TrailAmber) },
    title = { Text("How to Give Access to .POD Files") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = "1. Grant Folder Access (Recommended):",
          style = MaterialTheme.typography.titleMedium,
          color = TrailAmber,
        )
        Text(
          text = "Copy your 4x4 Evolution Build 5 Beta Demo folder to Android Downloads or internal storage, tap 'Select Home Folder', and press 'Use this folder' -> 'Allow'. Android grants direct access to all .POD files inside.",
          style = MaterialTheme.typography.bodyMedium,
        )
        Text(
          text = "2. Multi-POD Version Comparison:",
          style = MaterialTheme.typography.titleMedium,
          color = SageTeal,
        )
        Text(
          text = "Tap 'POD / ZIP' to load multiple .POD files from different game builds into one workspace, then tap 'Select' (or long-press any file) to extract selected entries into folders or a .ZIP.",
          style = MaterialTheme.typography.bodyMedium,
        )
        Text(
          text = "3. Open From Files App:",
          style = MaterialTheme.typography.titleMedium,
          color = TelemetryBlue,
        )
        Text(
          text = "You can also share or open any .zip or .pod file from the Android Files app directly into Evo4x4 Loader.",
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    },
    confirmButton = {
      Button(onClick = onOpenFolder) { Text("Select Game Folder") }
    },
    dismissButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = onImportFiles) { Text("Pick POD/ZIP") }
        TextButton(onClick = onDismiss) { Text("Close") }
      }
    },
  )
}

@Composable
private fun HeroBannerCard(
  workspaceLabel: String,
  hasHomeFolder: Boolean,
  onOpenFolder: () -> Unit,
  onImportFiles: () -> Unit,
  onShowAccessHelp: () -> Unit,
) {
  val previewPainter =
    if (LocalInspectionMode.current) painterResource(R.drawable.img_trail_hero) else null

  Card(
    shape = MaterialTheme.shapes.large,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
  ) {
    Column {
      Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 8.5f)) {
        AsyncImage(
          model = R.drawable.img_trail_hero,
          contentDescription = "4x4 Evolution terrain wireframe telemetry banner",
          placeholder = previewPainter,
          error = previewPainter,
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
        Box(
          modifier =
            Modifier.fillMaxSize()
              .background(
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color.Black.copy(alpha = 0.15f),
                      MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f),
                    )
                )
              )
        )
        Column(
          modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Surface(
            color = TrailAmber.copy(alpha = 0.18f),
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, TrailAmber.copy(alpha = 0.5f)),
          ) {
            Text(
              text = workspaceLabel.uppercase(),
              style = MaterialTheme.typography.labelSmall,
              color = TrailAmber,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
          Text(
            text = "4x4 Evolution Content Loader",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Only compatible with the 4x4 Evolution Build 5 Beta Demo. Supports .SMF/.BIN models, .SIT/.LVL tracks, .TRK trucks, RAW/ACT/OPA/BMP/TGA textures, WAV/PCM audio & .POD archives.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = onOpenFolder,
          colors = ButtonDefaults.buttonColors(containerColor = TrailAmber),
          modifier = Modifier.weight(1f).testTag("open_folder_button"),
        ) {
          Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Home Folder", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(
          onClick = onImportFiles,
          enabled = hasHomeFolder,
          modifier = Modifier.weight(1f).testTag("import_files_button"),
        ) {
          Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("POD / ZIP", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedButton(
          onClick = onShowAccessHelp,
          enabled = hasHomeFolder,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          modifier = Modifier.testTag("access_help_button"),
        ) {
          Icon(Icons.Default.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Access Help", style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.weight(1f))
        Surface(
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
          shape = RoundedCornerShape(6.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Text(
            text = "Build 5 Beta Demo Only",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).testTag("build5_compat_badge"),
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AssetRowCard(
  item: EvoAssetItem,
  selectionMode: Boolean,
  isSelected: Boolean,
  onClick: () -> Unit,
  onLongClick: () -> Unit,
) {
  val (icon, accentColor) = assetVisuals(item.type)
  Surface(
    shape = MaterialTheme.shapes.medium,
    color = if (isSelected) TrailAmber.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainer,
    border =
      BorderStroke(
        width = if (isSelected) 1.5.dp else 1.dp,
        color = if (isSelected) TrailAmber else MaterialTheme.colorScheme.outlineVariant,
      ),
    modifier =
      Modifier.fillMaxWidth()
        .clip(MaterialTheme.shapes.medium)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        .testTag("asset_card_${item.name}"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (selectionMode && item.type != EvoAssetType.ARCHIVE_POD) {
        Checkbox(
          checked = isSelected,
          onCheckedChange = { onClick() },
          modifier = Modifier.testTag("checkbox_${item.name}"),
        )
      } else {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = accentColor.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
          modifier = Modifier.size(44.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = item.type.label, tint = accentColor, modifier = Modifier.size(22.dp))
          }
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = item.name,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
        }
        Text(
          text = item.relativePath,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
          color = accentColor.copy(alpha = 0.14f),
          shape = RoundedCornerShape(6.dp),
        ) {
          Text(
            text = item.extension.ifEmpty { "DAT" }.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = accentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
        Text(
          text = formatBytes(item.sizeBytes),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun EmptyLibraryCard(
  hasHomeFolder: Boolean,
  onOpenFolder: () -> Unit,
) {
  Card(
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth().testTag("empty_library_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Icon(
        Icons.Default.FolderOpen,
        contentDescription = null,
        tint = TrailAmber,
        modifier = Modifier.size(40.dp),
      )
      Text(
        text = if (hasHomeFolder) "No matching 4x4 Evolution files" else "Select Your Build 5 Beta Demo Folder",
        style = MaterialTheme.typography.titleLarge,
      )
      Text(
        text =
          if (hasHomeFolder) {
            "No files matched your active filter. Try another category or search term."
          } else {
            "Only compatible with the 4x4 Evolution Build 5 Beta Demo. Copy your extracted game folder to device storage and select it below to unlock all tools and tabs."
          },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Button(
        onClick = onOpenFolder,
        colors = ButtonDefaults.buttonColors(containerColor = TrailAmber),
        modifier = Modifier.testTag("empty_select_home_folder_button"),
      ) {
        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Select Home Folder")
      }
    }
  }
}

private fun assetVisuals(type: EvoAssetType): Pair<ImageVector, Color> {
  return when (type) {
    EvoAssetType.MODEL_3D -> Icons.Default.ViewInAr to TrailAmber
    EvoAssetType.TRACK_DEF -> Icons.Default.Terrain to SageTeal
    EvoAssetType.TRUCK_DEF -> Icons.Default.DirectionsCar to CanyonRust
    EvoAssetType.TEXTURE_RAW,
    EvoAssetType.TEXTURE_IMAGE -> Icons.Default.Image to TelemetryBlue
    EvoAssetType.TEXTURE_OPA -> Icons.Default.Layers to SageTeal
    EvoAssetType.PALETTE_ACT -> Icons.Default.Palette to TrailAmber
    EvoAssetType.AUDIO_WAV,
    EvoAssetType.AUDIO_PCM -> Icons.Default.AudioFile to SageTeal
    EvoAssetType.ARCHIVE_POD -> Icons.Default.Archive to CanyonRust
    EvoAssetType.PLAIN_TEXT -> Icons.Default.Code to TelemetryBlue
  }
}

fun formatBytes(bytes: Long): String {
  return when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format("%.1f MB", bytes / (1024f * 1024f))
  }
}
