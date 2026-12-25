package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.EvoContentRepository
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.MountedPodInfo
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
}
