package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.EvoRoute
import com.example.ui.EvoStudioViewModel
import com.example.ui.screens.AudioScreen
import com.example.ui.screens.InspectorScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.PartsScreen
import com.example.ui.screens.TestDriveScreen
import com.example.ui.screens.TextureScreen
import com.example.ui.screens.TrackLoadingOverlay
import com.example.ui.screens.TrackScreen
import com.example.ui.screens.TruckPreviewScreen
import com.example.ui.screens.ViewportScreen
import com.example.ui.theme.Evo4x4Theme

class MainActivity : ComponentActivity() {
  private val studioViewModel: EvoStudioViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleIncomingIntent(intent)
    setContent {
      Evo4x4Theme {
        Evo4x4StudioApp(viewModel = studioViewModel)
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent == null) return
    val uris = mutableListOf<Uri>()
    when (intent.action) {
      Intent.ACTION_VIEW -> intent.data?.let { uris += it }
      Intent.ACTION_SEND -> {
        val streamUri =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
          } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
          }
        streamUri?.let { uris += it }
      }
      Intent.ACTION_SEND_MULTIPLE -> {
        val list =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
          } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
          }
        list?.let { uris += it }
      }
    }
    if (uris.isNotEmpty()) {
      studioViewModel.importFiles(uris)
    }
  }
}

private data class NavDestinationItem(
  val route: String,
  val labelRes: Int,
  val icon: ImageVector,
)

private val Destinations =
  listOf(
    NavDestinationItem(EvoRoute.LIBRARY, R.string.nav_library, Icons.Default.FolderOpen),
    NavDestinationItem(EvoRoute.TRUCKS, R.string.nav_trucks, Icons.Default.DirectionsCar),
    NavDestinationItem(EvoRoute.TRACKS, R.string.nav_tracks, Icons.Default.Terrain),
    NavDestinationItem(EvoRoute.DRIVE, R.string.nav_drive, Icons.Default.Speed),
    NavDestinationItem(EvoRoute.VIEWPORT, R.string.nav_viewport, Icons.Default.ViewInAr),
    NavDestinationItem(EvoRoute.PARTS, R.string.nav_parts, Icons.Default.Extension),
    NavDestinationItem(EvoRoute.TEXTURES, R.string.nav_textures, Icons.Default.Image),
    NavDestinationItem(EvoRoute.AUDIO, R.string.nav_audio, Icons.Default.AudioFile),
    NavDestinationItem(EvoRoute.INSPECTOR, R.string.nav_inspector, Icons.Default.Code),
  )

@Composable
fun Evo4x4StudioApp(
  viewModel: EvoStudioViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val audioState by viewModel.audioPlaybackState.collectAsStateWithLifecycle()
  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: EvoRoute.LIBRARY
  val snackbarHostState = remember { SnackbarHostState() }

  val folderLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
      uri?.let { viewModel.importFolderTree(it) }
    }

  val filesLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
      if (uris.isNotEmpty()) {
        viewModel.importFiles(uris)
      }
    }

  val extractZipLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
      uri?.let { viewModel.extractSelectedToZip(it) }
    }

  val extractFolderLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
      uri?.let { viewModel.extractSelectedToFolder(it) }
    }

  val exportSingleLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
      uri?.let { viewModel.exportActiveTextFile(it) }
    }

  LaunchedEffect(uiState.statusBanner, uiState.errorMessage) {
    val msg = uiState.errorMessage ?: uiState.statusBanner
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearBanner()
    }
  }

  fun navigateToTab(route: String) {
    if (uiState.isTrackLoading) return
    if (route != EvoRoute.LIBRARY && !uiState.hasHomeFolder) return
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) {
        saveState = true
      }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 600.dp

    Scaffold(
      containerColor = MaterialTheme.colorScheme.background,
      contentWindowInsets = WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      bottomBar = {
        if (!useRail) {
          ScrollableEvoBottomBar(
            destinations = Destinations,
            currentRoute = currentRoute,
            hasHomeFolder = uiState.hasHomeFolder,
            enabled = !uiState.isTrackLoading,
            onSelectRoute = { navigateToTab(it) },
          )
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useRail) {
          NavigationRail(
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.verticalScroll(rememberScrollState()),
          ) {
            Destinations.forEach { dest ->
              val label = stringResource(dest.labelRes)
              val itemEnabled = !uiState.isTrackLoading && (dest.route == EvoRoute.LIBRARY || uiState.hasHomeFolder)
              NavigationRailItem(
                selected = currentRoute == dest.route,
                enabled = itemEnabled,
                onClick = { navigateToTab(dest.route) },
                icon = { Icon(dest.icon, contentDescription = label) },
                label = { Text(label, maxLines = 1) },
                modifier =
                  Modifier
                    .alpha(if (itemEnabled) 1f else 0.38f)
                    .testTag("nav_${dest.route}"),
              )
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
          NavHost(
            navController = navController,
            startDestination = EvoRoute.LIBRARY,
          ) {
            composable(EvoRoute.LIBRARY) {
              LibraryScreen(
                uiState = uiState,
                onOpenFolder = { folderLauncher.launch(null) },
                onImportFiles = { filesLauncher.launch(arrayOf("*/*")) },
                onSelectCategory = { viewModel.setCategory(it) },
                onSearchChange = { viewModel.setSearchQuery(it) },
                onOpenAsset = { item ->
                  viewModel.openAsset(item) { destRoute ->
                    navigateToTab(destRoute)
                  }
                },
                onInspectPod = { pod -> viewModel.inspectPodArchive(pod) },
                onDismissPodDetail = { viewModel.dismissPodDetail() },
                onBrowsePodEntries = { pod -> viewModel.filterByPod(pod) },
                onClearPodFilter = { viewModel.clearPodFilter() },
                onToggleSelectionMode = { viewModel.toggleSelectionMode() },
                onToggleAssetSelection = { item -> viewModel.toggleAssetSelection(item) },
                onSelectAllVisible = { visible -> viewModel.selectAllVisible(visible) },
                onSelectAllInPod = { pod -> viewModel.selectAllInPod(pod) },
                onClearSelection = { viewModel.clearSelection() },
                onExtractToZip = { extractZipLauncher.launch("evo_pod_extract.zip") },
                onExtractToFolder = { extractFolderLauncher.launch(null) },
              )
            }

            composable(EvoRoute.TRUCKS) {
              TruckPreviewScreen(
                uiState = uiState,
                onImportTrkOrPod = { filesLauncher.launch(arrayOf("*/*")) },
                onSelectTruck = { trkItem -> viewModel.previewTruck(trkItem) },
                onSelectDetailLevel = { level -> viewModel.setTruckDetailLevel(level) },
                onSelectFrontSusp = { type -> viewModel.setTruckSuspensionOptions(frontSusp = type) },
                onSelectRearSusp = { type -> viewModel.setTruckSuspensionOptions(rearSusp = type) },
                onSelectFrontSpring = { spring -> viewModel.setTruckSuspensionOptions(frontSpring = spring) },
                onSelectRearSpring = { spring -> viewModel.setTruckSuspensionOptions(rearSpring = spring) },
                onResetSuspensionToSpec = { viewModel.resetTruckSuspensionToSpec() },
                onSelectPaintIndex = { idx -> viewModel.setTruckPaintOptions(paintIndex = idx, applyTint = true) },
                onTogglePaintTint = { viewModel.setTruckPaintOptions(applyTint = !uiState.applyTruckPaintTint) },
                onToggleOpaPaintMask = { viewModel.setTruckPaintOptions(opaAsPaintMask = !uiState.opaAsPaintMask) },
                onChangeSteeringAngle = { angle -> viewModel.setTruckSteeringAngle(angle) },
                onResetSteeringAngle = { viewModel.setTruckSteeringAngle(0f) },
                onToggleEquippedPart = { partId -> viewModel.toggleTruckEquippedPart(partId) },
                onResetEquippedParts = { viewModel.resetTruckEquippedParts() },
                onToggleWireframe = { viewModel.toggleWireframe() },
                onToggleHeadlights = { viewModel.toggleTruckPreviewHeadlights() },
                onToggleBrakePreview = { viewModel.toggleTruckPreviewBrake() },
                onOpenFullStage = { navigateToTab(EvoRoute.VIEWPORT) },
                onOpenSource = { navigateToTab(EvoRoute.INSPECTOR) },
              )
            }

            composable(EvoRoute.TRACKS) {
              TrackScreen(
                uiState = uiState,
                onImportFiles = { filesLauncher.launch(arrayOf("*/*")) },
                onSelectTrack = { item -> viewModel.openAsset(item) },
                onToggleWireframe = { viewModel.toggleTrackWireframe() },
                onToggleGrid = { viewModel.toggleTrackGrid() },
                onMoveTerrain = { dx, dz -> viewModel.moveTerrainCenter(dx, dz) },
                onJumpTerrainToStart = { viewModel.jumpTerrainToStart() },
                onChangeTerrainRadius = { radius -> viewModel.setTerrainRenderRadius(radius) },
                onChangeDistantRadius = { radius -> viewModel.setTerrainDistantRadius(radius) },
                onChangeDetailTexSize = { px -> viewModel.setTerrainDetailTexSize(px) },
                onChangeDistantTexSize = { px -> viewModel.setTerrainDistantTexSize(px) },
                onToggleCameraCulling = { viewModel.toggleTerrainCameraCulling() },
                onTerrainCullStats = { stats -> viewModel.updateTerrainCullStats(stats) },
                onResetGraphicsDefaults = { viewModel.resetTerrainGraphicsSettings() },
                onToggleTerrainShadows = { viewModel.toggleTerrainShadows() },
                onToggleTrackProps = { viewModel.toggleTrackProps() },
                onToggleTrackWaypoints = { viewModel.toggleTrackWaypoints() },
                onToggleCollisionBoxes = { viewModel.toggleCollisionBoxes() },
                onToggleFreeCamera = { viewModel.toggleFreeCamera() },
                onStepFreeCamera = { mx, my, lx, ly, elev, dt ->
                  viewModel.stepFreeCamera(mx, my, lx, ly, elev, dt)
                },
                onChangeSurfaceMode = { mode -> viewModel.setTerrainSurfaceMode(mode) },
                onChangeSkyboxProjection = { proj -> viewModel.setSkyboxProjection(proj) },
                onChangeTimeOfDay = { tod -> viewModel.setTimeOfDay(tod) },
                onChangeWeather = { w -> viewModel.setWeather(w) },
                onChangeRainDropCount = { cnt -> viewModel.setRainDropCount(cnt) },
                onChangeSnowFlakeCount = { cnt -> viewModel.setSnowFlakeCount(cnt) },
                onOpenSource = { navigateToTab(EvoRoute.INSPECTOR) },
              )
            }

            composable(EvoRoute.DRIVE) {
              TestDriveScreen(
                uiState = uiState,
                onImportFiles = { filesLauncher.launch(arrayOf("*/*")) },
                onSelectTruck = { item -> viewModel.selectTruckForDrive(item) },
                onSelectTrack = { item -> viewModel.selectTrackForDrive(item) },
                onStepDrive = { throttle, brakeRev, steer, dt ->
                  viewModel.stepTestDrive(throttle, brakeRev, steer, dt)
                },
                onResetDrive = { viewModel.resetTestDrive() },
                onToggleLowRange = { viewModel.toggleDriveLowRange() },
                onToggleHeadlights = { viewModel.toggleDriveHeadlights() },
                onToggleChaseCamera = { viewModel.toggleDriveChaseCamera() },
                onToggleUnits = { viewModel.toggleDriveUnits() },
                onToggleCollisionBoxes = { viewModel.toggleCollisionBoxes() },
                onChangeTerrainRadius = { radius -> viewModel.setTerrainRenderRadius(radius) },
                onChangeDistantRadius = { radius -> viewModel.setTerrainDistantRadius(radius) },
                onChangeDetailTexSize = { px -> viewModel.setTerrainDetailTexSize(px) },
                onChangeDistantTexSize = { px -> viewModel.setTerrainDistantTexSize(px) },
                onChangeSurfaceMode = { mode -> viewModel.setTerrainSurfaceMode(mode) },
                onChangeSkyboxProjection = { proj -> viewModel.setSkyboxProjection(proj) },
                onChangeTimeOfDay = { tod -> viewModel.setTimeOfDay(tod) },
                onChangeWeather = { w -> viewModel.setWeather(w) },
                onChangeRainDropCount = { cnt -> viewModel.setRainDropCount(cnt) },
                onChangeSnowFlakeCount = { cnt -> viewModel.setSnowFlakeCount(cnt) },
                onToggleCameraCulling = { viewModel.toggleTerrainCameraCulling() },
                onResetGraphicsDefaults = { viewModel.resetTerrainGraphicsSettings() },
                skidMarks = viewModel.skidMarkTracker,
              )
            }

            composable(EvoRoute.VIEWPORT) {
              ViewportScreen(
                uiState = uiState,
                onSelectAsset = { item -> viewModel.openAsset(item) },
                onTogglePartVisibility = { idx -> viewModel.toggleModelPartVisibility(idx) },
                onSetAllPartsVisible = { visible -> viewModel.setAllModelPartsVisible(visible) },
                onToggleWireframe = { viewModel.toggleWireframe() },
                onToggleAutoRotate = { viewModel.toggleAutoRotate() },
                onToggleGrid = { viewModel.toggleGrid() },
                onClearStageTexture = { viewModel.applyTextureToStage(null) },
                onOpenSource = { navigateToTab(EvoRoute.INSPECTOR) },
              )
            }

            composable(EvoRoute.PARTS) {
              PartsScreen(
                uiState = uiState,
                onOpenFolder = { folderLauncher.launch(null) },
                onImportFiles = { filesLauncher.launch(arrayOf("*/*")) },
                onSelectCatalog = { idx -> viewModel.selectPartsCatalog(idx) },
                onSelectPart = { id -> viewModel.selectPartNode(id) },
                onToggleInstalled = { id -> viewModel.toggleSimulatedInstalledPart(id) },
                onResetSim = { viewModel.resetSimulatedParts() },
                onLoadTruckStock = { viewModel.loadActiveTruckStockPartsIntoSim() },
                onOpenSourceFile = { cat ->
                  viewModel.openPartsSourceFile(cat) { dest -> navigateToTab(dest) }
                },
              )
            }

            composable(EvoRoute.TEXTURES) {
              TextureScreen(
                uiState = uiState,
                onSelectTextureAsset = { item -> viewModel.openAsset(item) },
                onChangeRawConfig = { w, h, fmt, pal ->
                  viewModel.updateRawDecoding(w, h, fmt, pal)
                },
                onToggleApplyOpa = { viewModel.toggleApplyOpaInWorkbench() },
                onToggleCrispPixels = { viewModel.toggleCrispPixelFilter() },
                onApplyToStage = { tex ->
                  viewModel.applyTextureToStage(tex)
                  navigateToTab(EvoRoute.VIEWPORT)
                },
              )
            }

            composable(EvoRoute.AUDIO) {
              AudioScreen(
                uiState = uiState,
                playbackState = audioState,
                onSelectAudioAsset = { item -> viewModel.openAsset(item) },
                onTogglePlay = { viewModel.togglePlayAudio() },
                onToggleLoop = { viewModel.toggleLoopAudio() },
                onChangeRawPcm = { rate, ch, bits ->
                  viewModel.updateRawPcmConfig(rate, ch, bits)
                },
              )
            }

            composable(EvoRoute.INSPECTOR) {
              InspectorScreen(
                uiState = uiState,
                onSelectTextAsset = { item -> viewModel.openAsset(item) },
                onExportActiveFile = { item -> exportSingleLauncher.launch(item.name) },
              )
            }
          }

          TrackLoadingOverlay(
            visible = uiState.isTrackLoading,
            trackName = uiState.trackLoadingName,
            progress = uiState.trackLoadingProgress,
            stage = uiState.trackLoadingStage,
          )
        }
      }
    }
  }
}

@Composable
private fun ScrollableEvoBottomBar(
  destinations: List<NavDestinationItem>,
  currentRoute: String,
  hasHomeFolder: Boolean,
  enabled: Boolean,
  onSelectRoute: (String) -> Unit,
) {
  Surface(
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 3.dp,
    modifier = Modifier.fillMaxWidth().testTag("scrollable_bottom_nav"),
  ) {
    val scrollState = rememberScrollState()
    BoxWithConstraints(
      modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
    ) {
      val minItemWidth = 68.dp
      val needsScroll = maxWidth < minItemWidth * destinations.size
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .then(if (needsScroll) Modifier.horizontalScroll(scrollState) else Modifier)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = if (needsScroll) Arrangement.spacedBy(2.dp) else Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        destinations.forEach { dest ->
          val selected = currentRoute == dest.route
          val itemEnabled = enabled && (dest.route == EvoRoute.LIBRARY || hasHomeFolder)
          val label = stringResource(dest.labelRes)
          Column(
            modifier =
              Modifier
                .then(
                  if (needsScroll) Modifier.widthIn(min = minItemWidth) else Modifier.weight(1f),
                )
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(12.dp))
                .alpha(if (itemEnabled) 1f else 0.38f)
                .clickable(enabled = itemEnabled) { onSelectRoute(dest.route) }
                .padding(vertical = 4.dp, horizontal = 4.dp)
                .testTag("nav_${dest.route}"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Box(
              modifier =
                Modifier
                  .width(48.dp)
                  .height(28.dp)
                  .clip(RoundedCornerShape(14.dp))
                  .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else androidx.compose.ui.graphics.Color.Transparent,
                  ),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = dest.icon,
                contentDescription = label,
                tint =
                  when {
                    !itemEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    selected -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                  },
                modifier = Modifier.size(22.dp),
              )
            }
            Spacer(Modifier.height(2.dp))
            Text(
              text = label,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
              color =
                when {
                  !itemEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                  selected -> MaterialTheme.colorScheme.onSurface
                  else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}
