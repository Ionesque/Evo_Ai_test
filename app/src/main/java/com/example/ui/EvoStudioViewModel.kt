package com.example.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioPlaybackState
import com.example.audio.PcmAudioPlayer
import com.example.data.EvoContentRepository
import com.example.data.SkidMarkTracker
import com.example.data.TruckAssemblyResult
import com.example.data.TruckDriveInput
import com.example.data.TruckDrivePhysics
import com.example.data.TruckDriveState
import com.example.data.TruckPartsResolver
import com.example.data.TruckPhysicsProfile
import com.example.model.DecodedAudio
import com.example.model.DecodedTexture
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.EvoModel3D
import com.example.model.EvoPartsCatalog
import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.MountedPodInfo
import com.example.model.RawPixelFormat
import com.example.model.SkyboxProjection
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TerrainGraphicsSettings
import com.example.model.TerrainSubdivision
import com.example.model.TerrainSurfaceMode
import com.example.data.WeatherAssetsHelper
import com.example.data.WeatherSpriteTextures
import com.example.model.TimeOfDay
import com.example.model.TrackPropAssets
import com.example.model.TruckDetailLevel
import com.example.model.WeatherType
import com.example.render.DistantTerrainTextureBuilder
import com.example.render.EndlessTerrainBuilder
import com.example.render.TerrainCullStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AssetFilterCategory(val label: String) {
  ALL("All"),
  MODELS("3D Models"),
  TRUCKS("Trucks"),
  TRACKS("Tracks"),
  TEXTURES("Textures"),
  AUDIO("Audio"),
  TEXT_SPECS("Specs & Text"),
  ARCHIVES("POD"),
}

data class EvoStudioUiState(
  val catalog: List<EvoAssetItem> = emptyList(),
  val mountedPods: List<MountedPodInfo> = emptyList(),
  val selectedPodDetail: MountedPodInfo? = null,
  val activePodFilter: MountedPodInfo? = null,
  val selectedCategory: AssetFilterCategory = AssetFilterCategory.ALL,
  val searchQuery: String = "",
  val isSelectionMode: Boolean = false,
  val selectedAssetIds: Set<String> = emptySet(),
  val hasHomeFolder: Boolean = false,
  val workspaceLabel: String = "No Home Folder Selected",
  val isLoading: Boolean = false,
  val isExtracting: Boolean = false,
  val statusBanner: String? = null,
  val errorMessage: String? = null,

  // 3D Model Viewer Stage State
  val activeModelItem: EvoAssetItem? = null,
  val activeModel: EvoModel3D? = null,
  val stageTexture: DecodedTexture? = null,
  val stageSubMeshTextures: Map<String, DecodedTexture> = emptyMap(),
  val hiddenModelPartIndices: Set<Int> = emptySet(),
  val wireframeEnabled: Boolean = false,
  val autoRotateEnabled: Boolean = true,
  val showGridEnabled: Boolean = true,

  // Dedicated Tracks State (.SIT / .LVL)
  val activeTrackItem: EvoAssetItem? = null,
  val activeTrack: EvoTrackData? = null,
  val activeTrackTexture: DecodedTexture? = null,
  val activeTerrainDetailTexture: DecodedTexture? = null,
  val activeTrackDistantBitmap: Bitmap? = null,
  val activeTrackDistantVersion: Long = 0L,
  val activeTrackPropAssets: TrackPropAssets = TrackPropAssets(),
  val isTrackLoading: Boolean = false,
  val trackLoadingName: String? = null,
  val trackLoadingProgress: Float = 0f,
  val trackLoadingStage: String = "",
  val isRebuildingTerrainTextures: Boolean = false,
  val trackWireframeEnabled: Boolean = false,
  val trackShowGridEnabled: Boolean = false,
  val terrainCenterX: Float = 128f,
  val terrainCenterZ: Float = 128f,
  val terrainRenderRadius: Int = TerrainGraphicsSettings.DEFAULT_DETAIL_DISTANCE,
  val terrainDistantRadius: Int = TerrainGraphicsSettings.DEFAULT_DISTANT_DISTANCE,
  val terrainDetailTexSize: Int = TerrainGraphicsSettings.DEFAULT_DETAIL_TEX_SIZE,
  val terrainDistantTexSize: Int = TerrainGraphicsSettings.DEFAULT_DISTANT_TEX_SIZE,
  val terrainCameraCullingEnabled: Boolean = false,
  val terrainCullStats: TerrainCullStats = TerrainCullStats(),
  val showTerrainShadows: Boolean = true,
  val showTrackProps: Boolean = true,
  val showTrackWaypoints: Boolean = true,
  val showCollisionBoxes: Boolean = true,
  val terrainSurfaceMode: TerrainSurfaceMode = TerrainSurfaceMode.AUTO,
  val terrainSubdivision: TerrainSubdivision = TerrainSubdivision.FULL,
  val freeCameraEnabled: Boolean = false,
  val freeCameraYawDeg: Float = 0f,
  val freeCameraPitchDeg: Float = -14f,
  val freeCameraHeightOffset: Float = 1.6f,
  val skyboxProjection: SkyboxProjection = SkyboxProjection.CYLINDER,
  val timeOfDay: TimeOfDay = TimeOfDay.DAY,
  val weather: WeatherType = WeatherType.CLEAR,
  val rainDropCount: Int = TerrainGraphicsSettings.DEFAULT_RAIN_COUNT,
  val snowFlakeCount: Int = TerrainGraphicsSettings.DEFAULT_SNOW_COUNT,
  val activeSkyboxTexture: DecodedTexture? = null,
  val weatherSpriteTextures: WeatherSpriteTextures? = null,
  val isAmbientRainPlaying: Boolean = false,

  // Test Drive State (.TRK physics simulation on active track)
  val drivePhysicsProfile: TruckPhysicsProfile = TruckPhysicsProfile.fromSpec(null),
  val driveState: TruckDriveState = TruckDriveState(),
  val driveChaseCameraEnabled: Boolean = true,
  val driveHeadlightsEnabled: Boolean = false,
  val driveMetricUnits: Boolean = false,
  val skidMarksVersion: Long = 0L,

  // Truck Assembly Preview State (.TRK)
  val activeTruckItem: EvoAssetItem? = null,
  val truckAssembly: TruckAssemblyResult? = null,
  val truckDetailLevel: TruckDetailLevel = TruckDetailLevel.HIGH,
  val frontSuspOverride: SuspensionType? = null,
  val rearSuspOverride: SuspensionType? = null,
  val frontSpringOverride: SpringType? = null,
  val rearSpringOverride: SpringType? = null,
  val truckSteeringAngle: Float = 0f,
  val truckPreviewHeadlightsEnabled: Boolean = false,
  val truckPreviewBrakeActive: Boolean = false,
  val selectedPaintIndex: Int = 0,
  val applyTruckPaintTint: Boolean = true,
  val opaAsPaintMask: Boolean = true,
  val equippedTruckPartIds: Set<String>? = null,

  // Texture Workbench State
  val activeTextureItem: EvoAssetItem? = null,
  val decodedTexture: DecodedTexture? = null,
  val rawWidthOverride: Int? = null,
  val rawHeightOverride: Int? = null,
  val rawFormatOverride: RawPixelFormat? = null,
  val selectedActPaletteItem: EvoAssetItem? = null,
  val applyOpaInWorkbench: Boolean = true,
  val crispPixelFilter: Boolean = true,

  // Audio Deck State
  val activeAudioItem: EvoAssetItem? = null,
  val decodedAudio: DecodedAudio? = null,
  val rawPcmSampleRate: Int = 22050,
  val rawPcmChannels: Int = 1,
  val rawPcmBits: Int = 16,

  // Plain-text Inspector State
  val activeTextItem: EvoAssetItem? = null,
  val activeTextContent: String = "",
  val activeTruckSpec: EvoTruckSpec? = null,

  // Addon Parts & Prerequisite Graph State (parts.txt)
  val partsCatalogs: List<EvoPartsCatalog> = emptyList(),
  val activePartsCatalogIndex: Int = 0,
  val selectedPartId: String? = null,
  val simulatedInstalledPartIds: Set<String> = emptySet(),
) {
  val activePartsCatalog: EvoPartsCatalog?
    get() = partsCatalogs.getOrNull(activePartsCatalogIndex) ?: partsCatalogs.firstOrNull()
}

class EvoStudioViewModel(
  application: Application,
) : AndroidViewModel(application) {

  private val repository = EvoContentRepository(application)
  private val audioPlayer = PcmAudioPlayer()
  private val ambientRainPlayer = PcmAudioPlayer().apply { setLooping(true) }

  private val _uiState = MutableStateFlow(EvoStudioUiState())
  val uiState: StateFlow<EvoStudioUiState> = _uiState.asStateFlow()

  val audioPlaybackState: StateFlow<AudioPlaybackState> = audioPlayer.state
  private var truckAssemblyJob: Job? = null
  private var terrainTextureJob: Job? = null
  private var trackLoadJob: Job? = null
  private var atmosphereJob: Job? = null
  private var distantVersionCounter = 0L
  val skidMarkTracker = SkidMarkTracker()

  fun importFolderTree(treeUri: Uri) {
    runCatching {
      getApplication<Application>().contentResolver.takePersistableUriPermission(
        treeUri,
        Intent.FLAG_GRANT_READ_URI_PERMISSION,
      )
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      runCatching { repository.scanTreeUri(treeUri) }
        .onSuccess { workspace ->
          if (workspace.items.isEmpty()) {
            _uiState.update {
              it.copy(
                isLoading = false,
                statusBanner = "No files found in selected folder",
              )
            }
          } else {
            val podNote =
              if (workspace.mountedPods.isNotEmpty()) "${workspace.mountedPods.size} PODs, " else ""
            _uiState.update {
              it.copy(
                hasHomeFolder = true,
                catalog = workspace.items,
                mountedPods = workspace.mountedPods,
                workspaceLabel = "Build 5 Demo ($podNote${workspace.items.size} assets)",
                isLoading = false,
                statusBanner =
                  "Indexed ${workspace.items.size} assets across ${workspace.mountedPods.size} .POD archive(s)",
              )
            }
            refreshPartsCatalogs(workspace.items, announceIfFound = true)
            preloadInitialItems(workspace.items)
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Failed to scan folder")
          }
        }
    }
  }

  fun importFiles(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      runCatching { repository.importDocumentUris(uris) }
        .onSuccess { workspace ->
          val imported = workspace.items
          val merged = (imported + _uiState.value.catalog.filterNot { existing -> imported.any { it.id == existing.id } })
          val mergedPods =
            (workspace.mountedPods + _uiState.value.mountedPods.filterNot { existing ->
              workspace.mountedPods.any { it.id == existing.id }
            })
          _uiState.update {
            it.copy(
              catalog = merged,
              mountedPods = mergedPods,
              workspaceLabel = "Workspace (${mergedPods.size} PODs, ${merged.size} assets)",
              isLoading = false,
              statusBanner =
                if (workspace.mountedPods.isNotEmpty()) {
                  "Mounted ${workspace.mountedPods.size} .POD archive(s) (${imported.size} entries)"
                } else {
                  "Imported ${imported.size} asset(s)"
                },
            )
          }
          imported.firstOrNull { it.type != EvoAssetType.ARCHIVE_POD }?.let { openAsset(it) }
          refreshPartsCatalogs(merged, announceIfFound = true)
          if (_uiState.value.activeTrack != null ||
            imported.any {
              it.name.equals("detail.raw", ignoreCase = true) ||
                it.name.equals("detail.opa", ignoreCase = true) ||
                it.name.equals("detail.act", ignoreCase = true)
            }
          ) {
            val detailTex =
              runCatching { repository.loadTerrainDetailTexture(merged, _uiState.value.activeTrackItem) }.getOrNull()
            if (detailTex != null) {
              _uiState.update { it.copy(activeTerrainDetailTexture = detailTex) }
            }
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Failed to import files")
          }
        }
    }
  }

  fun setCategory(category: AssetFilterCategory) {
    _uiState.update { it.copy(selectedCategory = category) }
  }

  fun setSearchQuery(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
  }

  fun clearBanner() {
    _uiState.update { it.copy(statusBanner = null, errorMessage = null) }
  }

  fun openAsset(item: EvoAssetItem, onNavigateRoute: ((String) -> Unit)? = null) {
    if (_uiState.value.isTrackLoading) return
    if (item.type == EvoAssetType.TRACK_DEF) {
      loadTrackWithProgress(item, onNavigateRoute ?: { /* default handled below */ }, navigateToTracksByDefault = onNavigateRoute == null)
      return
    }
    viewModelScope.launch {
      runCatching {
        when (item.type) {
          EvoAssetType.MODEL_3D -> {
            val (model, texMap) = repository.loadModel3DWithTextures(item, _uiState.value.catalog)
            val text =
              if (item.extension == "bin") {
                model.rawSummary
              } else {
                repository.readAssetText(item.source)
              }
            _uiState.update {
              it.copy(
                activeModelItem = item,
                activeModel = model,
                stageTexture = texMap.values.firstOrNull(),
                stageSubMeshTextures = texMap,
                hiddenModelPartIndices = emptySet(),
                activeTextItem = item,
                activeTextContent = text,
                activeTruckSpec = null,
              )
            }
            onNavigateRoute?.invoke(EvoRoute.VIEWPORT)
          }
          EvoAssetType.TRACK_DEF -> Unit
          EvoAssetType.TEXTURE_RAW,
          EvoAssetType.TEXTURE_OPA,
          EvoAssetType.TEXTURE_IMAGE,
          EvoAssetType.PALETTE_ACT -> {
            if (isTrackTerrainRawAsset(item, _uiState.value.catalog)) {
              val stem = item.name.substringBeforeLast('.')
              val matchingTrack =
                _uiState.value.catalog.firstOrNull {
                  it.type == EvoAssetType.TRACK_DEF &&
                    it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
                }
              if (matchingTrack != null) {
                openAsset(matchingTrack, onNavigateRoute)
              } else {
                _uiState.update {
                  it.copy(
                    statusBanner = "${item.name} is track terrain heightmap data — open its .SIT/.LVL in Tracks",
                  )
                }
              }
              return@runCatching
            }
            val applyOpa = _uiState.value.applyOpaInWorkbench
            val decoded = repository.decodeTextureAuto(item, _uiState.value.catalog, applyOpa = applyOpa)
            _uiState.update {
              it.copy(
                activeTextureItem = item,
                decodedTexture = decoded,
                rawWidthOverride = decoded?.width,
                rawHeightOverride = decoded?.height,
                rawFormatOverride = null,
                selectedActPaletteItem =
                  if (item.type == EvoAssetType.PALETTE_ACT) item else it.selectedActPaletteItem,
                errorMessage = if (decoded == null) "Could not decode texture ${item.name}" else null,
              )
            }
            onNavigateRoute?.invoke(EvoRoute.TEXTURES)
          }
          EvoAssetType.AUDIO_WAV,
          EvoAssetType.AUDIO_PCM -> {
            val st = _uiState.value
            val decoded =
              repository.decodeAudio(
                item,
                sampleRate = st.rawPcmSampleRate,
                channels = st.rawPcmChannels,
                bitsPerSample = st.rawPcmBits,
              )
            audioPlayer.stop()
            _uiState.update {
              it.copy(
                activeAudioItem = item,
                decodedAudio = decoded,
                errorMessage = if (decoded == null) "Could not decode audio ${item.name}" else null,
              )
            }
            onNavigateRoute?.invoke(EvoRoute.AUDIO)
          }
          EvoAssetType.TRUCK_DEF -> {
            previewTruckInternal(item, onNavigateRoute = onNavigateRoute)
          }
          EvoAssetType.PLAIN_TEXT -> {
            val text = repository.readAssetText(item.source)
            _uiState.update {
              it.copy(
                activeTextItem = item,
                activeTextContent = text,
                activeTruckSpec = null,
              )
            }
            onNavigateRoute?.invoke(EvoRoute.INSPECTOR)
          }
          EvoAssetType.ARCHIVE_POD -> {
            val matchingPod =
              _uiState.value.mountedPods.firstOrNull {
                it.archive.name.equals(item.name, ignoreCase = true) ||
                  it.sourceLabel.equals(item.relativePath, ignoreCase = true)
              }
            if (matchingPod != null) {
              _uiState.update { it.copy(selectedPodDetail = matchingPod) }
            } else {
              _uiState.update {
                it.copy(
                  statusBanner = "${item.name} contents are listed in the archive browser",
                  selectedCategory = AssetFilterCategory.ALL,
                  searchQuery = item.name,
                )
              }
            }
          }
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(errorMessage = err.localizedMessage ?: "Failed to open ${item.name}")
        }
      }
    }
  }

  fun inspectPodArchive(pod: MountedPodInfo) {
    _uiState.update { it.copy(selectedPodDetail = pod) }
  }

  fun dismissPodDetail() {
    _uiState.update { it.copy(selectedPodDetail = null) }
  }

  fun filterByPod(pod: MountedPodInfo) {
    _uiState.update {
      it.copy(
        selectedPodDetail = null,
        selectedCategory = AssetFilterCategory.ALL,
        activePodFilter = pod,
      )
    }
  }

  fun clearPodFilter() {
    _uiState.update { it.copy(activePodFilter = null) }
  }

  fun toggleSelectionMode() {
    _uiState.update { st ->
      val next = !st.isSelectionMode
      st.copy(
        isSelectionMode = next,
        selectedAssetIds = if (next) st.selectedAssetIds else emptySet(),
      )
    }
  }

  fun toggleAssetSelection(item: EvoAssetItem) {
    if (item.type == EvoAssetType.ARCHIVE_POD) return
    _uiState.update { st ->
      val nextSet = st.selectedAssetIds.toMutableSet()
      if (!nextSet.add(item.id)) {
        nextSet.remove(item.id)
      }
      st.copy(
        isSelectionMode = true,
        selectedAssetIds = nextSet,
      )
    }
  }

  fun selectAllVisible(visibleItems: List<EvoAssetItem>) {
    val selectableIds =
      visibleItems
        .filter { it.type != EvoAssetType.ARCHIVE_POD }
        .map { it.id }
    _uiState.update { st ->
      st.copy(
        isSelectionMode = true,
        selectedAssetIds = st.selectedAssetIds + selectableIds,
      )
    }
  }

  fun selectAllInPod(pod: MountedPodInfo) {
    val podEntries =
      _uiState.value.catalog.filter { item ->
        item.type != EvoAssetType.ARCHIVE_POD &&
          (item.id.startsWith("${pod.id}:") ||
            item.relativePath.startsWith("${pod.sourceLabel}/", ignoreCase = true) ||
            (pod.id.startsWith("demo_pod:") &&
              item.relativePath.startsWith("${pod.archive.name}/", ignoreCase = true)))
      }
    val ids = podEntries.map { it.id }
    _uiState.update { st ->
      st.copy(
        selectedPodDetail = null,
        isSelectionMode = true,
        selectedAssetIds = st.selectedAssetIds + ids,
        statusBanner = "Added ${ids.size} file(s) from ${pod.archive.name} to extraction queue",
      )
    }
  }

  fun clearSelection() {
    _uiState.update { it.copy(isSelectionMode = false, selectedAssetIds = emptySet()) }
  }

  fun extractSelectedToZip(destZipUri: Uri) {
    val selected = selectedItemsFromState()
    if (selected.isEmpty()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isExtracting = true, errorMessage = null) }
      runCatching { repository.extractItemsToZip(selected, destZipUri) }
        .onSuccess { res ->
          _uiState.update {
            it.copy(
              isExtracting = false,
              statusBanner =
                "Extracted ${res.extractedCount} file(s) (${formatSize(res.totalBytes)}) to ZIP",
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isExtracting = false,
              errorMessage = err.localizedMessage ?: "ZIP extraction failed",
            )
          }
        }
    }
  }

  fun extractSelectedToFolder(destTreeUri: Uri) {
    val selected = selectedItemsFromState()
    if (selected.isEmpty()) return
    viewModelScope.launch {
      _uiState.update { it.copy(isExtracting = true, errorMessage = null) }
      runCatching { repository.extractItemsToTree(selected, destTreeUri) }
        .onSuccess { res ->
          val failNote =
            if (res.failedNames.isNotEmpty()) " (${res.failedNames.size} failed)" else ""
          _uiState.update {
            it.copy(
              isExtracting = false,
              statusBanner =
                "Extracted ${res.extractedCount} file(s) (${formatSize(res.totalBytes)}) to folder$failNote",
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isExtracting = false,
              errorMessage = err.localizedMessage ?: "Folder extraction failed",
            )
          }
        }
    }
  }

  fun exportActiveTextFile(destUri: Uri) {
    val item = _uiState.value.activeTextItem ?: return
    viewModelScope.launch {
      runCatching { repository.exportSingleItem(item, destUri) }
        .onSuccess { bytes ->
          _uiState.update {
            it.copy(statusBanner = "Exported ${item.name} (${formatSize(bytes)})")
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(errorMessage = err.localizedMessage ?: "Export failed")
          }
        }
    }
  }

  private fun selectedItemsFromState(): List<EvoAssetItem> {
    val ids = _uiState.value.selectedAssetIds
    return _uiState.value.catalog.filter { it.id in ids }
  }

  private fun formatSize(bytes: Long): String {
    return when {
      bytes < 1024L -> "$bytes B"
      bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
      else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }
  }

  fun toggleModelPartVisibility(partIndex: Int) {
    _uiState.update { st ->
      val next = st.hiddenModelPartIndices.toMutableSet()
      if (!next.add(partIndex)) {
        next.remove(partIndex)
      }
      st.copy(hiddenModelPartIndices = next)
    }
  }

  fun setAllModelPartsVisible(visible: Boolean) {
    _uiState.update { st ->
      val count = st.activeModel?.subMeshes?.size ?: 0
      st.copy(
        hiddenModelPartIndices = if (visible || count <= 0) emptySet() else (0 until count).toSet(),
      )
    }
  }

  fun toggleWireframe() {
    _uiState.update { it.copy(wireframeEnabled = !it.wireframeEnabled) }
  }

  fun toggleAutoRotate() {
    _uiState.update { it.copy(autoRotateEnabled = !it.autoRotateEnabled) }
  }

  fun toggleGrid() {
    _uiState.update { it.copy(showGridEnabled = !it.showGridEnabled) }
  }

  fun toggleTrackWireframe() {
    _uiState.update { it.copy(trackWireframeEnabled = !it.trackWireframeEnabled) }
  }

  fun toggleTrackGrid() {
    _uiState.update { it.copy(trackShowGridEnabled = !it.trackShowGridEnabled) }
  }

  private fun loadTrackWithProgress(
    item: EvoAssetItem,
    onNavigateRoute: ((String) -> Unit)?,
    navigateToTracksByDefault: Boolean = false,
  ) {
    if (_uiState.value.isTrackLoading) return
    terrainTextureJob?.cancel()
    trackLoadJob?.cancel()
    trackLoadJob =
      viewModelScope.launch {
        _uiState.update {
          it.copy(
            isTrackLoading = true,
            trackLoadingName = item.name,
            trackLoadingProgress = 0.02f,
            trackLoadingStage = "Preparing ${item.name}…",
            errorMessage = null,
          )
        }
        try {
          val st = _uiState.value
          val (rawTrack, tex) =
            repository.loadTrackData(
              item = item,
              catalog = st.catalog,
              detailTileTexSize = st.terrainDetailTexSize,
            ) { fraction, stage ->
              _uiState.update { cur ->
                cur.copy(
                  trackLoadingProgress = (0.04f + fraction * 0.52f).coerceIn(0f, 0.99f),
                  trackLoadingStage = stage,
                )
              }
            }

          _uiState.update {
            it.copy(
              trackLoadingProgress = 0.56f,
              trackLoadingStage = "Loading scenery & collision models…",
            )
          }
          val propAssets =
            repository.loadTrackPropAssets(rawTrack, item, st.catalog) { fraction, stage ->
              _uiState.update { cur ->
                cur.copy(
                  trackLoadingProgress = (0.56f + fraction * 0.24f).coerceIn(0f, 0.99f),
                  trackLoadingStage = stage,
                )
              }
            }

          val track = rawTrack.copy(loadedPropModelCount = propAssets.modelsByName.size)
          _uiState.update {
            it.copy(
              trackLoadingProgress = 0.80f,
              trackLoadingStage = "Baking distant terrain texture…",
            )
          }
          val distantBmp =
            withContext(Dispatchers.Default) {
              DistantTerrainTextureBuilder.buildMergedBitmap(
                track = track,
                atlasTexture = tex,
                requestedSize = st.terrainDistantTexSize,
                applyShadows = st.showTerrainShadows,
              ) { fraction ->
                _uiState.update { cur ->
                  cur.copy(
                    trackLoadingProgress = (0.80f + fraction * 0.16f).coerceIn(0f, 0.99f),
                    trackLoadingStage = "Baking distant terrain texture (${(fraction * 100).toInt()}%)",
                  )
                }
              }
            }
          val distantVer = ++distantVersionCounter
          _uiState.update {
            it.copy(
              trackLoadingProgress = 0.98f,
              trackLoadingStage = "Finalizing track scene…",
            )
          }
          val text = repository.readAssetText(item.source)
          val initialDrive =
            TruckDrivePhysics.initialStateForTrack(
              track = track,
              surfaceMode = _uiState.value.terrainSurfaceMode,
              weather = _uiState.value.weather,
            )
          val initX = initialDrive.tileX
          val initZ = initialDrive.tileZ

          val detailTex =
            runCatching { repository.loadTerrainDetailTexture(_uiState.value.catalog, item) }.getOrNull()
          skidMarkTracker.reset()
          _uiState.update {
            it.copy(
              activeTrackItem = item,
              activeTrack = track,
              activeTrackTexture = tex,
              activeTerrainDetailTexture = detailTex,
              skidMarksVersion = skidMarkTracker.version,
              activeTrackDistantBitmap = distantBmp,
              activeTrackDistantVersion = distantVer,
              activeTrackPropAssets = propAssets,
              terrainCenterX = initX,
              terrainCenterZ = initZ,
              freeCameraYawDeg = 0f,
              freeCameraPitchDeg = -14f,
              freeCameraHeightOffset = 1.6f,
              driveState = initialDrive.copy(lowRange = it.driveState.lowRange),
              activeTextItem = item,
              activeTextContent = text,
              activeTruckSpec = null,
              isTrackLoading = false,
              trackLoadingName = null,
              trackLoadingProgress = 1f,
              trackLoadingStage = "",
            )
          }
          refreshAtmosphereSkyAndAudio(announce = false)
          if (!navigateToTracksByDefault) {
            onNavigateRoute?.invoke(EvoRoute.TRACKS)
          }
        } catch (t: Throwable) {
          _uiState.update {
            it.copy(
              isTrackLoading = false,
              trackLoadingName = null,
              trackLoadingProgress = 0f,
              trackLoadingStage = "",
              errorMessage = t.localizedMessage ?: "Failed to load track ${item.name}",
            )
          }
        }
      }
  }

  fun selectTrackForDrive(item: EvoAssetItem) {
    if (_uiState.value.isTrackLoading) return
    loadTrackWithProgress(item, onNavigateRoute = null, navigateToTracksByDefault = true)
  }

  fun selectTruckForDrive(item: EvoAssetItem) {
    if (_uiState.value.isTrackLoading) return
    previewTruck(item, onNavigateRoute = null)
  }

  fun stepTestDrive(throttle: Float, brakeReverse: Float, steer: Float, dtSec: Float) {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { st ->
      val track = st.activeTrack ?: return@update st
      val terrain = track.terrainData ?: return@update st
      val nextDrive =
        TruckDrivePhysics.step(
          state = st.driveState,
          input = TruckDriveInput(throttle = throttle, brakeReverse = brakeReverse, steer = steer),
          profile = st.drivePhysicsProfile,
          track = track,
          dtSec = dtSec,
          surfaceMode = st.terrainSurfaceMode,
          weather = st.weather,
        )
      skidMarkTracker.updateFromDriveState(
        state = nextDrive,
        profile = st.drivePhysicsProfile,
        tileSizeFt = terrain.tileSizeFt,
        gridSize = terrain.gridSize,
      ) { tileX, tileZ ->
        TruckDrivePhysics.effectiveGroundHeightFt(
          terrain = terrain,
          track = track,
          tileX = tileX,
          tileZ = tileZ,
          weather = st.weather,
          surfaceMode = st.terrainSurfaceMode,
          sitVersion = track.sitVersion,
        )
      }
      st.copy(driveState = nextDrive, skidMarksVersion = skidMarkTracker.version)
    }
  }

  fun resetTestDrive() {
    if (_uiState.value.isTrackLoading) return
    skidMarkTracker.reset()
    _uiState.update { st ->
      val initial = TruckDrivePhysics.initialStateForTrack(st.activeTrack, st.terrainSurfaceMode, st.weather)
      st.copy(
        driveState = initial.copy(lowRange = st.driveState.lowRange),
        skidMarksVersion = skidMarkTracker.version,
      )
    }
  }

  fun toggleDriveLowRange() {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { st ->
      st.copy(driveState = st.driveState.copy(lowRange = !st.driveState.lowRange))
    }
  }

  fun toggleDriveChaseCamera() {
    _uiState.update { st ->
      st.copy(driveChaseCameraEnabled = !st.driveChaseCameraEnabled)
    }
  }

  fun toggleDriveHeadlights() {
    _uiState.update { st ->
      st.copy(driveHeadlightsEnabled = !st.driveHeadlightsEnabled)
    }
  }

  fun toggleDriveUnits() {
    _uiState.update { st ->
      st.copy(driveMetricUnits = !st.driveMetricUnits)
    }
  }

  fun toggleTruckPreviewHeadlights() {
    _uiState.update { st ->
      st.copy(truckPreviewHeadlightsEnabled = !st.truckPreviewHeadlightsEnabled)
    }
  }

  fun toggleTruckPreviewBrake() {
    _uiState.update { st ->
      st.copy(truckPreviewBrakeActive = !st.truckPreviewBrakeActive)
    }
  }

  fun moveTerrainCenter(dx: Float, dz: Float) {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { st ->
      val grid = st.activeTrack?.terrainData?.gridSize?.toFloat() ?: return@update st
      fun wrap(v: Float): Float {
        val m = v % grid
        return if (m < 0f) m + grid else m
      }
      st.copy(
        terrainCenterX = wrap(st.terrainCenterX + dx),
        terrainCenterZ = wrap(st.terrainCenterZ + dz),
      )
    }
  }

  fun jumpTerrainToStart() {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { st ->
      val track = st.activeTrack ?: return@update st
      val terrain = track.terrainData ?: return@update st
      val startX =
        track.startWorldPos?.let { terrain.wrapCoord((it.x / terrain.tileSizeFt).toInt()).toFloat() }
          ?: (terrain.gridSize * 0.5f)
      val startZ =
        track.startWorldPos?.let { terrain.wrapCoord((it.z / terrain.tileSizeFt).toInt()).toFloat() }
          ?: (terrain.gridSize * 0.5f)
      st.copy(terrainCenterX = startX, terrainCenterZ = startZ)
    }
  }

  fun setTerrainRenderRadius(radius: Int) {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { st ->
      val clampedDetail =
        radius.coerceIn(
          TerrainGraphicsSettings.DETAIL_DISTANCE_MIN,
          TerrainGraphicsSettings.DETAIL_DISTANCE_MAX,
        )
      st.copy(
        terrainRenderRadius = clampedDetail,
        terrainDistantRadius = st.terrainDistantRadius.coerceIn(clampedDetail, TerrainGraphicsSettings.DISTANT_DISTANCE_MAX),
      )
    }
  }

  fun setTerrainDistantRadius(radius: Int) {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { st ->
      st.copy(
        terrainDistantRadius = radius.coerceIn(st.terrainRenderRadius, TerrainGraphicsSettings.DISTANT_DISTANCE_MAX),
      )
    }
  }

  fun setTerrainDetailTexSize(sizePx: Int) {
    if (_uiState.value.isTrackLoading) return
    val safeSize =
      TerrainGraphicsSettings.DETAIL_TEX_SIZES.minByOrNull { kotlin.math.abs(it - sizePx) }
        ?: TerrainGraphicsSettings.DEFAULT_DETAIL_TEX_SIZE
    val cur = _uiState.value
    if (cur.terrainDetailTexSize == safeSize) return
    _uiState.update { it.copy(terrainDetailTexSize = safeSize) }
    val track = cur.activeTrack ?: return
    val trackItem = cur.activeTrackItem ?: return
    if (track.terrainData == null) return

    terrainTextureJob?.cancel()
    terrainTextureJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isRebuildingTerrainTextures = true) }
        runCatching {
          val (updatedTrack, newAtlas) =
            repository.rebuildTrackDetailAtlas(track, trackItem, _uiState.value.catalog, safeSize)
          val newDistant =
            withContext(Dispatchers.Default) {
              DistantTerrainTextureBuilder.buildMergedBitmap(
                track = updatedTrack,
                atlasTexture = newAtlas,
                requestedSize = _uiState.value.terrainDistantTexSize,
                applyShadows = _uiState.value.showTerrainShadows,
              )
            }
          val ver = ++distantVersionCounter
          _uiState.update {
            it.copy(
              activeTrack = updatedTrack,
              activeTrackTexture = newAtlas,
              activeTrackDistantBitmap = newDistant,
              activeTrackDistantVersion = ver,
              isRebuildingTerrainTextures = false,
            )
          }
        }.onFailure { err ->
          _uiState.update {
            it.copy(
              isRebuildingTerrainTextures = false,
              errorMessage = err.localizedMessage ?: "Failed to rebuild terrain textures",
            )
          }
        }
      }
  }

  fun setTerrainDistantTexSize(sizePx: Int) {
    if (_uiState.value.isTrackLoading) return
    val safeSize = DistantTerrainTextureBuilder.sanitizeResolution(sizePx)
    val cur = _uiState.value
    if (cur.terrainDistantTexSize == safeSize) return
    _uiState.update { it.copy(terrainDistantTexSize = safeSize) }
    val track = cur.activeTrack ?: return
    if (track.terrainData == null) return
    rebakeDistantTexture(track, cur.activeTrackTexture, safeSize, cur.showTerrainShadows)
  }

  fun toggleTerrainCameraCulling() {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { it.copy(terrainCameraCullingEnabled = !it.terrainCameraCullingEnabled) }
  }

  fun updateTerrainCullStats(stats: TerrainCullStats) {
    _uiState.update { it.copy(terrainCullStats = stats) }
  }

  fun resetTerrainGraphicsSettings() {
    val defaults = TerrainGraphicsSettings()
    val prevDetailTex = _uiState.value.terrainDetailTexSize
    val prevDistantTex = _uiState.value.terrainDistantTexSize
    _uiState.update {
      it.copy(
        terrainRenderRadius = defaults.detailDistance,
        terrainDistantRadius = defaults.distantDistance,
        terrainSubdivision = defaults.subdivision,
        terrainSurfaceMode = defaults.surfaceMode,
        terrainCameraCullingEnabled = defaults.cameraCullingEnabled,
        skyboxProjection = SkyboxProjection.CYLINDER,
        timeOfDay = TimeOfDay.DAY,
        weather = WeatherType.CLEAR,
        rainDropCount = TerrainGraphicsSettings.DEFAULT_RAIN_COUNT,
        snowFlakeCount = TerrainGraphicsSettings.DEFAULT_SNOW_COUNT,
        isAmbientRainPlaying = false,
      )
    }
    ambientRainPlayer.stop()
    refreshAtmosphereSkyAndAudio(announce = false)
    if (prevDetailTex != defaults.detailTileTextureSize) {
      setTerrainDetailTexSize(defaults.detailTileTextureSize)
    } else if (prevDistantTex != defaults.distantTextureSize) {
      setTerrainDistantTexSize(defaults.distantTextureSize)
    }
  }

  private fun rebakeDistantTexture(
    track: EvoTrackData,
    atlasTex: DecodedTexture?,
    texSize: Int,
    applyShadows: Boolean,
  ) {
    terrainTextureJob?.cancel()
    terrainTextureJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isRebuildingTerrainTextures = true) }
        val newDistant =
          withContext(Dispatchers.Default) {
            runCatching {
              DistantTerrainTextureBuilder.buildMergedBitmap(
                track = track,
                atlasTexture = atlasTex,
                requestedSize = texSize,
                applyShadows = applyShadows,
              )
            }.getOrNull()
          }
        val ver = ++distantVersionCounter
        _uiState.update {
          it.copy(
            activeTrackDistantBitmap = newDistant,
            activeTrackDistantVersion = ver,
            isRebuildingTerrainTextures = false,
          )
        }
      }
  }

  fun toggleTerrainShadows() {
    val nextShadows = !_uiState.value.showTerrainShadows
    _uiState.update { it.copy(showTerrainShadows = nextShadows) }
    val cur = _uiState.value
    val track = cur.activeTrack ?: return
    if (track.terrainData != null) {
      rebakeDistantTexture(track, cur.activeTrackTexture, cur.terrainDistantTexSize, nextShadows)
    }
  }

  fun toggleTrackProps() {
    _uiState.update { it.copy(showTrackProps = !it.showTrackProps) }
  }

  fun toggleTrackWaypoints() {
    _uiState.update { it.copy(showTrackWaypoints = !it.showTrackWaypoints) }
  }

  fun toggleCollisionBoxes() {
    _uiState.update { it.copy(showCollisionBoxes = !it.showCollisionBoxes) }
  }

  fun toggleFreeCamera() {
    _uiState.update { it.copy(freeCameraEnabled = !it.freeCameraEnabled) }
  }

  fun stepFreeCamera(
    moveX: Float,
    moveY: Float,
    lookX: Float,
    lookY: Float,
    elevDelta: Float,
    dtSec: Float,
  ) {
    if (_uiState.value.isTrackLoading) return
    val clampedDt = dtSec.coerceIn(0f, 0.1f)
    if (clampedDt <= 0f) return
    _uiState.update { st ->
      val grid = st.activeTrack?.terrainData?.gridSize?.toFloat()
      val newYaw = ((st.freeCameraYawDeg + lookX * 95f * clampedDt) % 360f + 360f) % 360f
      val newPitch = (st.freeCameraPitchDeg + lookY * 70f * clampedDt).coerceIn(-80f, 80f)
      val newHeight = (st.freeCameraHeightOffset + elevDelta * 2.4f * clampedDt).coerceIn(0.15f, 18f)

      if (grid != null && (moveX != 0f || moveY != 0f)) {
        val yawRad = Math.toRadians(newYaw.toDouble())
        val fwdX = kotlin.math.sin(yawRad).toFloat()
        val fwdZ = -kotlin.math.cos(yawRad).toFloat()
        val rightX = kotlin.math.cos(yawRad).toFloat()
        val rightZ = kotlin.math.sin(yawRad).toFloat()
        val speedTilesPerSec = 14f
        val dx = (fwdX * moveY + rightX * moveX) * speedTilesPerSec * clampedDt
        val dz = (fwdZ * moveY + rightZ * moveX) * speedTilesPerSec * clampedDt
        fun wrap(v: Float): Float {
          val m = v % grid
          return if (m < 0f) m + grid else m
        }
        st.copy(
          terrainCenterX = wrap(st.terrainCenterX + dx),
          terrainCenterZ = wrap(st.terrainCenterZ + dz),
          freeCameraYawDeg = newYaw,
          freeCameraPitchDeg = newPitch,
          freeCameraHeightOffset = newHeight,
        )
      } else {
        st.copy(
          freeCameraYawDeg = newYaw,
          freeCameraPitchDeg = newPitch,
          freeCameraHeightOffset = newHeight,
        )
      }
    }
  }

  fun setTerrainSurfaceMode(mode: TerrainSurfaceMode) {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { it.copy(terrainSurfaceMode = mode) }
  }

  fun cycleTerrainSurfaceMode() {
    if (_uiState.value.isTrackLoading) return
    _uiState.update { st ->
      val sitVersion = st.activeTrack?.sitVersion ?: 3
      val currentEffective =
        com.example.render.TerrainSplineProcessor.resolveEffectiveMode(st.terrainSurfaceMode, sitVersion)
      val next =
        when (currentEffective) {
          TerrainSurfaceMode.SPLINE_EVO -> TerrainSurfaceMode.FLATTEN_MTM
          TerrainSurfaceMode.FLATTEN_MTM -> TerrainSurfaceMode.RAW
          TerrainSurfaceMode.RAW,
          TerrainSurfaceMode.AUTO -> TerrainSurfaceMode.SPLINE_EVO
        }
      st.copy(terrainSurfaceMode = next)
    }
  }

  fun setTerrainSubdivision(@Suppress("UNUSED_PARAMETER") subdivision: TerrainSubdivision) {
    if (_uiState.value.isTrackLoading) return
    // Ground collision & detail mesh subdivisions are locked to 4×4 regardless of visual appearance.
    _uiState.update { st ->
      st.copy(terrainSubdivision = TerrainSubdivision.FULL)
    }
  }

  fun applyTextureToStage(texture: DecodedTexture?) {
    _uiState.update {
      it.copy(
        stageTexture = texture,
        stageSubMeshTextures = emptyMap(),
        statusBanner =
          if (texture != null) "Applied ${texture.name} to 3D Stage" else "Cleared 3D Stage texture",
      )
    }
  }

  fun previewTruck(item: EvoAssetItem, onNavigateRoute: ((String) -> Unit)? = null) {
    if (_uiState.value.isTrackLoading) return
    truckAssemblyJob?.cancel()
    truckAssemblyJob =
      viewModelScope.launch {
        _uiState.update {
          it.copy(
            frontSuspOverride = null,
            rearSuspOverride = null,
            frontSpringOverride = null,
            rearSpringOverride = null,
            equippedTruckPartIds = null,
            hiddenModelPartIndices = emptySet(),
          )
        }
        previewTruckInternal(item, onNavigateRoute)
      }
  }

  fun toggleTruckEquippedPart(partId: String) {
    val cur = _uiState.value
    val item = cur.activeTruckItem ?: return
    val catalog = cur.activePartsCatalog
    val baseEquipped =
      cur.equippedTruckPartIds
        ?: cur.truckAssembly?.partsResolution?.equippedPartIds
        ?: cur.activeTruckSpec?.stockParts?.toSet()
        ?: emptySet()
    val next = baseEquipped.toMutableSet()
    val targetPart = catalog?.parts?.firstOrNull { it.id.equals(partId, ignoreCase = true) }
    val canonicalId = targetPart?.id ?: partId
    val existing = next.firstOrNull { it.equals(canonicalId, ignoreCase = true) }
    if (existing != null) {
      next.remove(existing)
    } else {
      if (targetPart != null) {
        val incompatLower = targetPart.incompatibles.map { it.lowercase() }.toSet()
        next.removeAll { it.lowercase() in incompatLower }
        if (TruckPartsResolver.isTirePart(targetPart)) {
          val otherTireIdsLower =
            catalog.parts
              .filter { TruckPartsResolver.isTirePart(it) && !it.id.equals(canonicalId, ignoreCase = true) }
              .map { it.id.lowercase() }
              .toSet()
          next.removeAll { it.lowercase() in otherTireIdsLower }
        }
      }
      next.add(canonicalId)
    }
    _uiState.update { it.copy(equippedTruckPartIds = next) }
    truckAssemblyJob?.cancel()
    truckAssemblyJob = viewModelScope.launch { previewTruckInternal(item, onNavigateRoute = null) }
  }

  fun resetTruckEquippedParts() {
    val item = _uiState.value.activeTruckItem
    _uiState.update { it.copy(equippedTruckPartIds = null) }
    if (item != null) {
      truckAssemblyJob?.cancel()
      truckAssemblyJob = viewModelScope.launch { previewTruckInternal(item, onNavigateRoute = null) }
    }
  }

  fun setTruckDetailLevel(detailLevel: TruckDetailLevel) {
    val item = _uiState.value.activeTruckItem
    _uiState.update { it.copy(truckDetailLevel = detailLevel) }
    if (item != null) {
      truckAssemblyJob?.cancel()
      truckAssemblyJob = viewModelScope.launch { previewTruckInternal(item, onNavigateRoute = null) }
    }
  }

  fun setTruckSuspensionOptions(
    frontSusp: SuspensionType? = _uiState.value.frontSuspOverride,
    rearSusp: SuspensionType? = _uiState.value.rearSuspOverride,
    frontSpring: SpringType? = _uiState.value.frontSpringOverride,
    rearSpring: SpringType? = _uiState.value.rearSpringOverride,
  ) {
    val item = _uiState.value.activeTruckItem ?: return
    truckAssemblyJob?.cancel()
    truckAssemblyJob =
      viewModelScope.launch {
        _uiState.update {
          it.copy(
            frontSuspOverride = frontSusp,
            rearSuspOverride = rearSusp,
            frontSpringOverride = frontSpring,
            rearSpringOverride = rearSpring,
          )
        }
        previewTruckInternal(item, onNavigateRoute = null)
      }
  }

  fun resetTruckSuspensionToSpec() {
    setTruckSuspensionOptions(frontSusp = null, rearSusp = null, frontSpring = null, rearSpring = null)
  }

  fun setTruckSteeringAngle(angle: Float) {
    val clamped = angle.coerceIn(-1f, 1f)
    _uiState.update { it.copy(truckSteeringAngle = clamped) }
    val item = _uiState.value.activeTruckItem ?: return
    truckAssemblyJob?.cancel()
    truckAssemblyJob =
      viewModelScope.launch {
        previewTruckInternal(item, onNavigateRoute = null)
      }
  }

  fun setTruckPaintOptions(
    paintIndex: Int = _uiState.value.selectedPaintIndex,
    applyTint: Boolean = _uiState.value.applyTruckPaintTint,
    opaAsPaintMask: Boolean = _uiState.value.opaAsPaintMask,
  ) {
    val item = _uiState.value.activeTruckItem ?: return
    truckAssemblyJob?.cancel()
    truckAssemblyJob =
      viewModelScope.launch {
        _uiState.update {
          it.copy(
            selectedPaintIndex = paintIndex,
            applyTruckPaintTint = applyTint,
            opaAsPaintMask = opaAsPaintMask,
          )
        }
        previewTruckInternal(item, onNavigateRoute = null)
      }
  }

  private suspend fun previewTruckInternal(item: EvoAssetItem, onNavigateRoute: ((String) -> Unit)?) {
    runCatching {
      val st = _uiState.value
      val assembly =
        repository.loadTruckAssembly(
          truckItem = item,
          catalog = st.catalog,
          paintIndex = st.selectedPaintIndex,
          applyPaintTint = st.applyTruckPaintTint,
          opaAsPaintMask = st.opaAsPaintMask,
          detailLevel = st.truckDetailLevel,
          frontSuspOverride = st.frontSuspOverride,
          rearSuspOverride = st.rearSuspOverride,
          frontSpringOverride = st.frontSpringOverride,
          rearSpringOverride = st.rearSpringOverride,
          steeringAngle = st.truckSteeringAngle,
          partsCatalog = st.activePartsCatalog,
          equippedPartIds = st.equippedTruckPartIds,
        )
      val text = repository.readAssetText(item.source)
      val physicsProfile = TruckPhysicsProfile.fromSpec(assembly.spec, assembly)
      _uiState.update { cur ->
        val sameTruck = cur.activeTruckItem?.id == item.id
        val stageModel = assembly.unrestrictedModel
        val preservedHidden =
          if (sameTruck) {
            cur.hiddenModelPartIndices.filter { it in stageModel.subMeshes.indices }.toSet()
          } else {
            emptySet()
          }
        cur.copy(
          activeTruckItem = item,
          truckAssembly = assembly,
          drivePhysicsProfile = physicsProfile,
          activeModelItem = item,
          activeModel = stageModel,
          stageTexture = assembly.primaryTexture,
          stageSubMeshTextures = assembly.texturesByName,
          hiddenModelPartIndices = preservedHidden,
          activeTextItem = item,
          activeTextContent = text,
          activeTruckSpec = assembly.spec,
        )
      }
      onNavigateRoute?.invoke(EvoRoute.TRUCKS)
    }.onFailure { err ->
      _uiState.update {
        it.copy(errorMessage = err.localizedMessage ?: "Failed to load truck ${item.name}")
      }
    }
  }

  fun updateRawDecoding(
    width: Int? = _uiState.value.rawWidthOverride,
    height: Int? = _uiState.value.rawHeightOverride,
    format: RawPixelFormat? = _uiState.value.rawFormatOverride,
    paletteItem: EvoAssetItem? = _uiState.value.selectedActPaletteItem,
    applyOpa: Boolean = _uiState.value.applyOpaInWorkbench,
  ) {
    val item = _uiState.value.activeTextureItem ?: return
    viewModelScope.launch {
      runCatching {
        val decoded =
          repository.decodeTextureAuto(
            item = item,
            catalog = _uiState.value.catalog,
            overrideWidth = width,
            overrideHeight = height,
            overrideFormat = format,
            overridePaletteItem = paletteItem,
            applyOpa = applyOpa,
          )
        _uiState.update {
          it.copy(
            decodedTexture = decoded,
            rawWidthOverride = width,
            rawHeightOverride = height,
            rawFormatOverride = format,
            selectedActPaletteItem = paletteItem,
            applyOpaInWorkbench = applyOpa,
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(errorMessage = err.localizedMessage ?: "Failed to decode texture ${item.name}")
        }
      }
    }
  }

  fun toggleApplyOpaInWorkbench() {
    updateRawDecoding(applyOpa = !_uiState.value.applyOpaInWorkbench)
  }

  fun toggleCrispPixelFilter() {
    _uiState.update { it.copy(crispPixelFilter = !it.crispPixelFilter) }
  }

  fun updateRawPcmConfig(sampleRate: Int, channels: Int, bitsPerSample: Int) {
    val item = _uiState.value.activeAudioItem ?: return
    viewModelScope.launch {
      runCatching {
        audioPlayer.stop()
        val decoded = repository.decodeAudio(item, sampleRate, channels, bitsPerSample)
        _uiState.update {
          it.copy(
            rawPcmSampleRate = sampleRate,
            rawPcmChannels = channels,
            rawPcmBits = bitsPerSample,
            decodedAudio = decoded,
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(errorMessage = err.localizedMessage ?: "Failed to decode audio ${item.name}")
        }
      }
    }
  }

  fun togglePlayAudio() {
    val audio = _uiState.value.decodedAudio ?: return
    if (audioPlaybackState.value.isPlaying) {
      audioPlayer.stop()
    } else {
      audioPlayer.play(audio)
    }
  }

  fun toggleLoopAudio() {
    audioPlayer.setLooping(!audioPlaybackState.value.isLooping)
  }

  private suspend fun preloadInitialItems(items: List<EvoAssetItem>) {
    items.firstOrNull { it.type == EvoAssetType.MODEL_3D }?.let { modelItem ->
      runCatching {
        val (model, texMap) = repository.loadModel3DWithTextures(modelItem, items)
        val text =
          if (modelItem.extension == "bin") model.rawSummary else repository.readAssetText(modelItem.source)
        _uiState.update {
          it.copy(
            activeModelItem = modelItem,
            activeModel = model,
            stageTexture = texMap.values.firstOrNull(),
            stageSubMeshTextures = texMap,
            activeTextItem = modelItem,
            activeTextContent = text,
          )
        }
      }
    }
    val initialTrackItem =
      items.firstOrNull { it.type == EvoAssetType.TRACK_DEF && it.extension.equals("sit", ignoreCase = true) }
        ?: items.firstOrNull { it.type == EvoAssetType.TRACK_DEF }
    if (initialTrackItem != null) {
      runCatching {
        val st = _uiState.value
        val (rawTrack, tex) =
          repository.loadTrackData(initialTrackItem, items, detailTileTexSize = st.terrainDetailTexSize)
        val propAssets =
          runCatching { repository.loadTrackPropAssets(rawTrack, initialTrackItem, items) }
            .getOrDefault(com.example.model.TrackPropAssets())
        val track = rawTrack.copy(loadedPropModelCount = propAssets.modelsByName.size)
        val distantBmp =
          withContext(Dispatchers.Default) {
            DistantTerrainTextureBuilder.buildMergedBitmap(
              track = track,
              atlasTexture = tex,
              requestedSize = st.terrainDistantTexSize,
              applyShadows = st.showTerrainShadows,
            )
          }
        val distantVer = ++distantVersionCounter
        val initialDrive =
          TruckDrivePhysics.initialStateForTrack(
            track = track,
            surfaceMode = _uiState.value.terrainSurfaceMode,
            weather = _uiState.value.weather,
          )
        val detailTex =
          runCatching { repository.loadTerrainDetailTexture(items, initialTrackItem) }.getOrNull()
        skidMarkTracker.reset()
        _uiState.update {
          it.copy(
            activeTrackItem = initialTrackItem,
            activeTrack = track,
            activeTrackTexture = tex,
            activeTerrainDetailTexture = detailTex,
            activeTrackDistantBitmap = distantBmp,
            activeTrackDistantVersion = distantVer,
            activeTrackPropAssets = propAssets,
            terrainCenterX = initialDrive.tileX,
            terrainCenterZ = initialDrive.tileZ,
            driveState = initialDrive.copy(lowRange = it.driveState.lowRange),
            skidMarksVersion = skidMarkTracker.version,
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(errorMessage = err.localizedMessage ?: "Failed to preload track ${initialTrackItem.name}")
        }
      }
      refreshAtmosphereSkyAndAudio(announce = false)
    }
    items.firstOrNull { it.type == EvoAssetType.TRUCK_DEF }?.let { trkItem ->
      runCatching {
        val st = _uiState.value
        val assembly =
          repository.loadTruckAssembly(
            truckItem = trkItem,
            catalog = items,
            paintIndex = st.selectedPaintIndex,
            applyPaintTint = st.applyTruckPaintTint,
            opaAsPaintMask = st.opaAsPaintMask,
            detailLevel = st.truckDetailLevel,
            partsCatalog = st.activePartsCatalog,
            equippedPartIds = st.equippedTruckPartIds,
          )
        val physicsProfile = TruckPhysicsProfile.fromSpec(assembly.spec, assembly)
        _uiState.update {
          it.copy(
            activeTruckItem = trkItem,
            truckAssembly = assembly,
            drivePhysicsProfile = physicsProfile,
            activeTruckSpec = assembly.spec,
          )
        }
      }
    }
    items.firstOrNull {
      (it.type == EvoAssetType.TEXTURE_RAW || it.type == EvoAssetType.TEXTURE_IMAGE) &&
        !isTrackTerrainRawAsset(it, items)
    }?.let { texItem ->
      runCatching {
        val decoded = repository.decodeTextureAuto(texItem, items)
        _uiState.update {
          it.copy(
            activeTextureItem = texItem,
            decodedTexture = decoded,
            rawWidthOverride = decoded?.width,
            rawHeightOverride = decoded?.height,
          )
        }
      }
    }
    items.firstOrNull { it.type == EvoAssetType.AUDIO_WAV || it.type == EvoAssetType.AUDIO_PCM }?.let { audioItem ->
      runCatching {
        val decoded = repository.decodeAudio(audioItem)
        _uiState.update {
          it.copy(
            activeAudioItem = audioItem,
            decodedAudio = decoded,
          )
        }
      }
    }
  }

  private suspend fun refreshPartsCatalogs(items: List<EvoAssetItem>, announceIfFound: Boolean) {
    val catalogs = runCatching { repository.loadPartsCatalogs(items) }.getOrDefault(emptyList())
    _uiState.update { st ->
      val activeIdx = st.activePartsCatalogIndex.coerceIn(0, (catalogs.size - 1).coerceAtLeast(0))
      val activeCat = catalogs.getOrNull(activeIdx)
      val firstId =
        st.selectedPartId?.takeIf { sel -> activeCat?.parts?.any { it.id == sel } == true }
          ?: activeCat?.parts?.firstOrNull()?.id
      val foundMsg =
        if (announceIfFound && activeCat != null && activeCat.parts.isNotEmpty()) {
          "Parsed ${activeCat.sourceFileName}: ${activeCat.parts.size} addon parts"
        } else {
          st.statusBanner
        }
      st.copy(
        partsCatalogs = catalogs,
        activePartsCatalogIndex = activeIdx,
        selectedPartId = firstId,
        statusBanner = foundMsg,
      )
    }
    val activeTruck = _uiState.value.activeTruckItem
    if (activeTruck != null) {
      previewTruckInternal(activeTruck, onNavigateRoute = null)
    }
  }

  fun selectPartsCatalog(index: Int) {
    _uiState.update { st ->
      val safeIdx = index.coerceIn(0, (st.partsCatalogs.size - 1).coerceAtLeast(0))
      val cat = st.partsCatalogs.getOrNull(safeIdx)
      st.copy(
        activePartsCatalogIndex = safeIdx,
        selectedPartId = cat?.parts?.firstOrNull()?.id,
        simulatedInstalledPartIds = emptySet(),
        equippedTruckPartIds = null,
      )
    }
    val activeTruck = _uiState.value.activeTruckItem
    if (activeTruck != null) {
      truckAssemblyJob?.cancel()
      truckAssemblyJob = viewModelScope.launch { previewTruckInternal(activeTruck, onNavigateRoute = null) }
    }
  }

  fun selectPartNode(partId: String?) {
    _uiState.update { it.copy(selectedPartId = partId) }
  }

  fun toggleSimulatedInstalledPart(partId: String) {
    _uiState.update { st ->
      val next = st.simulatedInstalledPartIds.toMutableSet()
      val existing = next.firstOrNull { it.equals(partId, ignoreCase = true) }
      if (existing != null) {
        next.remove(existing)
      } else {
        next.add(partId)
      }
      st.copy(simulatedInstalledPartIds = next)
    }
  }

  fun resetSimulatedParts() {
    _uiState.update { it.copy(simulatedInstalledPartIds = emptySet()) }
  }

  fun loadActiveTruckStockPartsIntoSim() {
    _uiState.update { st ->
      val stock = st.activeTruckSpec?.stockParts.orEmpty()
      val activeCat = st.activePartsCatalog
      val matched =
        if (activeCat == null) {
          stock.toSet()
        } else {
          stock.mapNotNull { s ->
            activeCat.parts.firstOrNull { it.id.equals(s, ignoreCase = true) }?.id ?: s
          }.toSet()
        }
      st.copy(
        simulatedInstalledPartIds = matched,
        statusBanner =
          if (matched.isNotEmpty()) {
            "Loaded ${matched.size} stock part(s) from ${st.activeTruckSpec?.name ?: "truck"}"
          } else {
            "Active truck has no stock parts listed"
          },
      )
    }
  }

  fun openPartsSourceFile(catalog: com.example.model.EvoPartsCatalog, onNavigateRoute: ((String) -> Unit)? = null) {
    val item =
      _uiState.value.catalog.firstOrNull {
        it.relativePath.equals(catalog.sourcePath, ignoreCase = true) ||
          it.name.equals(catalog.sourceFileName, ignoreCase = true)
      } ?: return
    openAsset(item, onNavigateRoute)
  }

  fun setTimeOfDay(timeOfDay: TimeOfDay) {
    _uiState.update {
      it.copy(
        timeOfDay = timeOfDay,
        statusBanner = "Time of day: ${timeOfDay.label}",
      )
    }
    refreshAtmosphereSkyAndAudio(announce = false)
  }

  fun setWeather(weather: WeatherType) {
    val isRain = weather == WeatherType.RAIN
    if (!isRain) {
      ambientRainPlayer.stop()
    }
    _uiState.update {
      it.copy(
        weather = weather,
        isAmbientRainPlaying = isRain,
        statusBanner = "Weather: ${weather.label}",
      )
    }
    refreshAtmosphereSkyAndAudio(announce = false)
  }

  fun setRainDropCount(count: Int) {
    val clamped =
      count.coerceIn(
        TerrainGraphicsSettings.RAIN_COUNT_MIN,
        TerrainGraphicsSettings.RAIN_COUNT_MAX,
      )
    _uiState.update { it.copy(rainDropCount = clamped) }
  }

  fun setSnowFlakeCount(count: Int) {
    val clamped =
      count.coerceIn(
        TerrainGraphicsSettings.SNOW_COUNT_MIN,
        TerrainGraphicsSettings.SNOW_COUNT_MAX,
      )
    _uiState.update { it.copy(snowFlakeCount = clamped) }
  }

  fun setSkyboxProjection(projection: SkyboxProjection) {
    _uiState.update { it.copy(skyboxProjection = projection) }
  }

  private fun refreshAtmosphereSkyAndAudio(announce: Boolean) {
    atmosphereJob?.cancel()
    atmosphereJob =
      viewModelScope.launch {
        val st = _uiState.value
        val skyTex =
          runCatching {
            repository.loadSkyTextureForAtmosphere(
              catalog = st.catalog,
              track = st.activeTrack,
              timeOfDay = st.timeOfDay,
              weather = st.weather,
            )
          }.getOrElse {
            WeatherAssetsHelper.createProceduralSkyTexture(
              timeOfDay = st.timeOfDay,
              weather = st.weather,
              displayName = st.weather.skyTextureOverride ?: st.timeOfDay.skyTextureName,
            )
          }
        val sprites =
          st.weatherSpriteTextures
            ?: runCatching { repository.loadWeatherSpriteTextures(st.catalog) }.getOrElse {
              WeatherSpriteTextures(
                rainDropTex = WeatherAssetsHelper.createProceduralRainDropTexture(),
                rainSplashGroundTex = WeatherAssetsHelper.createProceduralRainGroundSplashTexture(),
                rainSplashWaterTex = WeatherAssetsHelper.createProceduralRainWaterSplashTexture(),
                snowFlakeTex = WeatherAssetsHelper.createProceduralSnowFlakeTexture(),
              )
            }
        runCatching {
          if (st.weather == WeatherType.RAIN) {
            val rainAudio = repository.loadRainAmbientAudio(st.catalog)
            if (rainAudio != null) {
              ambientRainPlayer.setLooping(true)
              ambientRainPlayer.play(rainAudio)
            }
          } else {
            ambientRainPlayer.stop()
          }
        }
        _uiState.update { cur ->
          cur.copy(
            activeSkyboxTexture = skyTex,
            weatherSpriteTextures = sprites,
            isAmbientRainPlaying = cur.weather == WeatherType.RAIN,
            statusBanner =
              if (announce) {
                "${cur.timeOfDay.label} • ${cur.weather.label} (${skyTex.name})"
              } else {
                cur.statusBanner
              },
          )
        }
      }
  }

  override fun onCleared() {
    super.onCleared()
    audioPlayer.release()
    ambientRainPlayer.release()
  }
}

object EvoRoute {
  const val LIBRARY = "library"
  const val TRUCKS = "trucks"
  const val TRACKS = "tracks"
  const val DRIVE = "drive"
  const val VIEWPORT = "viewport"
  const val PARTS = "parts"
  const val TEXTURES = "textures"
  const val AUDIO = "audio"
  const val INSPECTOR = "inspector"
}

/**
 * Identifies track heightmap `.RAW` files (e.g. `DATA/ZONA.RAW`)
 * so terrain altitude data is excluded from the Texture Viewer.
 */
fun isTrackTerrainRawAsset(item: EvoAssetItem, catalog: List<EvoAssetItem>): Boolean {
  if (item.type != EvoAssetType.TEXTURE_RAW) return false
  val normalized = item.relativePath.replace('\\', '/').lowercase()
  if (normalized.contains("/data/") || normalized.startsWith("data/")) return true
  val stem = item.name.substringBeforeLast('.').lowercase()
  if (stem.endsWith("_height") || stem.endsWith("heightmap")) return true
  return catalog.any {
    it.type == EvoAssetType.TRACK_DEF &&
      it.name.substringBeforeLast('.').equals(stem, ignoreCase = true)
  }
}
