package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.EvoContentRepository
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.MountedPodInfo
import com.example.model.SpringType
import com.example.model.SuspensionType
import com.example.model.TruckDetailLevel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
}
