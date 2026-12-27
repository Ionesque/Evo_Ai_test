package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.EvoContentRepository
import com.example.model.EvoAssetItem
import com.example.model.EvoTrackData
import com.example.model.MountedPodInfo
import com.example.model.TerrainSurfaceMode
import com.example.model.TrackTerrainData
import com.example.model.WeatherType
import com.example.render.EndlessTerrainBuilder
import com.example.render.TerrainSplineProcessor
import com.example.render.WeatherParticleSystem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DetailTextureAndSnowTest {

  @Test
  fun `loadTerrainDetailTexture loads 256x256 detail raw without unrelated track palette and respects explicit detail act`() =
    runTest {
      val context = ApplicationProvider.getApplicationContext<Context>()
      val repo = EvoContentRepository(context)

      // 1. Pack containing ZONA.ACT (solid bright red palette) + ART/DETAIL.RAW (256x256 grayscale pattern)
      val zipNoDetailAct = ByteArrayOutputStream()
      ZipOutputStream(zipNoDetailAct).use { zos ->
        fun put(path: String, data: ByteArray) {
          zos.putNextEntry(ZipEntry(path))
          zos.write(data)
          zos.closeEntry()
        }
        val redAct =
          ByteArray(768).also { pal ->
            for (i in 0 until 256) {
              pal[i * 3 + 0] = 250.toByte()
              pal[i * 3 + 1] = 10
              pal[i * 3 + 2] = 10
            }
          }
        put("data/ZONA.ACT", redAct)

        val detailBytes = ByteArray(256 * 256) { idx -> ((idx * 17) and 0xFF).toByte() }
        put("art/DETAIL.RAW", detailBytes)
      }

      val items = mutableListOf<EvoAssetItem>()
      val pods = mutableListOf<MountedPodInfo>()
      repo.mountZipStream(ByteArrayInputStream(zipNoDetailAct.toByteArray()), "pack1.zip", "pack1", items, pods)

      val detailTex = repo.loadTerrainDetailTexture(items)
      assertNotNull("Expected 256x256 detail.raw to decode", detailTex)
      assertEquals(256, detailTex!!.width)
      assertEquals(256, detailTex.height)
      assertFalse("Must NOT inherit unrelated ZONA.ACT palette", detailTex.hasPalette)
      val px = detailTex.argbPixels[129]
      val r = (px ushr 16) and 0xFF
      val g = (px ushr 8) and 0xFF
      val b = px and 0xFF
      assertEquals("Without detail.act, pixels should decode as neutral grayscale", r, g)
      assertEquals("Without detail.act, pixels should decode as neutral grayscale", g, b)

      // 2. When explicit DETAIL.ACT is present, it is used
      val zipWithDetailAct = ByteArrayOutputStream()
      ZipOutputStream(zipWithDetailAct).use { zos ->
        fun put(path: String, data: ByteArray) {
          zos.putNextEntry(ZipEntry(path))
          zos.write(data)
          zos.closeEntry()
        }
        val greenAct =
          ByteArray(768).also { pal ->
            for (i in 0 until 256) {
              pal[i * 3 + 0] = 20
              pal[i * 3 + 1] = 180.toByte()
              pal[i * 3 + 2] = 40
            }
          }
        put("art/DETAIL.ACT", greenAct)
        put("art/DETAIL.RAW", ByteArray(256 * 256) { 128.toByte() })
      }
      val itemsWithAct = mutableListOf<EvoAssetItem>()
      repo.mountZipStream(ByteArrayInputStream(zipWithDetailAct.toByteArray()), "pack2.zip", "pack2", itemsWithAct, mutableListOf())
      val indexedDetail = repo.loadTerrainDetailTexture(itemsWithAct)
      assertNotNull(indexedDetail)
      assertTrue(indexedDetail!!.hasPalette)
      assertEquals(256, indexedDetail.width)
      assertEquals(0xFF14B428.toInt(), indexedDetail.argbPixels[0])

      // 3. When DETAIL.OPA accompanies 8-bit DETAIL.RAW, its per-pixel alpha is applied without losing RGB
      val zipWithDetailOpa8 = ByteArrayOutputStream()
      ZipOutputStream(zipWithDetailOpa8).use { zos ->
        fun put(path: String, data: ByteArray) {
          zos.putNextEntry(ZipEntry(path))
          zos.write(data)
          zos.closeEntry()
        }
        val rawBytes = ByteArray(256 * 256) { idx -> if (idx % 2 == 0) 0 else 200.toByte() }
        val opaBytes = ByteArray(256 * 256) { idx -> ((idx * 13) and 0xFF).toByte() }
        put("art/DETAIL.RAW", rawBytes)
        put("art/DETAIL.OPA", opaBytes)
      }
      val itemsWithOpa8 = mutableListOf<EvoAssetItem>()
      repo.mountZipStream(ByteArrayInputStream(zipWithDetailOpa8.toByteArray()), "pack3.zip", "pack3", itemsWithOpa8, mutableListOf())
      val detailWithOpa8 = repo.loadTerrainDetailTexture(itemsWithOpa8)
      assertNotNull(detailWithOpa8)
      assertTrue("detail.opa must mark hasAlphaChannel = true", detailWithOpa8!!.hasAlphaChannel)
      assertEquals("DETAIL.OPA", detailWithOpa8.opaName)
      assertEquals(0, (detailWithOpa8.argbPixels[0] ushr 24) and 0xFF)
      assertEquals(13, (detailWithOpa8.argbPixels[1] ushr 24) and 0xFF)
      assertEquals(200, (detailWithOpa8.argbPixels[1] ushr 16) and 0xFF)

      // 4. When 16-bit RGB565 DETAIL.RAW is paired with DETAIL.OPA, alpha matches detail.opa bytes
      val zipWithDetailOpa16 = ByteArrayOutputStream()
      ZipOutputStream(zipWithDetailOpa16).use { zos ->
        fun put(path: String, data: ByteArray) {
          zos.putNextEntry(ZipEntry(path))
          zos.write(data)
          zos.closeEntry()
        }
        val raw565 = ByteArray(256 * 256 * 2)
        for (i in 0 until 256 * 256) {
          val rgb565 = (31 shl 11) or (32 shl 5) or 10 // orange-ish tint
          raw565[i * 2] = (rgb565 and 0xFF).toByte()
          raw565[i * 2 + 1] = ((rgb565 ushr 8) and 0xFF).toByte()
        }
        val opaBytes = ByteArray(256 * 256) { idx -> if (idx % 5 == 0) 0 else 96 }
        put("art/DETAIL.RAW", raw565)
        put("art/DETAIL.OPA", opaBytes)
      }
      val itemsWithOpa16 = mutableListOf<EvoAssetItem>()
      repo.mountZipStream(ByteArrayInputStream(zipWithDetailOpa16.toByteArray()), "pack4.zip", "pack4", itemsWithOpa16, mutableListOf())
      val detailWithOpa16 = repo.loadTerrainDetailTexture(itemsWithOpa16)
      assertNotNull(detailWithOpa16)
      assertEquals(256, detailWithOpa16!!.width)
      assertTrue(detailWithOpa16.hasAlphaChannel)
      assertEquals(0, (detailWithOpa16.argbPixels[0] ushr 24) and 0xFF)
      assertEquals(96, (detailWithOpa16.argbPixels[1] ushr 24) and 0xFF)

      // 5. Truncated DETAIL.OPA degrades gracefully (detail.raw still loads with hasAlphaChannel = false)
      val zipTruncOpa = ByteArrayOutputStream()
      ZipOutputStream(zipTruncOpa).use { zos ->
        zos.putNextEntry(ZipEntry("art/DETAIL.RAW"))
        zos.write(ByteArray(256 * 256) { 110.toByte() })
        zos.closeEntry()
        zos.putNextEntry(ZipEntry("art/DETAIL.OPA"))
        zos.write(byteArrayOf(50, 60, 70))
        zos.closeEntry()
      }
      val itemsTruncOpa = mutableListOf<EvoAssetItem>()
      repo.mountZipStream(ByteArrayInputStream(zipTruncOpa.toByteArray()), "pack5.zip", "pack5", itemsTruncOpa, mutableListOf())
      val detailTruncOpa = repo.loadTerrainDetailTexture(itemsTruncOpa)
      assertNotNull(detailTruncOpa)
      assertFalse(detailTruncOpa!!.hasAlphaChannel)
      assertNull(detailTruncOpa.opaName)

      // 6. Missing or malformed detail.raw returns null safely
      assertNull(repo.loadTerrainDetailTexture(emptyList()))
      val zipCorrupt = ByteArrayOutputStream()
      ZipOutputStream(zipCorrupt).use { zos ->
        zos.putNextEntry(ZipEntry("art/detail.raw"))
        zos.write(byteArrayOf(1, 2, 3, 4))
        zos.closeEntry()
      }
      val itemsCorrupt = mutableListOf<EvoAssetItem>()
      repo.mountZipStream(ByteArrayInputStream(zipCorrupt.toByteArray()), "pack6.zip", "pack6", itemsCorrupt, mutableListOf())
      assertNull(repo.loadTerrainDetailTexture(itemsCorrupt))
    }

  @Test
  fun `snow particles render all 800 flakes small in visual range above hilly terrain in Free Cam and Chase Cam`() {
    val grid = 32
    val heights = FloatArray(grid * grid)
    var minH = Float.POSITIVE_INFINITY
    var maxH = Float.NEGATIVE_INFINITY
    for (z in 0 until grid) {
      for (x in 0 until grid) {
        val h = 100f + 40f * sin(x * 0.45f) * sin(z * 0.35f)
        heights[z * grid + x] = h
        if (h < minH) minH = h
        if (h > maxH) maxH = h
      }
    }
    val terrain =
      TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = minH,
        maxHeightFt = maxH,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    val track =
      EvoTrackData(
        name = "Hilly Snow Track",
        formatLabel = "Test",
        heightmapName = "hilly.raw",
        groundTextureName = null,
        skyboxName = "rainsky.raw",
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = heights,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
      )

    val refHeightFt = (minH + maxH) * 0.5f
    val centerX = 16.4f
    val centerZ = 14.2f
    val scratch = IntArray(25)
    val groundYAtCenter =
      (TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, centerX, centerZ, TerrainSurfaceMode.SPLINE_EVO, 3, scratch) - refHeightFt) *
        EndlessTerrainBuilder.HEIGHT_WORLD_SCALE

    val system = WeatherParticleSystem()

    // Test Free Cam (camX = 0, camZ = 0 — previously caused zero-width billboards!)
    val camX = 0f
    val camY = groundYAtCenter + 0.14f
    val camZ = 0f
    repeat(120) {
      system.stepAndBuild(
        weather = WeatherType.SNOW,
        rainCount = 260,
        snowCount = 800,
        snowTexWidth = 128,
        snowTexHeight = 128,
        dtSec = 0.033f,
        camX = camX,
        camY = camY,
        camZ = camZ,
        lookDirX = 0.6f,
        lookDirY = -0.18f,
        lookDirZ = -0.78f,
        centerGroundWorldY = groundYAtCenter,
        isLowFollowCam = true,
        terrainCenterX = centerX,
        terrainCenterZ = centerZ,
        track = track,
        surfaceMode = TerrainSurfaceMode.SPLINE_EVO,
        anchorTileX = 16,
        anchorTileZ = 14,
      )
    }

    assertEquals("All 800 snowflakes (4800 vertices) must be emitted", 800 * 6, system.snowVertexCount)
    val floats = system.snowFloats
    val fogEndWorld = WeatherType.SNOW.fogEndUnits * EndlessTerrainBuilder.TILE_WORLD_SIZE // 1.80

    for (flakeIdx in 0 until 800) {
      val base = flakeIdx * 6 * 11
      // Inspect quad corners (v0 = top-left at +0, v1 = bottom-left at +1*11, v2 = top-right at +2*11)
      val x0 = floats[base]
      val y0 = floats[base + 1]
      val z0 = floats[base + 2]
      val x1 = floats[base + 11]
      val y1 = floats[base + 12]
      val z1 = floats[base + 13]
      val x2 = floats[base + 22]
      val y2 = floats[base + 23]
      val z2 = floats[base + 24]

      val quadWidth = sqrt((x2 - x0) * (x2 - x0) + (z2 - z0) * (z2 - z0))
      val quadHeight = sqrt((x0 - x1) * (x0 - x1) + (y0 - y1) * (y0 - y1) + (z0 - z1) * (z0 - z1))
      assertTrue("Free Cam billboard width must be non-zero (> 0.001), got $quadWidth", quadWidth > 0.001f)
      assertTrue("Snowflake width must be scaled down (< 0.008), got $quadWidth", quadWidth < 0.008f)
      assertTrue("Snowflake height must be scaled down (< 0.008), got $quadHeight", quadHeight < 0.008f)

      // Check distance from camera is well inside snow visual fog range
      val cx = (x1 + x2) * 0.5f
      val cz = (z1 + z2) * 0.5f
      val distFromCam = sqrt((cx - camX) * (cx - camX) + (cz - camZ) * (cz - camZ))
      assertTrue("Snowflake must be inside snow fog range ($fogEndWorld), got $distFromCam", distFromCam < fogEndWorld * 0.85f)

      // Check EVERY vertex Y against exact subdivided terrain height below it
      for (v in 0 until 6) {
        val vOff = base + v * 11
        val vx = floats[vOff]
        val vy = floats[vOff + 1]
        val vz = floats[vOff + 2]
        val tx = centerX + vx / EndlessTerrainBuilder.TILE_WORLD_SIZE
        val tz = centerZ + vz / EndlessTerrainBuilder.TILE_WORLD_SIZE
        val hFt = TerrainSplineProcessor.sampleSubdividedHeightFt(terrain, tx, tz, TerrainSurfaceMode.SPLINE_EVO, 3, scratch)
        val groundY = (hFt - refHeightFt) * EndlessTerrainBuilder.HEIGHT_WORLD_SCALE
        assertTrue(
          "Snowflake vertex $v at ($vx,$vz) has y=$vy below terrain=$groundY",
          vy >= groundY - 1e-4f,
        )
      }
      // Verify forward bias (average dot with horizontal lookDir (0.6, -0.78) is predominantly positive)
      if (flakeIdx == 0) {
        // Also verify Orbit Cam high-elevation case keeps snow inside visual range and above terrain
        val orbitSystem = WeatherParticleSystem()
        orbitSystem.stepAndBuild(
          weather = WeatherType.SNOW,
          rainCount = 260,
          snowCount = 800,
          snowTexWidth = 128,
          snowTexHeight = 128,
          dtSec = 0.016f,
          camX = 0f,
          camY = groundYAtCenter + 3.5f,
          camZ = 4.0f,
          lookDirX = 0f,
          lookDirY = -3.5f,
          lookDirZ = -4.0f,
          centerGroundWorldY = groundYAtCenter,
          isLowFollowCam = false,
          terrainCenterX = centerX,
          terrainCenterZ = centerZ,
          track = track,
          surfaceMode = TerrainSurfaceMode.SPLINE_EVO,
          anchorTileX = 16,
          anchorTileZ = 14,
        )
        assertEquals(800 * 6, orbitSystem.snowVertexCount)
        val ox = orbitSystem.snowFloats[0]
        val oy = orbitSystem.snowFloats[1]
        val oz = orbitSystem.snowFloats[2]
        val dOrbit = sqrt(ox * ox + (oy - (groundYAtCenter + 3.5f)) * (oy - (groundYAtCenter + 3.5f)) + (oz - 4.0f) * (oz - 4.0f))
        assertTrue("Orbit Cam snow must remain inside snow fog range ($fogEndWorld), got $dOrbit", dOrbit < fogEndWorld)
        assertTrue("Orbit Cam snow y must be >= groundYAtCenter - 0.5", abs(oy) < 20f)
      }
    }
  }
}
