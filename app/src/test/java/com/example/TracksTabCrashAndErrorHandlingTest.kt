package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.EvoContentRepository
import com.example.model.AssetSource
import com.example.model.DecodedTexture
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.EvoTrackData
import com.example.model.MountedPodInfo
import com.example.model.TimeOfDay
import com.example.model.TrackTerrainData
import com.example.model.WeatherType
import com.example.parser.UncompressedImageDecoder
import com.example.ui.EvoStudioUiState
import com.example.ui.EvoStudioViewModel
import com.example.ui.screens.TrackScreen
import com.example.ui.theme.Evo4x4Theme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TracksTabCrashAndErrorHandlingTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun `launch without home folder shows Build 5 Beta Demo notice and disables all other options`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = EvoStudioViewModel(app)
    ShadowLooper.idleMainLooper()

    assertFalse("Expected hasHomeFolder = false on fresh launch", vm.uiState.value.hasHomeFolder)
    assertTrue("Expected empty catalog without Heritage Demo", vm.uiState.value.catalog.isEmpty())
    assertNull("Expected null activeTrack when no files are loaded", vm.uiState.value.activeTrack)

    composeTestRule.setContent {
      Evo4x4Theme {
        Evo4x4StudioApp(viewModel = vm)
      }
    }
    composeTestRule.waitForIdle()

    // Home Folder selection and Archive tab remain enabled; compatibility notice is shown
    composeTestRule.onNodeWithTag("open_folder_button").assertIsEnabled()
    composeTestRule.onNodeWithTag("nav_library").assertIsEnabled()
    composeTestRule.onNodeWithTag("build5_compat_badge").assertIsDisplayed()

    // All other controls and tabs are disabled until a home folder is selected
    composeTestRule.onNodeWithTag("import_files_button").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("access_help_button").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("asset_search_input").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("toggle_select_mode_chip").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_tracks").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_trucks").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_drive").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_viewport").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_parts").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_textures").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_audio").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("nav_inspector").assertIsNotEnabled()

    // Scroll to verify empty library card copy is shown below controls
    composeTestRule.onNodeWithTag("library_lazy_column").performScrollToNode(hasTestTag("empty_library_card"))
    composeTestRule.onNodeWithTag("empty_library_card").assertIsDisplayed()
  }

  @Test
  fun `TrackScreen with loaded track and missing textures mounts viewport cleanly`() {
    val grid = 16
    val terrain =
      TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = FloatArray(grid * grid) { 10f },
        minHeightFt = 10f,
        maxHeightFt = 10f,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    val track =
      EvoTrackData(
        name = "Empty Texture Track",
        formatLabel = "EVO .SIT + .LVL",
        heightmapName = "empty.raw",
        groundTextureName = null,
        skyboxName = "cloudsky.raw",
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = FloatArray(grid * grid) { 10f },
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
      )
    val state =
      EvoStudioUiState(
        activeTrack = track,
        activeTrackTexture = null,
        activeTrackDistantBitmap = null,
        activeSkyboxTexture = null,
        weatherSpriteTextures = null,
      )

    composeTestRule.setContent {
      Evo4x4Theme {
        TrackScreen(
          uiState = state,
          onImportFiles = {},
          onSelectTrack = {},
          onToggleWireframe = {},
          onToggleGrid = {},
          onMoveTerrain = { _, _ -> },
          onJumpTerrainToStart = {},
          onChangeTerrainRadius = {},
          onChangeDistantRadius = {},
          onChangeDetailTexSize = {},
          onChangeDistantTexSize = {},
          onToggleCameraCulling = {},
          onTerrainCullStats = {},
          onResetGraphicsDefaults = {},
          onToggleTerrainShadows = {},
          onToggleTrackProps = {},
          onToggleTrackWaypoints = {},
          onToggleCollisionBoxes = {},
          onToggleFreeCamera = {},
          onStepFreeCamera = { _, _, _, _, _, _ -> },
          onChangeSurfaceMode = {},
          onChangeSkyboxProjection = {},
          onChangeTimeOfDay = {},
          onChangeWeather = {},
          onChangeRainDropCount = {},
          onChangeSnowFlakeCount = {},
          onOpenSource = {},
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("track_gl_viewport").assertIsDisplayed()
  }

  @Test
  fun `toBitmapOrNull pre-applies opaque alpha without throwing on immutable Bitmap and rejects invalid sizes`() {
    val tex =
      DecodedTexture(
        name = "cloudsky.raw",
        formatLabel = "Indexed 8-bit RAW",
        width = 4,
        height = 4,
        argbPixels = IntArray(16) { 0x00123456 },
        hasPalette = false,
        paletteName = null,
        paletteColors = null,
      )

    val bmp = UncompressedImageDecoder.toBitmapOrNull(tex, forceOpaque = true)
    assertNotNull("Expected valid bitmap for forceOpaque = true", bmp)
    assertFalse("Bitmap.createBitmap(IntArray) produces immutable bitmap", bmp!!.isMutable)
    assertEquals(0xFF123456.toInt(), bmp.getPixel(1, 1))
    bmp.recycle()

    // Invalid dimensions or truncated pixel array return null instead of crashing
    assertNull(UncompressedImageDecoder.toBitmapOrNull(tex.copy(width = 0)))
    assertNull(UncompressedImageDecoder.toBitmapOrNull(tex.copy(height = -4)))
    assertNull(UncompressedImageDecoder.toBitmapOrNull(tex.copy(width = 8192)))
    assertNull(UncompressedImageDecoder.toBitmapOrNull(tex.copy(argbPixels = IntArray(4))))
  }

  @Test
  fun `corrupt textures and missing track companions fall back cleanly without crashing`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      // Empty / truncated / invalid texture assets matching sky & weather filenames
      put("art/CLOUDSKY.RAW", ByteArray(0))
      put("art/CLOUDSKY.ACT", byteArrayOf(1, 2, 3)) // truncated < 768 bytes
      put("art/RAINDRP1.RAW", byteArrayOf(1, 2))
      put("art/BROKEN.TGA", byteArrayOf(0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 10, 0, 10, 0, 32, 0)) // missing pixels
      put("art/BROKEN.BMP", "not a bmp".toByteArray())
      put(
        "world/CORRUPT.SIT",
        """
        version 3
        !Race Track Name
        Corrupt Track
        corrupt.lvl
        """.trimIndent().toByteArray(Charsets.US_ASCII),
      )
      put(
        "levels/CORRUPT.LVL",
        """
        Corrupt Track
        missing.txt
        corrupt_height.raw
        corrupt.clr
        corrupt.act
        corrupt.tex
        """.trimIndent().toByteArray(Charsets.US_ASCII),
      )
      put("data/corrupt_height.raw", ByteArray(7)) // malformed heightmap
      put(
        "data/corrupt.tex",
        """
        Version
        1
        textureCount,shadowTextureCount
        2,0
        0,0,CLOUDSKY.RAW
        0,1,NONEXISTENT.RAW
        """.trimIndent().toByteArray(Charsets.US_ASCII),
      )
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "corrupt_pack.zip", "corruptzip", items, pods)

    // Corrupt individual textures return null cleanly
    val tgaItem = items.first { it.name == "BROKEN.TGA" }
    val bmpItem = items.first { it.name == "BROKEN.BMP" }
    val emptyRawItem = items.first { it.name == "CLOUDSKY.RAW" }
    val shortActItem = items.first { it.name == "CLOUDSKY.ACT" }
    assertNull(repo.decodeTextureAuto(tgaItem, items))
    assertNull(repo.decodeTextureAuto(bmpItem, items))
    assertNull(repo.decodeTextureAuto(emptyRawItem, items))
    assertNull(repo.decodeTextureAuto(shortActItem, items))

    // Unreadable PodEntrySource / nonexistent LocalFile source returns null cleanly
    val missingItem =
      EvoAssetItem(
        id = "missing_1",
        name = "missing.raw",
        relativePath = "art/missing.raw",
        extension = "raw",
        type = EvoAssetType.TEXTURE_RAW,
        sizeBytes = 64L,
        source = AssetSource.LocalFile("/nonexistent/path/missing.raw"),
      )
    assertNull(repo.decodeTextureAuto(missingItem, items))

    // Track loading with corrupt heightmap, corrupt TEX references, and missing CLR/ACT succeeds cleanly
    val sitItem = items.first { it.name == "CORRUPT.SIT" }
    val (track, terrainTex) = repo.loadTrackData(sitItem, items)
    assertEquals("Corrupt Track", track.name)
    assertNull(terrainTex)

    // Atmosphere skybox & weather sprite loading fall back to valid procedural textures
    val skyTex = repo.loadSkyTextureForAtmosphere(items, track, TimeOfDay.DAY, WeatherType.RAIN)
    assertTrue("Expected non-empty procedural sky fallback", skyTex.width > 0 && skyTex.height > 0)
    assertTrue(skyTex.argbPixels.size >= skyTex.width * skyTex.height)

    val weatherSprites = repo.loadWeatherSpriteTextures(items)
    assertTrue(weatherSprites.rainDropTex.width > 0 && weatherSprites.rainDropTex.height > 0)
    assertTrue(weatherSprites.rainSplashGroundTex.width > 0 && weatherSprites.rainSplashGroundTex.height > 0)
    assertTrue(weatherSprites.rainSplashWaterTex.width > 0 && weatherSprites.rainSplashWaterTex.height > 0)
    assertTrue(weatherSprites.snowFlakeTex.width > 0 && weatherSprites.snowFlakeTex.height > 0)
  }
}
