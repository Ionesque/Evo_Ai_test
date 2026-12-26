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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import com.example.ui.screens.TextureScreen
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
    NavDestinationItem(EvoRoute.VIEWPORT, R.string.nav_viewport, Icons.Default.ViewInAr),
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
          NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
          ) {
            Destinations.forEach { dest ->
              val label = stringResource(dest.labelRes)
              NavigationBarItem(
                selected = currentRoute == dest.route,
                onClick = { navigateToTab(dest.route) },
                icon = { Icon(dest.icon, contentDescription = label) },
                label = {
                  Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                },
                modifier = Modifier.testTag("nav_${dest.route}"),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useRail) {
          NavigationRail(
            containerColor = MaterialTheme.colorScheme.surface,
          ) {
            Destinations.forEach { dest ->
              val label = stringResource(dest.labelRes)
              NavigationRailItem(
                selected = currentRoute == dest.route,
                onClick = { navigateToTab(dest.route) },
                icon = { Icon(dest.icon, contentDescription = label) },
                label = { Text(label, maxLines = 1) },
                modifier = Modifier.testTag("nav_${dest.route}"),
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
                onLoadDemo = { viewModel.loadHeritageDemo() },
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
                onToggleWireframe = { viewModel.toggleWireframe() },
                onOpenFullStage = { navigateToTab(EvoRoute.VIEWPORT) },
                onOpenSource = { navigateToTab(EvoRoute.INSPECTOR) },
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
        }
      }
    }
  }
}
