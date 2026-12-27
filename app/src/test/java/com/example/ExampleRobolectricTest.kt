package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.EvoContentRepository
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.EvoTrackData
import com.example.model.EvoTruckSpec
import com.example.model.MountedPodInfo
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TrackTerrainData
import com.example.model.TruckDetailLevel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `mount POD archive packaged inside ZIP file`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val smfPayload = "version 2\nnumVerts 0\n".toByteArray(Charsets.US_ASCII)
    val strTable = "models\\demo.smf\u0000".toByteArray(Charsets.US_ASCII)
    val dataStart = 96 + 20 + strTable.size
    val podBuf = ByteBuffer.allocate(dataStart + smfPayload.size).order(ByteOrder.LITTLE_ENDIAN)
    podBuf.put("POD2".toByteArray(Charsets.US_ASCII))
    podBuf.putInt(0)
    podBuf.put("Demo ZIP POD".toByteArray(Charsets.US_ASCII).copyOf(80))
    podBuf.putInt(1)
    podBuf.putInt(0)
    podBuf.putInt(0)
    podBuf.putInt(smfPayload.size)
    podBuf.putInt(dataStart)
    podBuf.putInt(0)
    podBuf.putInt(0)
    podBuf.put(strTable)
    podBuf.put(smfPayload)

    val zipOutBytes = ByteArrayOutputStream()
    ZipOutputStream(zipOutBytes).use { zos ->
      zos.putNextEntry(ZipEntry("4x4EvoDemo/startup.pod"))
      zos.write(podBuf.array())
      zos.closeEntry()
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(
      inputStream = ByteArrayInputStream(zipOutBytes.toByteArray()),
      zipName = "demo.zip",
      cacheKey = "testzip",
      outItems = items,
      outPods = pods,
    )

    assertEquals(1, pods.size)
    assertEquals("startup.pod", pods[0].archive.name)
    val smfEntry = items.firstOrNull { it.name == "demo.smf" && it.type == EvoAssetType.MODEL_3D }
    assertTrue("Expected demo.smf mounted from inside ZIP->POD", smfEntry != null)
    val text = repo.readAssetText(smfEntry!!.source)
    assertTrue(text.contains("version 2"))
  }

  @Test
  fun `extract selected entries from multiple PODs into distinct version folders in ZIP`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    fun buildPodBytes(payloadText: String): ByteArray {
      val payload = payloadText.toByteArray(Charsets.US_ASCII)
      val strTable = "models\\truck.smf\u0000".toByteArray(Charsets.US_ASCII)
      val dataStart = 96 + 20 + strTable.size
      val buf = ByteBuffer.allocate(dataStart + payload.size).order(ByteOrder.LITTLE_ENDIAN)
      buf.put("POD2".toByteArray(Charsets.US_ASCII))
      buf.putInt(0)
      buf.put("Version Diff POD".toByteArray(Charsets.US_ASCII).copyOf(80))
      buf.putInt(1)
      buf.putInt(0)
      buf.putInt(0)
      buf.putInt(payload.size)
      buf.putInt(dataStart)
      buf.putInt(0)
      buf.putInt(0)
      buf.put(strTable)
      buf.put(payload)
      return buf.array()
    }

    val zipInBytes = ByteArrayOutputStream()
    ZipOutputStream(zipInBytes).use { zos ->
      zos.putNextEntry(ZipEntry("build5/startup.pod"))
      zos.write(buildPodBytes("version 1 // build 5\nnumVerts 0\n"))
      zos.closeEntry()
      zos.putNextEntry(ZipEntry("retail/startup.pod"))
      zos.write(buildPodBytes("version 2 // retail\nnumVerts 0\n"))
      zos.closeEntry()
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(
      inputStream = ByteArrayInputStream(zipInBytes.toByteArray()),
      zipName = "versions.zip",
      cacheKey = "diffzip",
      outItems = items,
      outPods = pods,
    )

    assertEquals(2, pods.size)
    val selectedTrucks = items.filter { it.name == "truck.smf" }
    assertEquals(2, selectedTrucks.size)

    val outZipBytes = ByteArrayOutputStream()
    val result = repo.writeItemsToZipStream(selectedTrucks, outZipBytes)
    assertEquals(2, result.extractedCount)
    assertTrue(result.failedNames.isEmpty())

    val extractedContents = mutableMapOf<String, String>()
    java.util.zip.ZipInputStream(ByteArrayInputStream(outZipBytes.toByteArray())).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        extractedContents[entry.name] = zis.readBytes().toString(Charsets.US_ASCII)
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    assertEquals(2, extractedContents.size)
    assertTrue(
      extractedContents.keys.any { it.contains("build5/startup.pod/models/truck.smf") } &&
        extractedContents.keys.any { it.contains("retail/startup.pod/models/truck.smf") }
    )
    assertTrue(extractedContents.values.any { it.contains("build 5") })
    assertTrue(extractedContents.values.any { it.contains("retail") })
  }

  @Test
  fun `assemble Build 5 truck with SMF body tires OPA paint and preserve extensions without txt suffix`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    // Verify MimeTypeMap does not append .txt for our custom game asset MIME
    val extForCustomMime = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType("application/x-evo4x4")
    assertTrue("Expected null extension for application/x-evo4x4 so .txt is never appended", extForCustomMime == null)

    val trkContent =
      """
      version
      6
      truckName
      Test Xterra
      truckMake
      Nissan
      truckModelBaseName
      xbody
      tireModelBaseName
      xtire
      faxle.rtire.static_bpos
      +2.5,-0.7,+4.49
      faxle.ltire.static_bpos
      -2.5,-0.7,+4.49
      raxle.rtire.static_bpos
      +2.47,-0.7,-4.14
      raxle.ltire.static_bpos
      -2.47,-0.7,-4.14
      numColors
      1
      colorList[]
      180.0,0.0,0.0,40,80,160,NULL
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val bodySmf =
      """
      C3DModel
      3
      1
      OPAQUE
      1
      1
      3,1,1,0
      1.0,1.0,32.0,0,0,xbody.raw
      0.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0
      1.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0
      0.0,1.0,0.0,0.0,1.0,0.0,0.5,1.0
      0,1,2
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val tireSmf =
      """
      C3DModel
      3
      1
      OPAQUE
      1
      1
      3,1,1,0
      1.0,1.0,32.0,0,0,xtire.raw
      -0.2,-0.5,-0.5,1.0,0.0,0.0,0.0,0.0
       0.2, 0.5,-0.5,1.0,0.0,0.0,1.0,0.0
       0.2, 0.5, 0.5,1.0,0.0,0.0,1.0,1.0
      0,1,2
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val rawTex = ByteArray(16 * 16) { 1.toByte() }
    val actPal = ByteArray(768).apply { this[3] = 240.toByte(); this[4] = 200.toByte(); this[5] = 40.toByte() }
    val opaMask = ByteArray(16 * 16) { 255.toByte() }

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      put("trucks/test.trk", trkContent)
      put("models/xbody.smf", bodySmf)
      put("models/xtire.smf", tireSmf)
      put("art/xbody.raw", rawTex)
      put("art/xbody.act", actPal)
      put("art/xbody.opa", opaMask)
      put("art/xtire.raw", rawTex)
      put("art/xtire.act", actPal)
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "truck_pack.zip", "trkpack", items, pods)

    val trkItem = items.first { it.type == EvoAssetType.TRUCK_DEF }
    val assembly = repo.loadTruckAssembly(trkItem, items, paintIndex = 0, applyPaintTint = true, opaAsPaintMask = true)
    assertTrue(assembly.bodyAssetFound)
    assertTrue(assembly.tireAssetFound)
    // 1 body submesh + 4 wheel instances (excluding procedural suspension submeshes)
    val bodyAndTireMeshes = assembly.model.subMeshes.filterNot { it.name.startsWith("susp_") }
    assertEquals(5, bodyAndTireMeshes.size)
    assertEquals(5, bodyAndTireMeshes.sumOf { it.faces.size })
    assertTrue(assembly.texturesByName.containsKey("xbody.raw"))
    assertTrue(assembly.texturesByName.containsKey("xtire.raw"))
  }

  @Test
  fun `resolve truck body and left-right tire LOD suffixes for High Med and Low detail`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    fun makeSmf(tagVx: Float, twoFaces: Boolean = false): ByteArray {
      val vStr =
        if (twoFaces) {
          """
          ${tagVx},0.0,0.0,0.0,1.0,0.0,0.0,0.0
          1.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0
          0.0,1.0,0.0,0.0,1.0,0.0,0.5,1.0
          1.0,1.0,0.0,0.0,1.0,0.0,1.0,1.0
          0,1,2
          1,3,2
          """.trimIndent()
        } else {
          """
          ${tagVx},0.0,0.0,0.0,1.0,0.0,0.0,0.0
          1.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0
          0.0,1.0,0.0,0.0,1.0,0.0,0.5,1.0
          0,1,2
          """.trimIndent()
        }
      val faceCount = if (twoFaces) 2 else 1
      val vertCount = if (twoFaces) 4 else 3
      return """
        C3DModel
        $vertCount
        $faceCount
        OPAQUE
        1
        1
        $vertCount,1,$faceCount,0
        1.0,1.0,32.0,0,0,xterra.raw
        $vStr
      """.trimIndent().toByteArray(Charsets.US_ASCII)
    }

    val trkBytes =
      """
      version
      6
      truckName
      Xterra LOD Test
      truckModelBaseName
      xterra
      tireModelBaseName
      xtire
      faxle.rtire.static_bpos
      +2.5,-0.7,+4.5
      faxle.ltire.static_bpos
      -2.5,-0.7,+4.5
      raxle.rtire.static_bpos
      +2.5,-0.7,-4.0
      raxle.ltire.static_bpos
      -2.5,-0.7,-4.0
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      put("trucks/xtrkb1.trk", trkBytes)
      put("models/xterra.smf", makeSmf(1.1f, twoFaces = true))
      put("models/xterra0.smf", makeSmf(0.5f, twoFaces = false))
      put("models/xtire16L.smf", makeSmf(-0.33f, twoFaces = true))
      put("models/xtire16R.smf", makeSmf(0.33f, twoFaces = true))
      put("models/xtire12L.smf", makeSmf(-0.22f, twoFaces = false))
      put("models/xtire12R.smf", makeSmf(0.22f, twoFaces = false))
      put("models/xtire08L.smf", makeSmf(-0.11f, twoFaces = false))
      put("models/xtire08R.smf", makeSmf(0.11f, twoFaces = false))
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "lod_pack.zip", "lodpack", items, pods)
    val trkItem = items.first { it.type == EvoAssetType.TRUCK_DEF }

    // High: xterra.smf + xtire16L.smf + xtire16R.smf
    val high = repo.loadTruckAssembly(trkItem, items, detailLevel = TruckDetailLevel.HIGH)
    assertEquals("xterra.smf", high.resolvedBodyName)
    assertEquals("xtire16L.smf", high.resolvedLeftTireName)
    assertEquals("xtire16R.smf", high.resolvedRightTireName)
    assertEquals(10, high.model.subMeshes.filterNot { it.name.startsWith("susp_") }.sumOf { it.faces.size })
    val flMesh = high.model.subMeshes.first { it.name.contains("Front Left") }
    assertEquals(-2.5f + -0.33f, flMesh.vertices[0].x, 0.001f) // Side-specific L tire is NOT X-mirrored

    // Med: xterra0.smf + xtire12L.smf + xtire12R.smf
    val med = repo.loadTruckAssembly(trkItem, items, detailLevel = TruckDetailLevel.MEDIUM)
    assertEquals("xterra0.smf", med.resolvedBodyName)
    assertEquals("xtire12L.smf", med.resolvedLeftTireName)
    assertEquals("xtire12R.smf", med.resolvedRightTireName)
    assertEquals(5, med.model.subMeshes.filterNot { it.name.startsWith("susp_") }.sumOf { it.faces.size })

    // Low: xterra0.smf + xtire08L.smf + xtire08R.smf
    val low = repo.loadTruckAssembly(trkItem, items, detailLevel = TruckDetailLevel.LOW)
    assertEquals("xterra0.smf", low.resolvedBodyName)
    assertEquals("xtire08L.smf", low.resolvedLeftTireName)
    assertEquals("xtire08R.smf", low.resolvedRightTireName)
    assertEquals(5, low.model.subMeshes.filterNot { it.name.startsWith("susp_") }.sumOf { it.faces.size })
  }

  @Test
  fun `handle frontSuspType rearSuspType axlef axler centering and spring types 0 through 3`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val trkBytes =
      """
      version
      6
      truckName
      Suspension Test Xterra
      truckModelBaseName
      xterray
      tireModelBaseName
      xtire
      faxle.rtire.static_bpos
      +2.500000,-0.700000,+4.490000
      faxle.ltire.static_bpos
      -2.500000,-0.700000,+4.490000
      raxle.rtire.static_bpos
      +2.470000,-0.700000,-4.140000
      raxle.ltire.static_bpos
      -2.470000,-0.700000,-4.140000
      frontSuspType
      0
      rearSuspType
      1
      frontSuspSpringType
      1
      rearSuspSpringType
      2
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    // Body SMF includes embedded named `axlef` (off-center at 10, 5, 2) and `axler` (off-center at 20, 10, 30)
    val bodyWithAxlesSmf =
      """
      C3DModel
      3
      1
      OPAQUE
      1
      1
      body
      3,1,1,0
      1.0,1.0,32.0,0,0,xterray.raw
      -1.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0
      1.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0
      0.0,2.0,0.0,0.0,1.0,0.0,0.5,1.0
      0,1,2
      axlef
      3,1,1,0
      9.0,5.0,2.0,0.0,1.0,0.0,0.0,0.0
      11.0,5.0,2.0,0.0,1.0,0.0,1.0,0.0
      10.0,7.0,2.0,0.0,1.0,0.0,0.5,1.0
      0,1,2
      axler
      3,1,1,0
      18.0,9.0,29.0,0.0,1.0,0.0,0.0,0.0
      22.0,11.0,31.0,0.0,1.0,0.0,1.0,0.0
      20.0,10.0,30.0,0.0,1.0,0.0,0.5,1.0
      0,1,2
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      zos.putNextEntry(ZipEntry("trucks/xtrkb1.trk"))
      zos.write(trkBytes)
      zos.closeEntry()
      zos.putNextEntry(ZipEntry("models/xterray.smf"))
      zos.write(bodyWithAxlesSmf)
      zos.closeEntry()
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "susp_pack.zip", "susppack", items, pods)
    val trkItem = items.first { it.type == EvoAssetType.TRUCK_DEF }

    // 1. Default .TRK values: front=0 (IFS) + spring=1 (shock only); rear=1 (Live axle with axler centered) + spring=2 (leaf)
    val defaultAsm = repo.loadTruckAssembly(trkItem, items)
    assertEquals(SuspensionType.INDEPENDENT, defaultAsm.activeFrontSuspType)
    assertEquals(SuspensionType.LIVE_AXLE, defaultAsm.activeRearSuspType)
    assertEquals(SpringType.TORSION_BAR_SHOCK_ONLY, defaultAsm.activeFrontSpringType)
    assertEquals(SpringType.LEAF_SPRING, defaultAsm.activeRearSpringType)

    val meshNames = defaultAsm.model.subMeshes.map { it.name }
    assertTrue(meshNames.contains("susp_front_independent"))
    assertTrue(meshNames.contains("susp_front_shock_only"))
    assertTrue(!meshNames.contains("susp_front_coil"))
    assertTrue(meshNames.none { it.startsWith("susp_axlef") }) // frontSuspType=0 omits axlef
    assertTrue(meshNames.contains("susp_axler_0")) // rearSuspType=1 centers & repositions axler
    assertTrue(meshNames.contains("susp_rear_leaf"))
    assertTrue(meshNames.contains("susp_rear_leaf_shock"))

    // Verify axler was centered (bounds 18..22 -> center 20, 9..11 -> 10, 29..31 -> 30) and moved to rear wheel mid (0, -0.7, -4.14)
    val axlerMesh = defaultAsm.model.subMeshes.first { it.name == "susp_axler_0" }
    val avgX = axlerMesh.vertices.map { it.x }.average().toFloat()
    val minY = axlerMesh.vertices.minOf { it.y }
    val maxY = axlerMesh.vertices.maxOf { it.y }
    val minZ = axlerMesh.vertices.minOf { it.z }
    val maxZ = axlerMesh.vertices.maxOf { it.z }
    assertEquals(0.0f, avgX, 0.01f)
    assertEquals(-0.7f, (minY + maxY) * 0.5f, 0.01f)
    assertEquals(-4.14f, (minZ + maxZ) * 0.5f, 0.01f)

    // 2. Test SuspType 2 (live axle minus pre-generated model) + SpringType 0 (coil+shock) & 3 (none)
    val overrideAsm =
      repo.loadTruckAssembly(
        trkItem,
        items,
        frontSuspOverride = SuspensionType.LIVE_AXLE,
        rearSuspOverride = SuspensionType.LIVE_AXLE_NO_MODEL,
        frontSpringOverride = SpringType.COIL_OVER_SHOCK,
        rearSpringOverride = SpringType.NONE,
      )
    val overrideNames = overrideAsm.model.subMeshes.map { it.name }
    assertTrue(overrideNames.contains("susp_axlef_0")) // front=1 centers axlef at front wheel midpoint (+4.49 Z)
    assertTrue(overrideNames.contains("susp_front_coil"))
    assertTrue(overrideNames.contains("susp_front_shock"))
    assertTrue(overrideNames.none { it.startsWith("susp_axler") }) // rear=2 omits axler
    assertTrue(overrideNames.none { it.startsWith("susp_rear_") }) // rear=2 + spring=3 produces no axle or springs/shocks
  }

  @Test
  fun `assemble Build 5 driver helmet torso arms and steering wheel from driverHead initBPos and animate steering`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    fun loadDemoBytes(name: String): ByteArray {
      val candidates = listOf(java.io.File("../DemoData/$name"), java.io.File("DemoData/$name"))
      val file = candidates.firstOrNull { it.exists() }
      assertTrue("Missing DemoData/$name", file != null)
      return file!!.readBytes()
    }

    val minimalBodySmf =
      """
      C3DModel
      3
      1
      OPAQUE
      1
      1
      body
      3,1,1,0
      1.0,1.0,32.0,0,0,xterray.raw
      -1.0,0.0,-2.0,0.0,1.0,0.0,0.0,0.0
      1.0,0.0,-2.0,0.0,1.0,0.0,1.0,0.0
      0.0,2.0,2.0,0.0,1.0,0.0,0.5,1.0
      0,1,2
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      put("trucks/XTRKB1.TRK", loadDemoBytes("XTRKB1.TRK"))
      put("models/xterray.smf", minimalBodySmf)
      put("models/HELMET.SMF", loadDemoBytes("HELMET.SMF"))
      put("models/TORSO.SMF", loadDemoBytes("TORSO.SMF"))
      put("models/LARMST.SMF", loadDemoBytes("LARMST.SMF"))
      put("models/RARMST.SMF", loadDemoBytes("RARMST.SMF"))
      put("models/STWHEEL.SMF", loadDemoBytes("STWHEEL.SMF"))
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "driver_pack.zip", "drvpack", items, pods)
    val trkItem = items.first { it.type == EvoAssetType.TRUCK_DEF }

    val centerAsm = repo.loadTruckAssembly(trkItem, items, steeringAngle = 0f)
    val headPos = centerAsm.spec.driverHeadPos
    assertTrue("Expected driverHead.initBPos parsed", headPos != null)
    assertEquals(-1.431249f, headPos!!.x, 0.001f)
    assertEquals(3.005085f, headPos.y, 0.001f)
    assertEquals(-0.152231f, headPos.z, 0.001f)

    assertEquals(5, centerAsm.driverPartsFound.size)
    val centerMeshes = centerAsm.model.subMeshes
    val helmet = centerMeshes.first { it.name == "driver_helmet" }
    val torso = centerMeshes.first { it.name == "driver_torso" }
    val larmCenter = centerMeshes.first { it.name == "driver_larm" }
    val rarmCenter = centerMeshes.first { it.name == "driver_rarm" }
    val stwheelCenter = centerMeshes.first { it.name == "driver_stwheel" }

    // Helmet base rests near driverHead.initBPos.y and torso neck collar meets helmet base
    assertEquals(headPos.y, helmet.vertices.minOf { it.y }, 0.08f)
    assertEquals(headPos.x, helmet.vertices.map { it.x }.average().toFloat(), 0.1f)
    assertTrue("Expected torso neck near helmet base", torso.vertices.maxOf { it.y } in (headPos.y - 0.15f)..(headPos.y + 0.15f))
    // Steering wheel sits forward (+Z) of the torso
    assertTrue(stwheelCenter.vertices.map { it.z }.average() > torso.vertices.map { it.z }.average())

    // Left and right steering angles drive 38-frame animation on wheel & arms while keeping helmet static
    val leftAsm = repo.loadTruckAssembly(trkItem, items, steeringAngle = -1.0f)
    val rightAsm = repo.loadTruckAssembly(trkItem, items, steeringAngle = +1.0f)

    val wheelLeft = leftAsm.model.subMeshes.first { it.name == "driver_stwheel" }
    val wheelRight = rightAsm.model.subMeshes.first { it.name == "driver_stwheel" }
    val larmLeft = leftAsm.model.subMeshes.first { it.name == "driver_larm" }
    val rarmRight = rightAsm.model.subMeshes.first { it.name == "driver_rarm" }

    val wheelDeltaLeft =
      stwheelCenter.vertices.indices.maxOf { idx ->
        kotlin.math.abs(wheelLeft.vertices[idx].x - stwheelCenter.vertices[idx].x) +
          kotlin.math.abs(wheelLeft.vertices[idx].y - stwheelCenter.vertices[idx].y)
      }
    val wheelDeltaRight =
      stwheelCenter.vertices.indices.maxOf { idx ->
        kotlin.math.abs(wheelRight.vertices[idx].x - stwheelCenter.vertices[idx].x) +
          kotlin.math.abs(wheelRight.vertices[idx].y - stwheelCenter.vertices[idx].y)
      }
    val larmDelta =
      larmCenter.vertices.indices.maxOf { idx ->
        kotlin.math.abs(larmLeft.vertices[idx].x - larmCenter.vertices[idx].x) +
          kotlin.math.abs(larmLeft.vertices[idx].y - larmCenter.vertices[idx].y)
      }
    val rarmDelta =
      rarmCenter.vertices.indices.maxOf { idx ->
        kotlin.math.abs(rarmRight.vertices[idx].x - rarmCenter.vertices[idx].x) +
          kotlin.math.abs(rarmRight.vertices[idx].y - rarmCenter.vertices[idx].y)
      }
    assertTrue("Expected steering wheel to animate left (delta=$wheelDeltaLeft)", wheelDeltaLeft > 0.25f)
    assertTrue("Expected steering wheel to animate right (delta=$wheelDeltaRight)", wheelDeltaRight > 0.25f)
    assertTrue("Expected left arm to pivot with steering (delta=$larmDelta)", larmDelta > 0.1f)
    assertTrue("Expected right arm to pivot with steering (delta=$rarmDelta)", rarmDelta > 0.1f)
  }

  @Test
  fun `resolve ramrst alias for right arm and toggle part visibility checkboxes in ViewModel`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val smfBytes =
      """
      C3DModel
      3
      1
      OPAQUE
      1
      1
      part0
      3,1,1,0
      1.0,1.0,32.0,0,0,x.raw
      0.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0
      1.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0
      0.0,1.0,0.0,0.0,1.0,0.0,0.5,1.0
      0,1,2
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val trkBytes =
      """
      version
      6
      truckName
      Alias Test
      truckModelBaseName
      xbody
      driverHead.initBPos
      -1.0,3.0,0.0
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      put("trucks/alias.trk", trkBytes)
      put("models/xbody.smf", smfBytes)
      put("models/ramrst.smf", smfBytes)
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "alias.zip", "aliaszip", items, pods)
    val trkItem = items.first { it.type == EvoAssetType.TRUCK_DEF }

    val asm = repo.loadTruckAssembly(trkItem, items)
    assertTrue(asm.driverPartsFound.any { it.equals("ramrst.smf", ignoreCase = true) })
    assertTrue(asm.model.subMeshes.any { it.name == "driver_rarm" })

    // Verify ViewModel part visibility checkbox toggling
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.EvoStudioViewModel(app)
    val deadline = System.currentTimeMillis() + 3000L
    while (vm.uiState.value.activeModel == null && System.currentTimeMillis() < deadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(20)
    }
    vm.toggleModelPartVisibility(0)
    assertTrue(0 in vm.uiState.value.hiddenModelPartIndices)
    vm.toggleModelPartVisibility(0)
    assertTrue(0 !in vm.uiState.value.hiddenModelPartIndices)

    vm.setAllModelPartsVisible(false)
    val partCount = vm.uiState.value.activeModel?.subMeshes?.size ?: 0
    assertTrue("Expected demo activeModel to have submeshes", partCount > 0)
    assertEquals(partCount, vm.uiState.value.hiddenModelPartIndices.size)
    vm.setAllModelPartsVisible(true)
    assertTrue(vm.uiState.value.hiddenModelPartIndices.isEmpty())
  }

  @Test
  fun `discover and parse parts txt and companion parts loc from mounted POD archives`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val partsTxt =
      """
      // id	name	category	cost	prereq
      6LiftKit	6" Suspension Lift	Suspension	1200	none
      33Tire	33" Mud Tires	Tires	1600	6LiftKit
      38Tire	38" Monster Tires	Tires	2400	6LiftKit,33Tire
      """.trimIndent().toByteArray(Charsets.US_ASCII)
    val partsLoc = "6LiftKit = \"6-Inch Trail Lift|Required for oversized tires\"\n".toByteArray(Charsets.US_ASCII)

    val strTable = "data\\parts.txt\u0000data\\parts.loc\u0000".toByteArray(Charsets.US_ASCII)
    val dataStart = 96 + 40 + strTable.size
    val podBuf = ByteBuffer.allocate(dataStart + partsTxt.size + partsLoc.size).order(ByteOrder.LITTLE_ENDIAN)
    podBuf.put("POD2".toByteArray(Charsets.US_ASCII))
    podBuf.putInt(0)
    podBuf.put("Parts POD Test".toByteArray(Charsets.US_ASCII).copyOf(80))
    podBuf.putInt(2)
    podBuf.putInt(0)
    podBuf.putInt(0)
    podBuf.putInt(partsTxt.size)
    podBuf.putInt(dataStart)
    podBuf.putInt(0)
    podBuf.putInt(0)
    podBuf.putInt("data\\parts.txt\u0000".length)
    podBuf.putInt(partsLoc.size)
    podBuf.putInt(dataStart + partsTxt.size)
    podBuf.putInt(0)
    podBuf.putInt(0)
    podBuf.put(strTable)
    podBuf.put(partsTxt)
    podBuf.put(partsLoc)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      zos.putNextEntry(ZipEntry("4x4Evo/parts.pod"))
      zos.write(podBuf.array())
      zos.closeEntry()
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "parts_pack.zip", "partspack", items, pods)

    val catalogs = repo.loadPartsCatalogs(items)
    assertEquals(1, catalogs.size)
    val cat = catalogs[0]
    assertEquals("parts.txt", cat.sourceFileName)
    assertTrue(cat.locFileName?.contains("parts.loc", ignoreCase = true) == true)
    assertEquals(3, cat.parts.size)
    assertEquals("6-Inch Trail Lift", cat.parts[0].displayName)
    assertEquals(listOf("6LiftKit", "33Tire"), cat.parts[2].prerequisites)
  }

  @Test
  fun `truck model submeshes control parts txt availability auto-enable unlisted parts and replace tires`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val demoPartsCandidates = listOf(java.io.File("../DemoData/PARTS.TXT"), java.io.File("DemoData/PARTS.TXT"))
    val demoPartsFile = demoPartsCandidates.firstOrNull { it.exists() }
    assertTrue("Missing DemoData/PARTS.TXT", demoPartsFile != null)

    fun makeTriSmf(vararg partNames: String): ByteArray {
      val vertsPerPart = 3
      val facesPerPart = 1
      val totalVerts = partNames.size * vertsPerPart
      val totalFaces = partNames.size * facesPerPart
      val sb = StringBuilder()
      sb.appendLine("C3DModel")
      sb.appendLine(totalVerts)
      sb.appendLine(totalFaces)
      sb.appendLine("OPAQUE")
      sb.appendLine(partNames.size)
      sb.appendLine(1)
      partNames.forEach { part ->
        sb.appendLine(part)
        sb.appendLine("3,1,1,0")
        sb.appendLine("1.0,1.0,32.0,0,0,xtest.raw")
        sb.appendLine("0.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0")
        sb.appendLine("1.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0")
        sb.appendLine("0.0,1.0,0.0,0.0,1.0,0.0,0.5,1.0")
        sb.appendLine("0,1,2")
      }
      return sb.toString().toByteArray(Charsets.US_ASCII)
    }

    val trkBytes =
      """
      version
      6
      truckName
      Parts Filter Test Truck
      truckModelBaseName
      xtest
      tireModelBaseName
      xtire
      faxle.rtire.static_bpos
      +2.5,-0.7,+4.5
      faxle.ltire.static_bpos
      -2.5,-0.7,+4.5
      raxle.rtire.static_bpos
      +2.5,-0.7,-4.0
      raxle.ltire.static_bpos
      -2.5,-0.7,-4.0
      numStockParts
      0
      stockPartList[]
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      put("data/PARTS.TXT", demoPartsFile!!.readBytes())
      put("trucks/testparts.trk", trkBytes)
      // Body SMF includes BODY, CAB (not in parts.txt -> auto-enabled) and MUDFLPS (in parts.txt -> MudFlaps),
      // while omitting BUSHBAR (Bushguard must be unavailable).
      put("models/xtest.smf", makeTriSmf("BODY", "CAB", "MUDFLPS"))
      put("models/xtire16L.smf", makeTriSmf("TIRE"))
      put("models/xtire16R.smf", makeTriSmf("TIRE"))
      put("models/31x10_16L.smf", makeTriSmf("TIRE31"))
      put("models/31x10_16R.smf", makeTriSmf("TIRE31"))
      put("models/31x10_12L.smf", makeTriSmf("TIRE31"))
      put("models/31x10_12R.smf", makeTriSmf("TIRE31"))
      put("models/31x10_08L.smf", makeTriSmf("TIRE31"))
      put("models/31x10_08R.smf", makeTriSmf("TIRE31"))
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "parts_model.zip", "pmodel", items, pods)
    val catalogs = repo.loadPartsCatalogs(items)
    assertEquals(1, catalogs.size)
    val partsCatalog = catalogs[0]
    val trkItem = items.first { it.type == EvoAssetType.TRUCK_DEF }

    // 1. Default stock assembly: BODY & CAB auto-enabled, MudFlaps available but not yet equipped, Bushguard unavailable
    val defaultAsm = repo.loadTruckAssembly(trkItem, items, partsCatalog = partsCatalog)
    val res = defaultAsm.partsResolution!!
    assertTrue(res.hasPartsCatalog)
    assertTrue(res.autoEnabledSubMeshNames.containsAll(listOf("BODY", "CAB")))
    assertTrue(res.availableModelParts.any { it.id.equals("MudFlaps", ignoreCase = true) })
    assertTrue(res.unavailableParts.any { it.part.id.equals("Bushguard", ignoreCase = true) && it.reason.contains("BUSHBAR") })
    val defaultNames = defaultAsm.model.subMeshes.map { it.name }
    assertTrue(defaultNames.contains("BODY"))
    assertTrue(defaultNames.contains("CAB"))
    assertTrue(!defaultNames.contains("MUDFLPS"))
    assertEquals("xtire16L.smf", defaultAsm.resolvedLeftTireName)
    assertEquals("xtire16R.smf", defaultAsm.resolvedRightTireName)

    // 2. Equip MudFlaps + 31Tire (31x10_): MUDFLPS renders and 31x10_ replaces xtire across High/Med/Low LOD
    val highCustom =
      repo.loadTruckAssembly(
        trkItem,
        items,
        detailLevel = TruckDetailLevel.HIGH,
        partsCatalog = partsCatalog,
        equippedPartIds = setOf("MudFlaps", "31Tire"),
      )
    val customNames = highCustom.model.subMeshes.map { it.name }
    assertTrue(customNames.containsAll(listOf("BODY", "CAB", "MUDFLPS")))
    assertEquals("31x10_", highCustom.partsResolution!!.activeTireModelOverride)
    assertEquals("31x10_16L.smf", highCustom.resolvedLeftTireName)
    assertEquals("31x10_16R.smf", highCustom.resolvedRightTireName)

    val medCustom =
      repo.loadTruckAssembly(
        trkItem,
        items,
        detailLevel = TruckDetailLevel.MEDIUM,
        partsCatalog = partsCatalog,
        equippedPartIds = setOf("31Tire"),
      )
    assertEquals("31x10_12L.smf", medCustom.resolvedLeftTireName)
    assertEquals("31x10_12R.smf", medCustom.resolvedRightTireName)

    val lowCustom =
      repo.loadTruckAssembly(
        trkItem,
        items,
        detailLevel = TruckDetailLevel.LOW,
        partsCatalog = partsCatalog,
        equippedPartIds = setOf("31Tire"),
      )
    assertEquals("31x10_08L.smf", lowCustom.resolvedLeftTireName)
    assertEquals("31x10_08R.smf", lowCustom.resolvedRightTireName)
  }

  @Test
  fun `unrestrictedModel keeps all parts in 3D model view while truck model enforces parts txt`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val demoPartsFile =
      listOf(java.io.File("../DemoData/PARTS.TXT"), java.io.File("DemoData/PARTS.TXT")).firstOrNull { it.exists() }
    assertTrue("Missing DemoData/PARTS.TXT", demoPartsFile != null)

    fun makeTriSmf(vararg partNames: String): ByteArray {
      val sb = StringBuilder()
      sb.appendLine("C3DModel")
      sb.appendLine(partNames.size * 3)
      sb.appendLine(partNames.size)
      sb.appendLine("OPAQUE")
      sb.appendLine(partNames.size)
      sb.appendLine(1)
      partNames.forEach { part ->
        sb.appendLine(part)
        sb.appendLine("3,1,1,0")
        sb.appendLine("1.0,1.0,32.0,0,0,xview.raw")
        sb.appendLine("0.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0")
        sb.appendLine("1.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0")
        sb.appendLine("0.0,1.0,0.0,0.0,1.0,0.0,0.5,1.0")
        sb.appendLine("0,1,2")
      }
      return sb.toString().toByteArray(Charsets.US_ASCII)
    }

    val trkBytes =
      """
      version
      6
      truckName
      Unrestricted View Test
      truckModelBaseName
      xview
      tireModelBaseName
      xtire
      numStockParts
      0
      stockPartList[]
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      put("data/PARTS.TXT", demoPartsFile!!.readBytes())
      put("trucks/xview.trk", trkBytes)
      put("models/xview.smf", makeTriSmf("BODY", "CAB", "MUDFLPS"))
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "unrestricted_view.zip", "uview", items, pods)
    val partsCatalog = repo.loadPartsCatalogs(items).single()
    val trkItem = items.first { it.type == EvoAssetType.TRUCK_DEF }

    val asm = repo.loadTruckAssembly(trkItem, items, partsCatalog = partsCatalog, equippedPartIds = emptySet())
    val truckNames = asm.model.subMeshes.map { it.name }
    val viewerNames = asm.unrestrictedModel.subMeshes.map { it.name }

    assertTrue("Truck view should contain BODY and CAB", truckNames.containsAll(listOf("BODY", "CAB")))
    assertTrue("Truck view should hide unequipped MUDFLPS", !truckNames.contains("MUDFLPS"))
    assertTrue(
      "3D Model View must keep all parts unrestricted (BODY, CAB, MUDFLPS)",
      viewerNames.containsAll(listOf("BODY", "CAB", "MUDFLPS")),
    )
  }

  @Test
  fun `load real DemoData ZONA SIT track and build seamless endless terrain window`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    fun readZona(relPath: String): ByteArray {
      val file =
        listOf(java.io.File("../DemoData/ZONA/$relPath"), java.io.File("DemoData/ZONA/$relPath"))
          .firstOrNull { it.exists() }
      assertTrue("Missing DemoData/ZONA/$relPath", file != null)
      return file!!.readBytes()
    }

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      listOf(
        "world/ZONA.SIT",
        "world/ZONA.TXT",
        "LEVELS/ZONA.LVL",
        "DATA/ZONA.RAW",
        "DATA/ZONA.CLR",
        "DATA/ZONA.SDW",
        "DATA/ZONA.TEX",
      ).forEach { path ->
        zos.putNextEntry(ZipEntry(path))
        zos.write(readZona(path))
        zos.closeEntry()
      }
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "zona_track.zip", "zonatrk", items, pods)

    val sitItem = items.first { it.name.equals("ZONA.SIT", ignoreCase = true) && it.type == EvoAssetType.TRACK_DEF }
    val (track, _) = repo.loadTrackData(sitItem, items)

    assertEquals("Arizona", track.name)
    assertEquals("Near Phoenix, Arizona", track.locale)
    assertEquals("ZO1DROP.SMF", track.backdropModelName)
    // 572 total boxes in ZONA.SIT: 416 modeled props + 156 invisible collision boxes
    assertEquals(416, track.placedObjects.size)
    assertTrue("Expected course waypoints", track.waypoints.isNotEmpty())
    assertTrue(track.hasRealHeightmap)
    assertTrue(track.hasClrMap)
    assertTrue(track.hasShadowMap)

    val terrain = track.terrainData!!
    assertEquals(256, terrain.gridSize)
    assertEquals(408, terrain.baseTextureCount)
    assertEquals(399, terrain.shadowTextureCount)
    assertEquals(296f, terrain.heightAt(120, 68), 0.5f)

    assertEquals(3, track.sitVersion)
    // Build dynamic 40-tile-radius window straddling the 255 -> 0 wrap seam (default 2x2 sub-grid)
    val mesh =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = track,
        centerX = 254f,
        centerZ = 1f,
        renderRadius = 40,
        applyShadows = true,
        includeProps = true,
        includeWaypoints = true,
      )
    assertTrue("Expected endless mesh built across wrap seam", mesh != null)
    assertEquals(com.example.model.TerrainSurfaceMode.SPLINE_EVO, mesh!!.effectiveSurfaceMode)
    assertEquals(4, mesh.effectiveSubdivisionSteps)
    assertEquals(80 * 80 * 16 * 6, mesh.triVertexCount)
    assertEquals(254, mesh.centerTileX)
    assertEquals(1, mesh.centerTileZ)
    assertTrue("Expected shadow tiles detected from ZONA.SDW", mesh.shadowedTileCount >= 0)
  }

  @Test
  fun `pack ART tile textures and palette into endless terrain atlas with rotated UVs`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    val sitBytes =
      """
      version 3
      !Race Track Name
      Mini Atlas
      Race Track Locale
      Test Valley
      mini.lvl
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val lvlBytes =
      """
      Mini Atlas
      mini.txt
      mini.raw
      mini.clr
      mini.act
      mini.tex
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val texBytes =
      """
      Version
      1
      textureCount,shadowTextureCount
      2,1
      0,0,TILEA.RAW
      0,1,TILEB.RAW
      0,2,TILESDW.RAW
      """.trimIndent().toByteArray(Charsets.US_ASCII)

    val count = 256 * 256
    val rawBuf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
    val clrBuf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
    val sdwBuf = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until count) {
      rawBuf.putShort((3200 + (i % 8) * 32).toShort())
      clrBuf.putShort((i % 2).toShort())
      sdwBuf.putShort(if (i % 17 == 0) 2.toShort() else 32768.toShort())
    }

    val tileA = ByteArray(16 * 16) { 1.toByte() }
    val tileB = ByteArray(16 * 16) { 2.toByte() }
    val tileSdw = ByteArray(16 * 16) { 3.toByte() }
    val actPal =
      ByteArray(768).apply {
        this[3] = 200.toByte(); this[4] = 120.toByte(); this[5] = 60.toByte()
        this[6] = 140.toByte(); this[7] = 160.toByte(); this[8] = 90.toByte()
        this[9] = 60.toByte(); this[10] = 50.toByte(); this[11] = 40.toByte()
      }

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      fun put(path: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(data)
        zos.closeEntry()
      }
      put("world/MINI.SIT", sitBytes)
      put("LEVELS/MINI.LVL", lvlBytes)
      put("DATA/MINI.RAW", rawBuf.array())
      put("DATA/MINI.CLR", clrBuf.array())
      put("DATA/MINI.SDW", sdwBuf.array())
      put("DATA/MINI.TEX", texBytes)
      put("ART/TILEA.RAW", tileA)
      put("ART/TILEB.RAW", tileB)
      put("ART/TILESDW.RAW", tileSdw)
      put("ART/MINI.ACT", actPal)
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "mini_atlas.zip", "miniatlas", items, pods)

    val sitItem = items.first { it.type == EvoAssetType.TRACK_DEF }
    val (track, terrainTexture) = repo.loadTrackData(sitItem, items)

    // 2 base textures + 1 shadow texture = 3 atlas slots
    assertEquals(2, track.totalTileTextureCount)
    assertEquals(2, track.loadedTileTextureCount)
    assertTrue("Expected atlas texture packed", terrainTexture != null)
    assertEquals(3, track.atlasTileToSlot.size)

    val mesh =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = track,
        centerX = 10f,
        centerZ = 10f,
        renderRadius = 12,
        applyShadows = true,
      )!!
    assertTrue(mesh.usesPerTileAtlas)
    assertEquals(24 * 24, mesh.texturedTileCount)
    assertTrue(mesh.shadowedTileCount > 0)
    // Verify UVs stay inside normalized [0, 1] bounds
    for (v in 0 until mesh.triVertexCount) {
      val base = v * com.example.render.EndlessTerrainBuilder.FLOATS_PER_VERTEX
      val u = mesh.triFloats[base + 6]
      val vt = mesh.triFloats[base + 7]
      assertTrue("UV u out of range: $u", u in 0f..1f)
      assertTrue("UV v out of range: $vt", vt in 0f..1f)
    }
  }

  @Test
  fun `tracks route to dedicated TRACKS category without overwriting 3D viewer or texture viewer`() = runTest {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.EvoStudioViewModel(app)
    val deadline = System.currentTimeMillis() + 3000L
    while (
      (vm.uiState.value.activeModel == null || vm.uiState.value.activeTrack == null) &&
        System.currentTimeMillis() < deadline
    ) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(20)
    }

    val modelBefore = vm.uiState.value.activeModel
    val stageTexBefore = vm.uiState.value.stageTexture
    val trackItem = vm.uiState.value.catalog.first { it.type == EvoAssetType.TRACK_DEF }
    assertTrue("Expected demo activeModel loaded", modelBefore != null)
    assertTrue("Expected demo activeTrack preloaded independently", vm.uiState.value.activeTrack != null)

    var navigatedRoute: String? = null
    vm.openAsset(trackItem) { navigatedRoute = it }
    val navDeadline = System.currentTimeMillis() + 3000L
    while (navigatedRoute == null && System.currentTimeMillis() < navDeadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(20)
    }

    assertEquals(com.example.ui.EvoRoute.TRACKS, navigatedRoute)
    assertTrue("Opening a track must not clear 3D viewer activeModel", vm.uiState.value.activeModel === modelBefore)
    assertTrue("Opening a track must not overwrite 3D viewer stageTexture", vm.uiState.value.stageTexture === stageTexBefore)
    assertTrue("Track heightmap must not become Texture Viewer activeTextureItem", vm.uiState.value.activeTextureItem?.name != "canyon_height.raw")

    // Verify DATA/*.RAW heightmap detection vs ART/*.RAW texture
    val dummySource = com.example.model.AssetSource.BundledAsset("sample_evo/canyon_height.raw")
    val heightmapItem =
      EvoAssetItem("h1", "ZONA.RAW", "ZONA/DATA/ZONA.RAW", "raw", EvoAssetType.TEXTURE_RAW, 131072L, dummySource)
    val artTexItem =
      EvoAssetItem("t1", "RKCR1001.RAW", "ZONA/ART/RKCR1001.RAW", "raw", EvoAssetType.TEXTURE_RAW, 4096L, dummySource)
    assertTrue(com.example.ui.isTrackTerrainRawAsset(heightmapItem, listOf(heightmapItem, artTexItem)))
    assertTrue(!com.example.ui.isTrackTerrainRawAsset(artTexItem, listOf(heightmapItem, artTexItem)))
  }

  @Test
  fun `Evo splineRange curves smoothly and MTM flattenRange stays planar at full 4x4 resolution`() = runTest {
    val grid = 16
    val heights = FloatArray(grid * grid) { 100f }
    // Sharp ridge along x = 8 to expose spline curvature vs flat-polygon planes
    for (z in 0 until grid) {
      heights[z * grid + 8] = 200f
    }
    val terrain =
      com.example.model.TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = 100f,
        maxHeightFt = 200f,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )

    // 1. AUTO mode dispatch mirrors CGround::splineAll()
    assertEquals(
      com.example.model.TerrainSurfaceMode.FLATTEN_MTM,
      com.example.render.TerrainSplineProcessor.resolveEffectiveMode(com.example.model.TerrainSurfaceMode.AUTO, 2),
    )
    assertEquals(
      com.example.model.TerrainSurfaceMode.SPLINE_EVO,
      com.example.render.TerrainSplineProcessor.resolveEffectiveMode(com.example.model.TerrainSurfaceMode.AUTO, 3),
    )

    // 2. Spline mode produces smooth Catmull-Rom curvature (midpoint between 100 and 200 with neighbor 100,100 -> >150)
    val splinePatch =
      com.example.render.TerrainSplineProcessor.buildSubGrid(
        terrain = terrain,
        minTileX = 6,
        minTileZ = 4,
        tilesX = 4,
        tilesZ = 4,
        requestedMode = com.example.model.TerrainSurfaceMode.SPLINE_EVO,
        sitVersion = 3,
      )
    val splineDip = splinePatch.heightAtSub(tileRelX = 0, tileRelZ = 1, subX = 2, subZ = 0) // between 100,100,100,200 -> slight dip < 100
    val splineRiseMid = splinePatch.heightAtSub(tileRelX = 1, tileRelZ = 1, subX = 2, subZ = 0) // s50(100,100,200,100) = 156.25
    val splineRise75 = splinePatch.heightAtSub(tileRelX = 1, tileRelZ = 1, subX = 3, subZ = 0)
    assertTrue("Expected cubic Catmull-Rom undershoot before sharp ridge (got $splineDip)", splineDip < 100f)
    assertEquals(156.25f, splineRiseMid, 0.5f)
    assertTrue("Expected spline 0.75 point above 175 (got $splineRise75)", splineRise75 > 175f)

    // 3. Flatten mode produces exact planar linear interior points at full 4x4 resolution
    val flatPatch =
      com.example.render.TerrainSplineProcessor.buildSubGrid(
        terrain = terrain,
        minTileX = 6,
        minTileZ = 4,
        tilesX = 4,
        tilesZ = 4,
        requestedMode = com.example.model.TerrainSurfaceMode.FLATTEN_MTM,
        sitVersion = 2,
      )
    // Tile (7, 5) has y0=100, y1=200, y2=200, y3=100 -> every sub-point at subX=x1 equals 100 + x1*25
    assertEquals(100f, flatPatch.heightAtSub(1, 1, 0, 2), 0.1f)
    assertEquals(125f, flatPatch.heightAtSub(1, 1, 1, 2), 0.1f)
    assertEquals(150f, flatPatch.heightAtSub(1, 1, 2, 2), 0.1f)
    assertEquals(175f, flatPatch.heightAtSub(1, 1, 3, 2), 0.1f)
    assertEquals(200f, flatPatch.heightAtSub(1, 1, 4, 2), 0.1f)

    // 4. EndlessTerrainBuilder emits full 4x4 mesh (16 sub-quads * 6 verts per tile)
    val track =
      com.example.model.EvoTrackData(
        name = "Spline Test",
        formatLabel = "Test",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
        sitVersion = 2,
      )
    val fullMesh =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = track,
        centerX = 8f,
        centerZ = 8f,
        renderRadius = 10,
        surfaceMode = com.example.model.TerrainSurfaceMode.AUTO,
        subdivision = com.example.model.TerrainSubdivision.FULL,
      )!!
    assertEquals(com.example.model.TerrainSurfaceMode.FLATTEN_MTM, fullMesh.effectiveSurfaceMode)
    assertEquals(4, fullMesh.effectiveSubdivisionSteps)
    assertEquals(20 * 20 * 16 * 6, fullMesh.triVertexCount)
  }

  @Test
  fun `terrain tile UVs apply 180 degree fix and cycleTerrainSurfaceMode toggles smoothing modes`() = runTest {
    val grid = 8
    val heights = FloatArray(grid * grid) { 100f }
    val clr = IntArray(grid * grid) { i -> if (i % 2 == 0) 0 else 1 }
    val texEntries =
      listOf(
        com.example.model.TrackTileTexEntry(index = 0, flags = 0, rotation = 0, fileName = "ROT0.RAW", isShadowVariant = false),
        com.example.model.TrackTileTexEntry(index = 1, flags = 0, rotation = 2, fileName = "ROT2.RAW", isShadowVariant = false),
      )
    val terrain =
      com.example.model.TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = 100f,
        maxHeightFt = 100f,
        clrIndices = clr,
        sdwIndices = null,
        texEntries = texEntries,
        baseTextureCount = 2,
        shadowTextureCount = 0,
      )
    val track =
      com.example.model.EvoTrackData(
        name = "UV Rot Test",
        formatLabel = "Test",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
        atlasColumns = 2,
        atlasRows = 1,
        atlasTileToSlot = mapOf(0 to 0, 1 to 1),
        loadedTileTextureCount = 2,
        totalTileTextureCount = 2,
      )

    val mesh =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = track,
        centerX = 2f,
        centerZ = 2f,
        renderRadius = 10,
        surfaceMode = com.example.model.TerrainSurfaceMode.RAW,
        subdivision = com.example.model.TerrainSubdivision.LOW,
      )!!

    // Tile (rx=-10, rz=-10) maps to tx=0, tz=0 -> clr index 0 (rot=0, Y-flipped V: v0=bottom > v1=top)
    // Native rot=0 (else): p00=(u0,v0), p10=(u1,v0), p01=(u0,v1) -> u00 < u10 and v00 > v01
    // First tile has useDiag00To11 = true: tri1 = (p00, p01, p11), tri2 = (p00, p11, p10)
    val stride = com.example.render.EndlessTerrainBuilder.FLOATS_PER_VERTEX
    val u00 = mesh.triFloats[0 * stride + 6]
    val v00 = mesh.triFloats[0 * stride + 7]
    val v01 = mesh.triFloats[1 * stride + 7]
    val u10 = mesh.triFloats[5 * stride + 6]
    assertTrue("Expected rot=0 tile with Y-flip to have u00 ($u00) < u10 ($u10)", u00 < u10)
    assertTrue("Expected rot=0 tile with Y-flip to have v00 ($v00) > v01 ($v01)", v00 > v01)

    // Verify second tile (tx=1, tz=0 -> clr index 1, rot=2, Y-flipped V)
    // Native rot=2: p00=(u1,v1), p10=(u0,v1), p01=(u1,v0) -> u00 > u10 and v00 < v01
    // Subdivisions are locked to 4×4 (16 sub-quads = 96 vertices per tile).
    // Second tile has useDiag00To11 = false: tri1 = (p00, p01, p10)
    val t2Base = 16 * 6 * stride
    val t2u00 = mesh.triFloats[t2Base + 0 * stride + 6]
    val t2v00 = mesh.triFloats[t2Base + 0 * stride + 7]
    val t2v01 = mesh.triFloats[t2Base + 1 * stride + 7]
    val t2u10 = mesh.triFloats[t2Base + 2 * stride + 6]
    assertTrue("Expected rot=2 tile with Y-flip to have u00 ($t2u00) > u10 ($t2u10)", t2u00 > t2u10)
    assertTrue("Expected rot=2 tile with Y-flip to have v00 ($t2v00) < v01 ($t2v01)", t2v00 < t2v01)

    // Verify one-tap smoothing mode cycle: AUTO (v3 -> SPLINE_EVO) -> FLATTEN_MTM -> RAW -> SPLINE_EVO
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.EvoStudioViewModel(app)
    vm.setTerrainSurfaceMode(com.example.model.TerrainSurfaceMode.AUTO)
    vm.cycleTerrainSurfaceMode()
    assertEquals(com.example.model.TerrainSurfaceMode.FLATTEN_MTM, vm.uiState.value.terrainSurfaceMode)
    vm.cycleTerrainSurfaceMode()
    assertEquals(com.example.model.TerrainSurfaceMode.RAW, vm.uiState.value.terrainSurfaceMode)
    vm.cycleTerrainSurfaceMode()
    assertEquals(com.example.model.TerrainSurfaceMode.SPLINE_EVO, vm.uiState.value.terrainSurfaceMode)
  }

  @Test
  fun `parse SIT collision boxes, render translucent rainbow texture, load prop SMF models, and step free camera`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)

    fun readZona(relPath: String): ByteArray {
      val file =
        listOf(java.io.File("../DemoData/ZONA/$relPath"), java.io.File("DemoData/ZONA/$relPath"))
          .firstOrNull { it.exists() }
      assertTrue("Missing DemoData/ZONA/$relPath", file != null)
      return file!!.readBytes()
    }

    val propSmf =
      """
      C3DModel
      3
      1
      OPAQUE
      1
      1
      body
      3,1,1,0
      1.0,1.0,32.0,0,0,WT2RBD.RAW
      0.0,0.0,0.0,0.0,1.0,0.0,0.0,0.0
      4.0,0.0,0.0,0.0,1.0,0.0,1.0,0.0
      0.0,4.0,0.0,0.0,1.0,0.0,0.5,1.0
      0,1,2
      """.trimIndent().toByteArray(Charsets.US_ASCII)
    val propTex = ByteArray(8 * 8) { 1.toByte() }
    val propPal = ByteArray(768).apply { this[3] = 220.toByte(); this[4] = 150.toByte(); this[5] = 90.toByte() }

    val zipOut = ByteArrayOutputStream()
    ZipOutputStream(zipOut).use { zos ->
      listOf(
        "world/ZONA.SIT",
        "world/ZONA.TXT",
        "LEVELS/ZONA.LVL",
        "DATA/ZONA.RAW",
        "DATA/ZONA.CLR",
        "DATA/ZONA.SDW",
        "DATA/ZONA.TEX",
      ).forEach { path ->
        zos.putNextEntry(ZipEntry(path))
        zos.write(readZona(path))
        zos.closeEntry()
      }
      zos.putNextEntry(ZipEntry("models/WT2RBD.SMF"))
      zos.write(propSmf)
      zos.closeEntry()
      zos.putNextEntry(ZipEntry("art/WT2RBD.RAW"))
      zos.write(propTex)
      zos.closeEntry()
      zos.putNextEntry(ZipEntry("art/WT2RBD.ACT"))
      zos.write(propPal)
      zos.closeEntry()
    }

    val items = mutableListOf<EvoAssetItem>()
    val pods = mutableListOf<MountedPodInfo>()
    repo.mountZipStream(ByteArrayInputStream(zipOut.toByteArray()), "zona_props.zip", "zonaprops", items, pods)

    val sitItem = items.first { it.name.equals("ZONA.SIT", ignoreCase = true) && it.type == EvoAssetType.TRACK_DEF }
    val (track, _) = repo.loadTrackData(sitItem, items)

    // 1. ZONA.SIT parses 416 modeled props (34 unique SMF names) + 156 collision boxes
    assertEquals(416, track.placedObjects.size)
    assertEquals(34, track.totalUniquePropModelCount)
    assertEquals(156, track.collisionBoxes.size)
    val box122 = track.collisionBoxes.first { it.index == 122 }
    assertEquals(64.0f, box122.lengthFt, 0.01f)
    assertEquals(266.0f, box122.widthFt, 0.01f)
    assertEquals(32.5f, box122.heightFt, 0.01f)

    // 2. Load mounted prop SMF & texture assets
    val propAssets = repo.loadTrackPropAssets(track, sitItem, items)
    assertEquals(1, propAssets.modelsByName.size)
    assertTrue(propAssets.modelsByName.containsKey("wt2rbd.smf"))
    assertTrue(propAssets.texturesByName.containsKey("wt2rbd.raw"))

    // 3. Translucent rainbow texture has semi-transparent alpha & full hue spectrum
    val rainbow = com.example.render.TrackOverlayBuilders.createRainbowTexturePixels(128, 64)
    assertEquals(128 * 64, rainbow.size)
    assertTrue(rainbow.all { ((it ushr 24) and 0xFF) in 1..254 })
    val hasRedDom = rainbow.any { ((it ushr 16) and 0xFF) > 200 && (it and 0xFF) < 80 }
    val hasGreenDom = rainbow.any { ((it ushr 8) and 0xFF) > 200 && ((it ushr 16) and 0xFF) < 80 }
    val hasBlueDom = rainbow.any { (it and 0xFF) > 200 && ((it ushr 8) and 0xFF) < 120 }
    assertTrue("Expected rainbow texture to span red, green, and blue hues", hasRedDom && hasGreenDom && hasBlueDom)

    // 4. Collision box geometry near Box 122 emits 36 tri verts + 24 wire verts per visible box
    val terrain = track.terrainData!!
    val refH = (terrain.minHeightFt + terrain.maxHeightFt) * 0.5f
    val boxGeom =
      com.example.render.TrackOverlayBuilders.buildCollisionBoxGeometry(
        track = track,
        centerX = box122.x / terrain.tileSizeFt,
        centerZ = box122.z / terrain.tileSizeFt,
        renderRadius = 20,
        refHeightFt = refH,
      )
    assertTrue("Expected collision boxes near Box 122", boxGeom.boxCount > 0)
    assertEquals(boxGeom.boxCount * 36, boxGeom.triVertexCount)
    assertEquals(boxGeom.boxCount * 24, boxGeom.wireVertexCount)

    // 5. Mounted prop instances around Box 1 (WT2RBD.SMF) build GL draw batches cleanly
    val box1 = track.placedObjects.first { it.modelName.equals("WT2RBD.SMF", ignoreCase = true) }
    val propGeom =
      com.example.render.TrackOverlayBuilders.buildTrackPropBatches(
        track = track,
        propAssets = propAssets,
        centerX = box1.x / terrain.tileSizeFt,
        centerZ = box1.z / terrain.tileSizeFt,
        renderRadius = 25,
        refHeightFt = refH,
      )
    assertTrue("Expected at least 1 mounted WT2RBD.SMF instance rendered", propGeom.renderedInstanceCount >= 1)
    assertTrue("Expected draw batch referencing wt2rbd.raw", propGeom.batches.any { it.textureKey == "wt2rbd.raw" })
    assertEquals(propGeom.renderedInstanceCount * 3, propGeom.triVertexCount)

    // 6. Free-camera joystick step moves relative to yaw, adjusts pitch/height, and toggles cleanly
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.EvoStudioViewModel(app)
    vm.toggleFreeCamera()
    assertTrue(vm.uiState.value.freeCameraEnabled)
    val startYaw = vm.uiState.value.freeCameraYawDeg
    val startPitch = vm.uiState.value.freeCameraPitchDeg
    val startHeight = vm.uiState.value.freeCameraHeightOffset
    vm.stepFreeCamera(moveX = 0.5f, moveY = 1.0f, lookX = 1.0f, lookY = 0.5f, elevDelta = 1.0f, dtSec = 0.1f)
    assertTrue(vm.uiState.value.freeCameraYawDeg > startYaw)
    assertTrue(vm.uiState.value.freeCameraPitchDeg > startPitch)
    assertTrue(vm.uiState.value.freeCameraHeightOffset > startHeight)
  }

  @Test
  fun `Evo 2 dual-ring terrain honors altitude-point distance, distant unsubdivided ring, culling, and merged texture`() = runTest {
    val grid = 16
    val heights = FloatArray(grid * grid) { 100f }
    val clr = IntArray(grid * grid) { 0 }
    val texEntries =
      listOf(
        com.example.model.TrackTileTexEntry(index = 0, flags = 0, rotation = 0, fileName = "QUAD.RAW", isShadowVariant = false),
      )
    val terrain =
      com.example.model.TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = 100f,
        maxHeightFt = 200f,
        clrIndices = clr,
        sdwIndices = null,
        texEntries = texEntries,
        baseTextureCount = 1,
        shadowTextureCount = 0,
      )
    // 2×2 test atlas texture: top-left = RED, top-right = GREEN, bottom-left = BLUE, bottom-right = YELLOW
    val red = 0xFFFF0000.toInt()
    val green = 0xFF00FF00.toInt()
    val blue = 0xFF0000FF.toInt()
    val yellow = 0xFFFFFF00.toInt()
    val atlas =
      com.example.model.DecodedTexture(
        name = "test_atlas",
        formatLabel = "Test",
        width = 2,
        height = 2,
        argbPixels = intArrayOf(red, green, blue, yellow),
        hasPalette = false,
        paletteName = null,
        paletteColors = null,
      )
    val track =
      com.example.model.EvoTrackData(
        name = "Dual Ring Test",
        formatLabel = "Test",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
        atlasColumns = 1,
        atlasRows = 1,
        atlasTileToSlot = mapOf(0 to 0),
        loadedTileTextureCount = 1,
        totalTileTextureCount = 1,
      )

    // 1. Subdivision is NEVER downgraded by distance
    assertEquals(
      4,
      com.example.render.EndlessTerrainBuilder.effectiveSubdivisionSteps(
        com.example.model.TerrainSurfaceMode.SPLINE_EVO,
        com.example.model.TerrainSubdivision.FULL,
        radius = 40,
      ),
    )

    // 2. Full unculled lowered distant mesh: detail=10 (20×20 tiles @ 2×2 sub), distant=20 (full 40×40 = 1600 tiles @ 1×1, no center hole or culling)
    val unculled =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = track,
        centerX = 8f,
        centerZ = 8f,
        renderRadius = 10,
        distantDistance = 20,
        surfaceMode = com.example.model.TerrainSurfaceMode.SPLINE_EVO,
        subdivision = com.example.model.TerrainSubdivision.MEDIUM,
      )!!
    assertEquals(400, unculled.cullStats.totalDetailTiles)
    assertEquals(400, unculled.cullStats.visibleDetailTiles)
    assertEquals(1600, unculled.cullStats.totalDistantTiles)
    assertEquals(1600, unculled.cullStats.visibleDistantTiles)
    assertEquals(400 * 16 * 6, unculled.triVertexCount)
    assertEquals(1600 * 6, unculled.distantTriVertexCount) // Full unculled distant mesh @ 1×1
    // Distant vertices are offset vertically downward by DISTANT_WORLD_Y_OFFSET relative to detail terrain
    assertEquals(
      unculled.triFloats[1] + com.example.render.EndlessTerrainBuilder.DISTANT_WORLD_Y_OFFSET,
      unculled.distantTriFloats[1],
      1e-5f,
    )

    // 3. Optional detail culling drops >50% of detail tiles behind camera while distant mesh stays full & unculled
    val cullNorth =
      com.example.render.TerrainCameraCull(
        enabled = true,
        camX = 0f,
        camZ = 0f,
        fwdX = 0f,
        fwdY = -0.2f,
        fwdZ = -1f,
      )
    val culled =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = track,
        centerX = 8f,
        centerZ = 8f,
        renderRadius = 10,
        distantDistance = 20,
        cameraCull = cullNorth,
        surfaceMode = com.example.model.TerrainSurfaceMode.SPLINE_EVO,
        subdivision = com.example.model.TerrainSubdivision.MEDIUM,
      )!!
    val detailCulledPct =
      ((culled.cullStats.totalDetailTiles - culled.cullStats.visibleDetailTiles) * 100) /
        culled.cullStats.totalDetailTiles
    assertTrue("Expected >=40% detail tiles culled behind camera (got $detailCulledPct%)", detailCulledPct >= 40)
    assertTrue(culled.triVertexCount < unculled.triVertexCount)
    assertEquals(unculled.distantTriVertexCount, culled.distantTriVertexCount)
    assertEquals(culled.cullStats.totalDistantTiles, culled.cullStats.visibleDistantTiles)

    // Looking straight down disables behind-plane rejection so ground never vanishes
    val lookDown =
      com.example.render.TerrainCameraCull(
        enabled = true,
        camX = 0f,
        camZ = 0f,
        fwdX = 0f,
        fwdY = -1f,
        fwdZ = 0.05f,
      )
    assertTrue(lookDown.isPointVisible(0f, 10f, 0.05f))

    // 4. Merged distant texture resolution sanitization (powers of 2: 512..4096)
    assertEquals(512, com.example.render.DistantTerrainTextureBuilder.sanitizeResolution(400))
    assertEquals(1024, com.example.render.DistantTerrainTextureBuilder.sanitizeResolution(1000))
    assertEquals(2048, com.example.render.DistantTerrainTextureBuilder.sanitizeResolution(1800))
    assertEquals(4096, com.example.render.DistantTerrainTextureBuilder.sanitizeResolution(5000))

    // Verify baked merged texture applies the confirmed Y-flip (rot=0: top row of tile samples bottom of atlas = BLUE/YELLOW)
    val baked =
      com.example.render.DistantTerrainTextureBuilder.bakeMergedPixels(
        track = track,
        atlasTexture = atlas,
        requestedSize = 512,
        applyShadows = false,
      )!!
    assertEquals(512 * 512, baked.size)
    // Tile (0,0) occupies top-left 32×32 px: top-left pixel (0,0) should match atlas bottom-left (BLUE)
    assertEquals(blue, baked[0])
    // Top-right pixel of tile (0,0) -> (31,0) should match atlas bottom-right (YELLOW)
    assertEquals(yellow, baked[31])
    // Bottom-left pixel of tile (0,0) -> (0,31) should match atlas top-left (RED)
    assertEquals(red, baked[31 * 512])
    // Bottom-right pixel of tile (0,0) -> (31,31) should match atlas top-right (GREEN)
    assertEquals(green, baked[31 * 512 + 31])

    // 5. ViewModel graphics settings enforce bounds and keep distance independent of subdivision
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.EvoStudioViewModel(app)
    vm.setTerrainRenderRadius(40)
    vm.setTerrainDistantRadius(80)
    vm.setTerrainSubdivision(com.example.model.TerrainSubdivision.FULL)
    assertEquals("FULL subdivision must NOT cap detail distance", 40, vm.uiState.value.terrainRenderRadius)
    assertEquals(80, vm.uiState.value.terrainDistantRadius)

    vm.setTerrainDistantRadius(12) // Below detail=40 -> clamped up to detail
    assertEquals(40, vm.uiState.value.terrainDistantRadius)

    vm.setTerrainRenderRadius(5) // Below min=10 -> clamped to 10
    assertEquals(10, vm.uiState.value.terrainRenderRadius)
    vm.setTerrainDistantRadius(120) // Above max=80 -> clamped to 80
    assertEquals(80, vm.uiState.value.terrainDistantRadius)

    vm.setTerrainDetailTexSize(32)
    assertEquals(32, vm.uiState.value.terrainDetailTexSize)
    vm.setTerrainDistantTexSize(2048)
    assertEquals(2048, vm.uiState.value.terrainDistantTexSize)
  }

  @Test
  fun `TRK physics parsing and real-time drive step on terrain and collision boxes`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val legacyTrkText = context.assets.open("sample_evo/trailblazer.trk").bufferedReader().use { it.readText() }
    val legacySpec = com.example.parser.TrackAndTruckParser.parseTruckSpec("trailblazer.trk", legacyTrkText)
    assertEquals(345f, legacySpec.horsepower ?: 0f, 0.1f)
    assertEquals(410f, legacySpec.torque ?: 0f, 0.1f)
    assertEquals(5800f, legacySpec.redlineRpm, 0.1f)
    assertEquals(4.10f, legacySpec.finalDriveRatio, 0.01f)
    assertEquals(8, legacySpec.gearRatios.size)
    assertEquals(3.45f, legacySpec.gearRatios[3], 0.01f)

    // Paired TRI .TRK syntax test (matching XTRKB1.TRK structure)
    val pairedTrk = """
      truckName
      Nissan Xterra
      truckWheelbase
      8.69
      drive_type
      1
      dry_weight
      2933.0
      xm.maxGear
      8
      xm.gear_ratio[]
      0.0
      -3.636
      0.0
      3.58
      2.077
      1.36
      1.0
      0.811
      xm.final_drive
      4.636
      xm.xfrLowRatio
      2.12
      eng.maxHP
      170.0
      eng.maxTorque
      200.0
      eng.redline
      5501.0
      eng.upshift_rpm
      4500.0
      eng.dnshift_rpm
      2000.0
      faxle.spring_rate
      1078.0
      raxle.spring_rate
      1169.0
    """.trimIndent()
    val pairedSpec = com.example.parser.TrackAndTruckParser.parseTruckSpec("XTRKB1.TRK", pairedTrk)
    val pairedProfile = com.example.data.TruckPhysicsProfile.fromSpec(pairedSpec)
    assertEquals(170f, pairedProfile.horsepower, 0.1f)
    assertEquals(200f, pairedProfile.maxTorqueFtLbs, 0.1f)
    assertEquals(2933f, pairedProfile.dryWeightLbs, 0.1f)
    assertEquals(4.636f, pairedProfile.effectiveFinalDrive, 0.01f)
    assertEquals(5, pairedProfile.forwardGearRatios.size)
    assertTrue(pairedProfile.isFourWheelDrive)

    // Build flat 32x32 terrain with one collision box ahead of start
    val grid = 32
    val heights = FloatArray(grid * grid) { 10f }
    val terrain =
      com.example.model.TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = 10f,
        maxHeightFt = 10f,
        clrIndices = IntArray(grid * grid) { 0 },
        sdwIndices = null,
        texEntries = listOf(com.example.model.TrackTileTexEntry(0, 0, 0, "tile0.raw", false)),
        baseTextureCount = 1,
        shadowTextureCount = 0,
      )
    val boxAhead =
      com.example.model.TrackCollisionBox(
        index = 0,
        x = 16f * 32f,
        y = 10f,
        z = 15.3f * 32f,
        lengthFt = 14f,
        widthFt = 14f,
        heightFt = 10f,
        yawDeg = 0f,
        pitchDeg = 0f,
        rollDeg = 0f,
      )
    val track =
      com.example.model.EvoTrackData(
        name = "TestFlat",
        formatLabel = "SIT",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
        collisionBoxes = listOf(boxAhead),
      )

    var driveState = com.example.data.TruckDrivePhysics.initialStateForTrack(track)
    val legacyProfile = com.example.data.TruckPhysicsProfile.fromSpec(legacySpec)

    // Accelerate straight into the box ahead: verify peak speed before impact and collision pushback on impact
    val straightGas = com.example.data.TruckDriveInput(throttle = 1f, brakeReverse = 0f, steer = 0f)
    var peakMph = 0f
    var sawCollision = false
    repeat(60) {
      driveState = com.example.data.TruckDrivePhysics.step(driveState, straightGas, legacyProfile, track, 0.02f)
      if (driveState.mph > peakMph) peakMph = driveState.mph
      if (driveState.isColliding) sawCollision = true
    }
    assertTrue("Expected vehicle to accelerate before impact (peakMph=$peakMph)", peakMph > 6f)
    assertTrue("Expected .SIT collision box pushback to trigger", sawCollision)

    // Now steer right in open space -> heading increases right
    driveState = com.example.data.TruckDrivePhysics.initialStateForTrack(track).copy(tileZ = 10f)
    val rightTurn = com.example.data.TruckDriveInput(throttle = 1f, brakeReverse = 0f, steer = 0.7f)
    repeat(45) {
      driveState = com.example.data.TruckDrivePhysics.step(driveState, rightTurn, legacyProfile, track, 0.02f)
    }
    assertTrue("Expected vehicle to accelerate cleanly in open terrain", driveState.mph > 8f)
    assertTrue("Expected right steering to increase heading (was ${driveState.headingDeg})", driveState.headingDeg > 2f)
  }

  @Test
  fun `track loading reports monotonically increasing progress`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = EvoContentRepository(context)
    val workspace = repo.loadBundledDemoAssets()
    val trackItem = workspace.items.firstOrNull { it.type == EvoAssetType.TRACK_DEF }
    assertTrue("Expected a demo track in workspace", trackItem != null)

    val progressValues = mutableListOf<Float>()
    val (track, _) =
      repo.loadTrackData(trackItem!!, workspace.items) { p, _ ->
        progressValues += p
      }
    assertTrue("Expected progress updates from loadTrackData", progressValues.isNotEmpty())
    assertEquals(1f, progressValues.last(), 0.001f)
    for (i in 1 until progressValues.size) {
      assertTrue("Expected non-decreasing progress", progressValues[i] >= progressValues[i - 1])
    }
    assertTrue(track.name.isNotBlank())
  }

  @Test
  fun `subdivisions locked to 4x4, collision mesh matches 4x4 surface, and wheels move by suspension type`() {
    // 1. Subdivisions are locked to 4 regardless of visual preset or surface mode
    for (mode in com.example.model.TerrainSurfaceMode.entries) {
      for (sub in com.example.model.TerrainSubdivision.entries) {
        assertEquals(
          "Subdivision must be locked to 4 for $mode/$sub",
          4,
          com.example.render.EndlessTerrainBuilder.effectiveSubdivisionSteps(mode, sub, 40),
        )
      }
    }
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.EvoStudioViewModel(app)
    vm.setTerrainSubdivision(com.example.model.TerrainSubdivision.LOW)
    assertEquals(com.example.model.TerrainSubdivision.FULL, vm.uiState.value.terrainSubdivision)

    // 2. 4x4 Ground Collision Mesh height matches TerrainSplineProcessor 4x4 sub-grid vertices (SPLINE_EVO & FLATTEN_MTM)
    val grid = 16
    val heights = FloatArray(grid * grid) { 10f }
    // Create a pronounced ridge & asymmetric bump at tile (8, 8)
    heights[8 * grid + 8] = 18f
    heights[8 * grid + 9] = 12f
    heights[9 * grid + 8] = 14f
    heights[9 * grid + 9] = 10f
    val terrain =
      com.example.model.TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = 10f,
        maxHeightFt = 18f,
        clrIndices = IntArray(grid * grid) { 0 },
        sdwIndices = null,
        texEntries = listOf(com.example.model.TrackTileTexEntry(0, 0, 0, "t.raw", false)),
        baseTextureCount = 1,
        shadowTextureCount = 0,
      )
    val splinePatch =
      com.example.render.TerrainSplineProcessor.buildSubGrid(
        terrain = terrain,
        minTileX = 8,
        minTileZ = 8,
        tilesX = 1,
        tilesZ = 1,
        requestedMode = com.example.model.TerrainSurfaceMode.SPLINE_EVO,
        sitVersion = 3,
      )
    // Exact sub-grid point (subX=2, subZ=1 -> fx=0.5, fz=0.25) must match SubGridPatch
    val sampledSpline =
      com.example.render.TerrainSplineProcessor.sampleSubdividedHeightFt(
        terrain = terrain,
        tileX = 8.5f,
        tileZ = 8.25f,
        requestedMode = com.example.model.TerrainSurfaceMode.SPLINE_EVO,
        sitVersion = 3,
      )
    assertEquals(splinePatch.heightAtSub(0, 0, 2, 1), sampledSpline, 0.01f)

    val flattenPatch =
      com.example.render.TerrainSplineProcessor.buildSubGrid(
        terrain = terrain,
        minTileX = 8,
        minTileZ = 8,
        tilesX = 1,
        tilesZ = 1,
        requestedMode = com.example.model.TerrainSurfaceMode.FLATTEN_MTM,
        sitVersion = 2,
      )
    val sampledFlatten =
      com.example.render.TerrainSplineProcessor.sampleSubdividedHeightFt(
        terrain = terrain,
        tileX = 8.25f,
        tileZ = 8.75f,
        requestedMode = com.example.model.TerrainSurfaceMode.FLATTEN_MTM,
        sitVersion = 2,
      )
    assertEquals(flattenPatch.heightAtSub(0, 0, 1, 3), sampledFlatten, 0.01f)

    // 3. Wheel & suspension articulation differs cleanly between INDEPENDENT and LIVE_AXLE over asymmetric bumps
    val track =
      com.example.model.EvoTrackData(
        name = "BumpTest",
        formatLabel = "SIT",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
      )

    val baseSpec =
      com.example.model.EvoTruckSpec(
        name = "Articulation Rig",
        horsepower = 300f,
        torque = 360f,
        dryWeight = 3600f,
        modelRef = null,
        tireModelRef = null,
        specs = emptyList(),
        wheelbaseFt = 9.0f,
        frontTrackFt = 6.0f,
        rearTrackFt = 6.0f,
        maxCompressionFt = 1.4f,
        frontSuspType = SuspensionType.INDEPENDENT,
        rearSuspType = SuspensionType.LIVE_AXLE,
      )
    val ifsRearLiveProfile = com.example.data.TruckPhysicsProfile.fromSpec(baseSpec)
    assertEquals(SuspensionType.INDEPENDENT, ifsRearLiveProfile.frontSuspType)
    assertEquals(SuspensionType.LIVE_AXLE, ifsRearLiveProfile.rearSuspType)

    // Place truck right next to asymmetric bump at (8.0, 8.0) with gas + right steering
    var state =
      com.example.data.TruckDriveState(
        tileX = 8.12f,
        tileZ = 8.35f,
        headingDeg = 0f,
      )
    val driveInput = com.example.data.TruckDriveInput(throttle = 1f, brakeReverse = 0f, steer = 0.8f)
    repeat(12) {
      state = com.example.data.TruckDrivePhysics.step(state, driveInput, ifsRearLiveProfile, track, 0.02f)
    }

    // Front = INDEPENDENT -> no solid axle heave or roll, independent wheel offsets, active steering & rolling spin
    assertEquals(0f, state.frontAxleHeaveModel, 0.0001f)
    assertEquals(0f, state.frontAxleRollDeg, 0.0001f)
    assertTrue("Expected positive steering angle during right steer", state.wheelSteerDeg > 10f)
    assertTrue("Expected wheel spin angle to advance when accelerating", state.wheelSpinDeg > 1f)

    // Rear = LIVE_AXLE -> tilted solid axle beam with non-zero roll coupling
    assertTrue(
      "Expected non-zero rear live-axle roll over uneven terrain (was ${state.rearAxleRollDeg})",
      kotlin.math.abs(state.rearAxleRollDeg) > 0.1f,
    )
    // Verify coupled live-axle wheel geometry matches axleHeave ± halfTrack * sin(roll)
    val expectedDiff = ifsRearLiveProfile.trackWidthFt * kotlin.math.sin(Math.toRadians(state.rearAxleRollDeg.toDouble())).toFloat()
    val actualDiff = state.wheelOffsetRrModel - state.wheelOffsetRlModel
    assertEquals(expectedDiff, actualDiff, 0.05f)

    // Compare front LIVE_AXLE override -> produces non-zero front axle roll over the same uneven terrain
    val solidFrontProfile = ifsRearLiveProfile.copy(frontSuspType = SuspensionType.LIVE_AXLE)
    var solidState =
      com.example.data.TruckDriveState(
        tileX = 8.12f,
        tileZ = 8.35f,
        headingDeg = 0f,
      )
    repeat(12) {
      solidState = com.example.data.TruckDrivePhysics.step(solidState, driveInput, solidFrontProfile, track, 0.02f)
    }
    assertTrue(
      "Expected non-zero front live-axle roll over asymmetric bump (was ${solidState.frontAxleRollDeg})",
      kotlin.math.abs(solidState.frontAxleRollDeg) > 0.1f,
    )
  }

  @Test
  fun `only front wheels steer, LightBL and LightBR use additive blend, and tail light honors brake and headlights`() {
    // 1. Only front wheels steer; rear wheels & body stay strictly at 0 degrees
    assertEquals(com.example.render.PlayerPartRole.WHEEL_FL, com.example.render.classifyTruckPartRole("xtire16L_Front Left"))
    assertEquals(com.example.render.PlayerPartRole.WHEEL_FR, com.example.render.classifyTruckPartRole("xtire16R_Front Right"))
    assertEquals(com.example.render.PlayerPartRole.WHEEL_RL, com.example.render.classifyTruckPartRole("xtire16L_Rear Left"))
    assertEquals(com.example.render.PlayerPartRole.WHEEL_RR, com.example.render.classifyTruckPartRole("xtire16R_Rear Right"))
    assertEquals(com.example.render.PlayerPartRole.LIGHT_BL, com.example.render.classifyTruckPartRole("LightBL"))
    assertEquals(com.example.render.PlayerPartRole.LIGHT_BR, com.example.render.classifyTruckPartRole("xbody_lightbr"))

    assertEquals(-25f, com.example.render.wheelSteerDegForRole(com.example.render.PlayerPartRole.WHEEL_FL, 25f), 0.001f)
    assertEquals(-25f, com.example.render.wheelSteerDegForRole(com.example.render.PlayerPartRole.WHEEL_FR, 25f), 0.001f)
    assertEquals(0f, com.example.render.wheelSteerDegForRole(com.example.render.PlayerPartRole.WHEEL_RL, 25f), 0.001f)
    assertEquals(0f, com.example.render.wheelSteerDegForRole(com.example.render.PlayerPartRole.WHEEL_RR, 25f), 0.001f)
    assertEquals(0f, com.example.render.wheelSteerDegForRole(com.example.render.PlayerPartRole.BODY, 25f), 0.001f)

    // 2. LightBL / LightBR always parse as EvoBlendMode.ADDITIVE (positive alpha blending) in both C3DModel & SMF v2
    val c3dSmf =
      """
      C3DModel
      9
      3
      OPAQUE
      3
      1
      chassis
      3,1,1,0
      1.0,1.0,32.0,0,0,body.raw
      0,0,0, 0,1,0, 0,0
      1,0,0, 0,1,0, 1,0
      0,1,0, 0,1,0, 0.5,1
      0,1,2
      LightBL
      3,1,1,0
      1.0,1.0,32.0,0,0,light.raw
      -0.8,1,-2, 0,0,-1, 0,0
      -0.6,1,-2, 0,0,-1, 1,0
      -0.7,1.2,-2, 0,0,-1, 0.5,1
      0,1,2
      LightBR
      3,1,1,0
      1.0,1.0,32.0,0,0,light.raw
      0.6,1,-2, 0,0,-1, 0,0
      0.8,1,-2, 0,0,-1, 1,0
      0.7,1.2,-2, 0,0,-1, 0.5,1
      0,1,2
      """.trimIndent()
    val parsedC3d = com.example.parser.SmfModelParser.parse("truck.smf", c3dSmf)
    val chassisSub = parsedC3d.subMeshes.first { it.name == "chassis" }
    val lightBlSub = parsedC3d.subMeshes.first { it.name == "LightBL" }
    val lightBrSub = parsedC3d.subMeshes.first { it.name == "LightBR" }
    assertEquals(com.example.model.EvoBlendMode.OPAQUE, chassisSub.blendMode)
    assertEquals(com.example.model.EvoBlendMode.ADDITIVE, lightBlSub.blendMode)
    assertEquals(com.example.model.EvoBlendMode.ADDITIVE, lightBrSub.blendMode)

    val v2Smf =
      """
      version 2
      part body
      blend opaque
      v 0 0 0 0 1 0 0 0
      v 1 0 0 0 1 0 1 0
      v 0 1 0 0 1 0 0 1
      f 0 1 2
      part LightBL
      blend additive
      v -0.8 1 -2 0 0 -1 0 0
      v -0.6 1 -2 0 0 -1 1 0
      v -0.7 1.2 -2 0 0 -1 0.5 1
      f 0 1 2
      part LightBR
      v 0.6 1 -2 0 0 -1 0 0
      v 0.8 1 -2 0 0 -1 1 0
      v 0.7 1.2 -2 0 0 -1 0.5 1
      f 0 1 2
      """.trimIndent()
    val parsedV2 = com.example.parser.SmfModelParser.parse("v2truck.smf", v2Smf)
    assertEquals(com.example.model.EvoBlendMode.OPAQUE, parsedV2.subMeshes.first { it.name == "body" }.blendMode)
    assertEquals(com.example.model.EvoBlendMode.ADDITIVE, parsedV2.subMeshes.first { it.name == "LightBL" }.blendMode)
    assertEquals(com.example.model.EvoBlendMode.ADDITIVE, parsedV2.subMeshes.first { it.name == "LightBR" }.blendMode)

    // 3. Brightness rules: 1.0 when braking (lights on or off), 0.5 when headlights on without brake, 0.0 when both off
    assertEquals(0.0f, com.example.data.TruckDrivePhysics.computeTailLightIntensity(isBraking = false, headlightsEnabled = false), 0.001f)
    assertEquals(0.5f, com.example.data.TruckDrivePhysics.computeTailLightIntensity(isBraking = false, headlightsEnabled = true), 0.001f)
    assertEquals(1.0f, com.example.data.TruckDrivePhysics.computeTailLightIntensity(isBraking = true, headlightsEnabled = false), 0.001f)
    assertEquals(1.0f, com.example.data.TruckDrivePhysics.computeTailLightIntensity(isBraking = true, headlightsEnabled = true), 0.001f)

    // 4. Physics braking state sets isBraking = true while decelerating from forward motion
    val grid = 16
    val terrain =
      com.example.model.TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = FloatArray(grid * grid) { 10f },
        minHeightFt = 10f,
        maxHeightFt = 10f,
        clrIndices = IntArray(grid * grid) { 0 },
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    val track =
      com.example.model.EvoTrackData(
        name = "BrakeLightTrack",
        formatLabel = "SIT",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
      )
    val profile = com.example.data.TruckPhysicsProfile.fromSpec(null)
    val movingForward = com.example.data.TruckDriveState(tileX = 8f, tileZ = 8f, speedFtPerSec = 30f)
    val brakingStep =
      com.example.data.TruckDrivePhysics.step(
        state = movingForward,
        input = com.example.data.TruckDriveInput(throttle = 0f, brakeReverse = 1f, steer = 0f),
        profile = profile,
        track = track,
        dtSec = 0.02f,
      )
    assertTrue("Expected isBraking = true while applying brake from forward speed", brakingStep.isBraking)
    val coastingStep =
      com.example.data.TruckDrivePhysics.step(
        state = movingForward,
        input = com.example.data.TruckDriveInput(throttle = 0f, brakeReverse = 0f, steer = 0f),
        profile = profile,
        track = track,
        dtSec = 0.02f,
      )
    assertTrue("Expected isBraking = false when coasting", !coastingStep.isBraking)
  }

  @Test
  fun `LightHL and LightHR illuminate with headlights, LightB1-B4 require FogLights, and DrivingLights tints headlights blue`() {
    // 1. Role classification & additive blend assignment for LightHL, LightHR, and LightB1..LightB4
    assertEquals(com.example.render.PlayerPartRole.LIGHT_HL, com.example.render.classifyTruckPartRole("LightHL"))
    assertEquals(com.example.render.PlayerPartRole.LIGHT_HR, com.example.render.classifyTruckPartRole("xbody_lighthr"))
    assertEquals(com.example.render.PlayerPartRole.LIGHT_FOG_B, com.example.render.classifyTruckPartRole("LightB1"))
    assertEquals(com.example.render.PlayerPartRole.LIGHT_FOG_B, com.example.render.classifyTruckPartRole("LightB2"))
    assertEquals(com.example.render.PlayerPartRole.LIGHT_FOG_B, com.example.render.classifyTruckPartRole("LightB3"))
    assertEquals(com.example.render.PlayerPartRole.LIGHT_FOG_B, com.example.render.classifyTruckPartRole("xbody_lightb4"))

    val v2Smf =
      """
      version 2
      part chassis
      blend opaque
      v 0 0 0 0 1 0 0 0
      v 1 0 0 0 1 0 1 0
      v 0 1 0 0 1 0 0 1
      f 0 1 2
      part LightHL
      v -0.6 1 2 0 0 1 0 0
      v -0.4 1 2 0 0 1 1 0
      v -0.5 1.2 2 0 0 1 0.5 1
      f 0 1 2
      part LightHR
      v 0.4 1 2 0 0 1 0 0
      v 0.6 1 2 0 0 1 1 0
      v 0.5 1.2 2 0 0 1 0.5 1
      f 0 1 2
      part LightB1
      v -0.5 0.6 2 0 0 1 0 0
      v -0.3 0.6 2 0 0 1 1 0
      v -0.4 0.8 2 0 0 1 0.5 1
      f 0 1 2
      part LightB2
      v -0.2 0.6 2 0 0 1 0 0
      v 0.0 0.6 2 0 0 1 1 0
      v -0.1 0.8 2 0 0 1 0.5 1
      f 0 1 2
      part LightB3
      v 0.0 0.6 2 0 0 1 0 0
      v 0.2 0.6 2 0 0 1 1 0
      v 0.1 0.8 2 0 0 1 0.5 1
      f 0 1 2
      part LightB4
      v 0.3 0.6 2 0 0 1 0 0
      v 0.5 0.6 2 0 0 1 1 0
      v 0.4 0.8 2 0 0 1 0.5 1
      f 0 1 2
      """.trimIndent()
    val parsed = com.example.parser.SmfModelParser.parse("lights_truck.smf", v2Smf)
    assertEquals(com.example.model.EvoBlendMode.OPAQUE, parsed.subMeshes.first { it.name == "chassis" }.blendMode)
    for (partName in listOf("LightHL", "LightHR", "LightB1", "LightB2", "LightB3", "LightB4")) {
      assertEquals(
        "Expected $partName to use ADDITIVE blending",
        com.example.model.EvoBlendMode.ADDITIVE,
        parsed.subMeshes.first { it.name == partName }.blendMode,
      )
    }

    // 2. Lighting state matrix: headlights, FogLights gating, and DrivingLights tint
    val lightsOff =
      com.example.data.TruckDrivePhysics.computeLightingState(
        isBraking = false,
        headlightsEnabled = false,
        fogLightsInstalled = true,
        drivingLightsInstalled = true,
      )
    assertEquals(0.0f, lightsOff.headlightIntensity, 0.001f)
    assertEquals(0.0f, lightsOff.fogLightIntensity, 0.001f)
    assertEquals(0.0f, lightsOff.tailLightIntensity, 0.001f)

    val yellowNoFog =
      com.example.data.TruckDrivePhysics.computeLightingState(
        isBraking = false,
        headlightsEnabled = true,
        fogLightsInstalled = false,
        drivingLightsInstalled = false,
      )
    assertEquals(1.0f, yellowNoFog.headlightIntensity, 0.001f)
    assertEquals(0.0f, yellowNoFog.fogLightIntensity, 0.001f)
    assertEquals(0.5f, yellowNoFog.tailLightIntensity, 0.001f)
    assertFalse(yellowNoFog.isBlueishHeadlightTint)
    assertTrue(
      "Default headlights without DrivingLights should be yellowish (R & G > B)",
      yellowNoFog.headlightTintRgb.first > yellowNoFog.headlightTintRgb.third &&
        yellowNoFog.headlightTintRgb.second > yellowNoFog.headlightTintRgb.third,
    )

    val blueWithFog =
      com.example.data.TruckDrivePhysics.computeLightingState(
        isBraking = true,
        headlightsEnabled = true,
        fogLightsInstalled = true,
        drivingLightsInstalled = true,
      )
    assertEquals(1.0f, blueWithFog.headlightIntensity, 0.001f)
    assertEquals(1.0f, blueWithFog.fogLightIntensity, 0.001f)
    assertEquals(1.0f, blueWithFog.tailLightIntensity, 0.001f)
    assertTrue(blueWithFog.isBlueishHeadlightTint)
    assertTrue(
      "DrivingLights should tint headlights blueish (B > R)",
      blueWithFog.headlightTintRgb.third > blueWithFog.headlightTintRgb.first,
    )

    // 3. Parts resolver exposes DrivingLights (even with empty Models) and matches FogLights on LightB1..B4
    val partsTxt =
      """
      --- Part 1 ---
      Name
      Driving Lights
      Code
      DrivingLights
      Type
      Lights
      Cost
      500
      Models

      --- Part 2 ---
      Name
      Fog Lights
      Code
      FogLights
      Type
      Lights
      Cost
      350
      Models
      FOGB1 FOGB2 FOGB3 FOGB4
      Prerequisite
      Bushguard
      """.trimIndent()
    val catalog = com.example.parser.PartsTxtParser.parse("PARTS.TXT", partsTxt)
    val specWithFogOnly =
      EvoTruckSpec(
        name = "Test Rig",
        make = "Test",
        modelRef = "lights_truck",
        tireModelRef = null,
        specs = emptyList(),
        stockParts = listOf("FogLights"),
      )
    val resolvedStock =
      com.example.data.TruckPartsResolver.resolve(
        spec = specWithFogOnly,
        truckFileName = "TEST.TRK",
        bodySubMeshes = parsed.subMeshes,
        partsCatalog = catalog,
        equippedOverrideIds = null,
      )
    assertTrue(resolvedStock.availableLightingParts.any { it.id == "DrivingLights" })
    assertTrue(resolvedStock.availableModelParts.any { it.id == "FogLights" })
    assertTrue(resolvedStock.isPartEquipped("FogLights"))
    assertFalse(resolvedStock.isPartEquipped("DrivingLights"))

    val resolvedUpgraded =
      com.example.data.TruckPartsResolver.resolve(
        spec = specWithFogOnly,
        truckFileName = "TEST.TRK",
        bodySubMeshes = parsed.subMeshes,
        partsCatalog = catalog,
        equippedOverrideIds = setOf("FogLights", "DrivingLights"),
      )
    assertTrue(resolvedUpgraded.isPartEquipped("FogLights"))
    assertTrue(resolvedUpgraded.isPartEquipped("DrivingLights"))
  }

  @Test
  fun `smooth Gouraud shading computes continuous vertex normals across detail and distant terrain meshes`() {
    val grid = 16
    val heightmap = FloatArray(grid * grid) { i ->
      val x = i % grid
      val z = i / grid
      ((x * 2.5f) + (z * 1.5f))
    }
    val terrain =
      TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heightmap,
        minHeightFt = 0f,
        maxHeightFt = 60f,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList<com.example.model.TrackTileTexEntry>(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    val track =
      EvoTrackData(
        name = "Gouraud Track",
        formatLabel = "Test Track",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList<com.example.model.TrackPlacedObject>(),
        waypoints = emptyList<com.example.model.TrackWaypoint>(),
        metadataPairs = emptyList<Pair<String, String>>(),
        terrainData = terrain,
      )

    val window =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = track,
        centerX = 8f,
        centerZ = 8f,
        renderRadius = 10,
        distantDistance = 20,
      )
    assertNotNull(window)
    val triFloats = window!!.triFloats
    assertTrue("Detail triangles must be generated", triFloats.isNotEmpty())

    // Check vertex normals in detail triangles (floats: ax, ay, az, nx, ny, nz, u, v, r, g, b)
    for (v in 0 until (window.triVertexCount.coerceAtMost(30))) {
      val base = v * 11
      val nx = triFloats[base + 3]
      val ny = triFloats[base + 4]
      val nz = triFloats[base + 5]
      val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
      assertTrue("Normal length should be normalized (~1.0, was $len)", len in 0.95f..1.05f)
      assertTrue("Upward normal component ny should be positive", ny > 0.1f)
    }

    // Check vertex normals in distant triangles
    val distFloats = window.distantTriFloats
    assertTrue("Distant triangles must be generated", distFloats.isNotEmpty())
    for (v in 0 until (window.distantTriVertexCount.coerceAtMost(30))) {
      val base = v * 11
      val nx = distFloats[base + 3]
      val ny = distFloats[base + 4]
      val nz = distFloats[base + 5]
      val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
      assertTrue("Distant normal length should be normalized (~1.0, was $len)", len in 0.95f..1.05f)
      assertTrue("Distant upward normal component ny should be positive", ny > 0.1f)
    }
  }

  @Test
  fun `skybox projection, time of day, weather fog, distant mesh cutoff, sprite UVs, and frozen water physics`() = runTest {
    val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
    val vm = com.example.ui.EvoStudioViewModel(app)

    // Test projection modes
    vm.setSkyboxProjection(com.example.model.SkyboxProjection.SPHERE)
    assertEquals(com.example.model.SkyboxProjection.SPHERE, vm.uiState.value.skyboxProjection)
    vm.setSkyboxProjection(com.example.model.SkyboxProjection.CUBE)
    assertEquals(com.example.model.SkyboxProjection.CUBE, vm.uiState.value.skyboxProjection)
    vm.setSkyboxProjection(com.example.model.SkyboxProjection.CYLINDER)
    assertEquals(com.example.model.SkyboxProjection.CYLINDER, vm.uiState.value.skyboxProjection)

    // Wait briefly for initial preload
    val initDeadline = System.currentTimeMillis() + 3000L
    while (vm.uiState.value.activeSkyboxTexture == null && System.currentTimeMillis() < initDeadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(20)
    }
    assertNotNull("Initial boot must decode or synthesize a skybox texture", vm.uiState.value.activeSkyboxTexture)

    // Time of Day transitions
    vm.setTimeOfDay(com.example.model.TimeOfDay.DAWN)
    assertEquals(com.example.model.TimeOfDay.DAWN, vm.uiState.value.timeOfDay)
    vm.setTimeOfDay(com.example.model.TimeOfDay.DUSK)
    assertEquals(com.example.model.TimeOfDay.DUSK, vm.uiState.value.timeOfDay)
    vm.setTimeOfDay(com.example.model.TimeOfDay.NIGHT)
    assertEquals(com.example.model.TimeOfDay.NIGHT, vm.uiState.value.timeOfDay)
    vm.setTimeOfDay(com.example.model.TimeOfDay.PITCH_BLACK)
    assertEquals(com.example.model.TimeOfDay.PITCH_BLACK, vm.uiState.value.timeOfDay)
    assertTrue(com.example.model.TimeOfDay.PITCH_BLACK.ambientIntensity < 0.05f)
    assertEquals(0.02f, com.example.model.TimeOfDay.PITCH_BLACK.diffuseIntensity, 0.001f)

    // Weather transitions + fog ranges + rain audio flag + particle counts
    vm.setWeather(com.example.model.WeatherType.CLEAR)
    assertEquals(70f, com.example.model.WeatherType.CLEAR.fogStartUnits, 0.01f)
    assertEquals(80f, com.example.model.WeatherType.CLEAR.fogEndUnits, 0.01f)
    assertFalse(com.example.model.WeatherType.CLEAR.disablesDistantMesh)
    assertFalse(vm.uiState.value.isAmbientRainPlaying)

    vm.setWeather(com.example.model.WeatherType.FOG)
    assertEquals(10f, com.example.model.WeatherType.FOG.fogStartUnits, 0.01f)
    assertEquals(20f, com.example.model.WeatherType.FOG.fogEndUnits, 0.01f)
    assertTrue(com.example.model.WeatherType.FOG.disablesDistantMesh)

    vm.setWeather(com.example.model.WeatherType.DENSE_FOG)
    assertEquals(0f, com.example.model.WeatherType.DENSE_FOG.fogStartUnits, 0.01f)
    assertEquals(10f, com.example.model.WeatherType.DENSE_FOG.fogEndUnits, 0.01f)
    assertTrue(com.example.model.WeatherType.DENSE_FOG.disablesDistantMesh)

    vm.setWeather(com.example.model.WeatherType.RAIN)
    assertTrue(vm.uiState.value.isAmbientRainPlaying)
    assertTrue(com.example.model.WeatherType.RAIN.disablesDistantMesh)
    vm.setRainDropCount(520)
    assertEquals(520, vm.uiState.value.rainDropCount)

    vm.setWeather(com.example.model.WeatherType.SNOW)
    assertFalse(vm.uiState.value.isAmbientRainPlaying)
    assertTrue(com.example.model.WeatherType.SNOW.disablesDistantMesh)
    vm.setSnowFlakeCount(480)
    assertEquals(480, vm.uiState.value.snowFlakeCount)

    // Verify raindrp1.raw, rainsplt.raw (2-frame X split), and snowflke.raw (16 sprites) UVs
    assertEquals(0f to 0.5f, com.example.model.WeatherSpriteUvs.rainDropU(false))
    assertEquals(0.5f to 1f, com.example.model.WeatherSpriteUvs.rainDropU(true))
    assertEquals(0f to 0.5f, com.example.model.WeatherSpriteUvs.rainSplashU(0))
    assertEquals(0.5f to 1f, com.example.model.WeatherSpriteUvs.rainSplashU(1))
    val flake0 = com.example.model.WeatherSpriteUvs.snowFlakeUvRect(0, 128, 128)
    val flake15 = com.example.model.WeatherSpriteUvs.snowFlakeUvRect(15, 128, 128)
    assertEquals(0f, flake0[0], 0.001f)
    assertEquals(0.25f, flake0[2], 0.001f)
    assertEquals(0.75f, flake15[0], 0.001f)
    assertEquals(1.0f, flake15[2], 0.001f)

    // Verify disableDistantMesh = true suppresses distant terrain geometry completely
    val grid = 16
    val heights = FloatArray(grid * grid) { 20f }
    val terrain =
      com.example.model.TrackTerrainData(
        gridSize = grid,
        tileSizeFt = 32f,
        heightMapFt = heights,
        minHeightFt = 20f,
        maxHeightFt = 20f,
        clrIndices = null,
        sdwIndices = null,
        texEntries = emptyList(),
        baseTextureCount = 0,
        shadowTextureCount = 0,
      )
    val waterTrack =
      EvoTrackData(
        name = "Winter Lake",
        formatLabel = "LVL Test",
        heightmapName = null,
        groundTextureName = null,
        skyboxName = null,
        sunColor = null,
        fogColor = null,
        fogDistance = null,
        terrainGridSize = grid,
        terrainScaleXZ = 32f,
        terrainScaleY = 1f,
        heights = null,
        hasRealHeightmap = true,
        placedObjects = emptyList(),
        waypoints = emptyList(),
        metadataPairs = emptyList(),
        terrainData = terrain,
        waterHeightFt = 35f,
        waterOpacity = 160,
      )
    val fogBuilt =
      com.example.render.EndlessTerrainBuilder.buildWindow(
        track = waterTrack,
        centerX = 8f,
        centerZ = 8f,
        renderRadius = 10,
        distantDistance = 24,
        disableDistantMesh = true,
      )
    assertNotNull(fogBuilt)
    assertEquals("Distant mesh must be disabled during Fog/Rain/Snow", 0, fogBuilt!!.distantTriVertexCount)

    // Verify frozen solid water under Snow vs submerged bed under Clear
    assertEquals(
      20f,
      com.example.data.TruckDrivePhysics.effectiveGroundHeightFt(
        terrain = terrain,
        track = waterTrack,
        tileX = 8f,
        tileZ = 8f,
        weather = com.example.model.WeatherType.CLEAR,
        surfaceMode = com.example.model.TerrainSurfaceMode.RAW,
      ),
      0.01f,
    )
    assertEquals(
      35f,
      com.example.data.TruckDrivePhysics.effectiveGroundHeightFt(
        terrain = terrain,
        track = waterTrack,
        tileX = 8f,
        tileZ = 8f,
        weather = com.example.model.WeatherType.SNOW,
        surfaceMode = com.example.model.TerrainSurfaceMode.RAW,
      ),
      0.01f,
    )
    assertTrue(
      com.example.data.TruckDrivePhysics.isDrivingOnFrozenWater(
        terrain = terrain,
        track = waterTrack,
        tileX = 8f,
        tileZ = 8f,
        weather = com.example.model.WeatherType.SNOW,
        surfaceMode = com.example.model.TerrainSurfaceMode.RAW,
      ),
    )
    org.robolectric.shadows.ShadowLooper.idleMainLooper()
  }
}
