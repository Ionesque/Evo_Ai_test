package com.example

import com.example.model.RawPixelFormat
import com.example.parser.BinModelParser
import com.example.parser.PodArchiveParser
import com.example.parser.SmfModelParser
import com.example.parser.TrackAndTruckParser
import com.example.parser.UncompressedAudioParser
import com.example.parser.UncompressedImageDecoder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EvoParsersTest {

  @Test
  fun `parse plain text SMF model computes vertices faces and bounds`() {
    val smf =
      """
      // Test 4x4 Evo SMF
      version 2
      texture chassis.raw
      part "body"
      numVerts 4
      -1.0 0.0 -1.0  0.0 1.0 0.0  0.0 0.0
       1.0 0.0 -1.0  0.0 1.0 0.0  1.0 0.0
       1.0 2.0  1.0  0.0 1.0 0.0  1.0 1.0
      -1.0 2.0  1.0  0.0 1.0 0.0  0.0 1.0
      numFaces 2
      0 1 2
      0 2 3
      """.trimIndent()

    val model = SmfModelParser.parse("truck.smf", smf)
    assertEquals(1, model.subMeshes.size)
    assertEquals(4, model.totalVertices)
    assertEquals(2, model.totalFaces)
    assertEquals(listOf("chassis.raw"), model.textureRefs)
    assertEquals(-1.0f, model.minBounds.x, 0.001f)
    assertEquals(2.0f, model.maxBounds.y, 0.001f)
  }

  @Test
  fun `parse Build 5 Demo SMF with per-face UVs and 3-float vertices`() {
    val smf =
      """
      // Build 5 Demo style SMF with 3-float vertices and per-face UVs
      1
      chevy_b5.raw
      center 0.0 0.5 0.0
      4
      -1.0 0.0 0.0
       1.0 0.0 0.0
       1.0 2.0 0.0
      -1.0 2.0 0.0
      2
      0 1 2 0.0 0.0 1.0 0.0 1.0 1.0
      3 0 2 0.0 1.0 0.0 0.0 1.0 1.0 0
      """.trimIndent()

    val model = SmfModelParser.parse("chevy_b5.smf", smf)
    assertEquals(1, model.subMeshes.size)
    assertEquals(2, model.totalFaces)
    assertEquals(listOf("chevy_b5.raw"), model.textureRefs)
    val mesh = model.subMeshes[0]
    assertEquals("chevy_b5.raw", mesh.textureName)
    assertEquals(2, mesh.faces.size)
    // Verify second face expanded UVs rather than aborting on vertex index 3
    val f1v0 = mesh.vertices[mesh.faces[1].i0]
    assertEquals(-1.0f, f1v0.x, 0.001f)
    assertEquals(1.0f, f1v0.v, 0.001f)
  }

  @Test
  fun `parse SMF with indexed prefixes 1-based faces and explicit quads`() {
    val smf =
      """
      textures 1
      0 trail.tga
      numVerts 4
      0: -2.0 0.0 -2.0 0.0 0.0
      1:  2.0 0.0 -2.0 1.0 0.0
      2:  2.0 0.0  2.0 1.0 1.0
      3: -2.0 0.0  2.0 0.0 1.0
      numPolys 1
      4 0 1 2 3
      """.trimIndent()

    val model = SmfModelParser.parse("pad_quad.smf", smf)
    assertEquals(1, model.subMeshes.size)
    assertEquals(4, model.totalVertices)
    assertEquals(2, model.totalFaces)
    assertEquals(listOf("trail.tga"), model.textureRefs)

    val oneBasedSmf =
      """
      numVerts 3
      0.0 0.0 0.0
      1.0 0.0 0.0
      0.0 1.0 0.0
      numFaces 1
      1 2 3
      """.trimIndent()
    val oneBasedModel = SmfModelParser.parse("onebased.smf", oneBasedSmf)
    assertEquals(1, oneBasedModel.totalFaces)
    assertEquals(0, oneBasedModel.subMeshes[0].faces[0].i0)
    assertEquals(2, oneBasedModel.subMeshes[0].faces[0].i2)
  }

  @Test
  fun `parse real Build 5 Demo C3DModel SMF files without distant outlier vertices`() {
    fun loadDemoSmf(name: String): String {
      val candidates = listOf(java.io.File("../DemoData/$name"), java.io.File("DemoData/$name"))
      val file = candidates.firstOrNull { it.exists() }
      assertNotNull("Missing sample file $name in DemoData", file)
      return file!!.readText(Charsets.UTF_8)
    }

    val stwheel = SmfModelParser.parse("STWHEEL.SMF", loadDemoSmf("STWHEEL.SMF"))
    assertEquals(1, stwheel.subMeshes.size)
    assertEquals(74, stwheel.totalVertices)
    assertEquals(62, stwheel.totalFaces)
    assertEquals(listOf("STEERINGWHE.RAW"), stwheel.textureRefs)
    assertTrue("STWHEEL bounds too large: ${stwheel.maxBounds}", stwheel.maxBounds.x < 2.0f && stwheel.minBounds.x > -2.0f)
    assertTrue("STWHEEL Y bounds too large: ${stwheel.maxBounds}", stwheel.maxBounds.y < 2.0f && stwheel.minBounds.y > -2.0f)
    assertTrue("STWHEEL Z bounds too large: ${stwheel.maxBounds}", stwheel.maxBounds.z < 2.0f && stwheel.minBounds.z > -2.0f)

    val torso = SmfModelParser.parse("TORSO.SMF", loadDemoSmf("TORSO.SMF"))
    assertEquals(1, torso.subMeshes.size)
    assertEquals(19, torso.totalVertices)
    assertEquals(20, torso.totalFaces)
    assertEquals(listOf("TORSO.RAW"), torso.textureRefs)
    assertTrue("TORSO bounds too large: ${torso.maxBounds}", torso.maxBounds.x < 2.5f && torso.minBounds.x > -2.5f)

    val larmst = SmfModelParser.parse("LARMST.SMF", loadDemoSmf("LARMST.SMF"))
    assertEquals(1, larmst.subMeshes.size)
    assertEquals(15, larmst.totalVertices)
    assertEquals(13, larmst.totalFaces)
    assertEquals(listOf("LEFTARM.RAW"), larmst.textureRefs)
    assertTrue("LARMST bounds too large: ${larmst.maxBounds}", larmst.maxBounds.x < 2.5f && larmst.minBounds.x > -2.5f)

    val rarmshb = SmfModelParser.parse("RARMSHB.SMF", loadDemoSmf("RARMSHB.SMF"))
    assertEquals(1, rarmshb.subMeshes.size)
    assertEquals(15, rarmshb.totalVertices)
    assertEquals(13, rarmshb.totalFaces)
    assertEquals(listOf("RIGHTARM-SH.RAW"), rarmshb.textureRefs)
    assertTrue("RARMSHB bounds too large: ${rarmshb.maxBounds}", rarmshb.maxBounds.x < 2.5f && rarmshb.minBounds.x > -2.5f)
  }

  @Test
  fun `parse plain text LVL track with heightmap raw`() {
    val lvl =
      """
      [Track]
      trackName = Baja Ridge
      heightMap = baja.raw
      groundTexture = dirt.tga
      addModel = arch.smf 10.0 2.0 30.0 90.0 0.0 0.0 1.0
      [WayPoints]
      0.0 1.0 0.0
      50.0 5.0 50.0
      """.trimIndent()

    val hm = ByteArray(16 * 16) { it.toByte() }
    val track = TrackAndTruckParser.parseTrack("baja.lvl", lvl, hm)
    assertEquals("Baja Ridge", track.name)
    assertEquals("baja.raw", track.heightmapName)
    assertEquals("dirt.tga", track.groundTextureName)
    assertTrue(track.hasRealHeightmap)
    assertEquals(16, track.terrainGridSize)
    assertEquals(1, track.placedObjects.size)
    assertEquals(2, track.waypoints.size)
  }

  @Test
  fun `decode ACT palette and 8-bit indexed RAW texture`() {
    val act = ByteArray(768)
    act[3] = 200.toByte() // index 1 R
    act[4] = 100.toByte() // index 1 G
    act[5] = 50.toByte() // index 1 B

    val palette = UncompressedImageDecoder.parseActPalette(act)
    assertNotNull(palette)

    val raw = ByteArray(16 * 16) { 1.toByte() }
    val (fmt, w, h) = UncompressedImageDecoder.inferRawFormatAndSize(raw.size, hasPalette = true)
    assertEquals(RawPixelFormat.INDEXED_8, fmt)
    assertEquals(16, w)
    assertEquals(16, h)

    val decoded = UncompressedImageDecoder.decodeRaw("test.raw", raw, w, h, fmt, palette, "test.act")
    val expectedArgb = (0xFF shl 24) or (200 shl 16) or (100 shl 8) or 50
    assertEquals(expectedArgb, decoded.argbPixels[0])
  }

  @Test
  fun `decode uncompressed 24-bit TGA image`() {
    val header = ByteArray(18)
    header[2] = 2 // Uncompressed true-color
    header[12] = 2 // width = 2
    header[14] = 2 // height = 2
    header[16] = 24 // bpp
    header[17] = 0x20 // top-down

    // 4 pixels BGR: Blue, Green, Red, White
    val pixels =
      byteArrayOf(
        255.toByte(), 0, 0,
        0, 255.toByte(), 0,
        0, 0, 255.toByte(),
        255.toByte(), 255.toByte(), 255.toByte(),
      )
    val decoded = UncompressedImageDecoder.decodeTga("sample.tga", header + pixels)
    assertNotNull(decoded)
    assertEquals(2, decoded!!.width)
    assertEquals(2, decoded.height)
    assertEquals(0xFF0000FF.toInt(), decoded.argbPixels[0])
    assertEquals(0xFF00FF00.toInt(), decoded.argbPixels[1])
    assertEquals(0xFFFF0000.toInt(), decoded.argbPixels[2])
  }

  @Test
  fun `parse uncompressed RIFF WAV PCM audio`() {
    val pcmLen = 4410 * 2 // 0.2s @ 22050Hz 16-bit mono
    val buf = ByteBuffer.allocate(44 + pcmLen).order(ByteOrder.LITTLE_ENDIAN)
    buf.put("RIFF".toByteArray(Charsets.US_ASCII))
    buf.putInt(36 + pcmLen)
    buf.put("WAVE".toByteArray(Charsets.US_ASCII))
    buf.put("fmt ".toByteArray(Charsets.US_ASCII))
    buf.putInt(16)
    buf.putShort(1) // PCM
    buf.putShort(1) // Mono
    buf.putInt(22050)
    buf.putInt(22050 * 2)
    buf.putShort(2)
    buf.putShort(16)
    buf.put("data".toByteArray(Charsets.US_ASCII))
    buf.putInt(pcmLen)
    for (i in 0 until 4410) {
      buf.putShort(12000)
    }

    val audio = UncompressedAudioParser.parseWav("engine.wav", buf.array())
    assertNotNull(audio)
    assertEquals(22050, audio!!.sampleRate)
    assertEquals(1, audio.channels)
    assertEquals(16, audio.bitsPerSample)
    assertEquals(0.2f, audio.durationSec, 0.01f)
  }

  @Test
  fun `parse POD2 archive header and extract entry bytes`() {
    val payload = "version 2\nnumVerts 0\n".toByteArray(Charsets.US_ASCII)
    val strTable = "models\\test.smf\u0000".toByteArray(Charsets.US_ASCII)
    val dirStart = 96
    val strStart = dirStart + 20
    val dataStart = strStart + strTable.size

    val buf = ByteBuffer.allocate(dataStart + payload.size).order(ByteOrder.LITTLE_ENDIAN)
    buf.put("POD2".toByteArray(Charsets.US_ASCII))
    buf.putInt(0)
    buf.put(ByteArray(80))
    buf.putInt(1) // fileCount
    buf.putInt(0) // auditCount
    // Dir entry
    buf.putInt(0) // nameOffset
    buf.putInt(payload.size)
    buf.putInt(dataStart)
    buf.putInt(0)
    buf.putInt(0)
    buf.put(strTable)
    buf.put(payload)

    val bytes = buf.array()
    val archive = PodArchiveParser.parseHeader("test.pod", bytes)
    assertNotNull(archive)
    assertEquals("POD2", archive!!.magic)
    assertEquals(1, archive.entries.size)
    val entry = archive.entries[0]
    assertEquals("models/test.smf", entry.name)

    val extracted =
      PodArchiveParser.readEntryBytes(ByteArrayInputStream(bytes), entry.offset, entry.size)
    assertEquals(String(payload, Charsets.US_ASCII), String(extracted, Charsets.US_ASCII))
  }

  @Test
  fun `parse POD3 archive with end-of-file directory table and lookup entries`() {
    val p1 = "models data 1".toByteArray(Charsets.US_ASCII)
    val p2 = "texture data 2".toByteArray(Charsets.US_ASCII)
    val off1 = 288
    val off2 = off1 + p1.size
    val dirOffset = off2 + p2.size
    val s1 = "models\\truck.smf\u0000".toByteArray(Charsets.US_ASCII)
    val s2 = "art\\truck.raw\u0000".toByteArray(Charsets.US_ASCII)
    val strTable = s1 + s2

    val buf = ByteBuffer.allocate(dirOffset + 40 + strTable.size).order(ByteOrder.LITTLE_ENDIAN)
    buf.put("POD3".toByteArray(Charsets.US_ASCII))
    buf.putInt(0)
    buf.put("Evo2 Test POD3".toByteArray(Charsets.US_ASCII).copyOf(80))
    buf.putInt(2) // fileCount
    buf.putInt(0) // auditCount
    buf.putInt(7) // revision
    buf.putInt(1000) // priority
    buf.put("TRI Author".toByteArray(Charsets.US_ASCII).copyOf(80))
    buf.put("2001 TRI".toByteArray(Charsets.US_ASCII).copyOf(80))
    buf.putInt(dirOffset)
    buf.putInt(0)
    buf.putInt(strTable.size)
    buf.putInt(0)
    buf.putInt(0)
    buf.putInt(0)
    buf.put(p1)
    buf.put(p2)
    // dir entries
    buf.putInt(0); buf.putInt(p1.size); buf.putInt(off1); buf.putInt(0); buf.putInt(0)
    buf.putInt(s1.size); buf.putInt(p2.size); buf.putInt(off2); buf.putInt(0); buf.putInt(0)
    buf.put(strTable)

    val source = com.example.io.ByteArrayDataSource(buf.array())
    val archive = com.example.io.PodArchiveReader.parseArchive("evo2.pod", source)
    assertNotNull(archive)
    assertEquals(com.example.model.PodFormat.POD3, archive!!.format)
    assertEquals("TRI Author", archive.author)
    assertEquals(2, archive.entries.size)

    val foundByFilename = com.example.io.PodArchiveReader.findEntry(archive, "TRUCK.RAW")
    assertNotNull(foundByFilename)
    val bytes = com.example.io.PodArchiveReader.readEntry(source, foundByFilename!!)
    assertEquals("texture data 2", String(bytes, Charsets.US_ASCII))
  }

  @Test
  fun `parse legacy POD1 archive without magic signature`() {
    val payload = "hello pod1".toByteArray(Charsets.US_ASCII)
    val dirStart = 84
    val payloadOffset = dirStart + 40
    val buf = ByteBuffer.allocate(payloadOffset + payload.size).order(ByteOrder.LITTLE_ENDIAN)
    buf.putInt(1) // fileCount
    buf.put("Legacy POD1 Archive".toByteArray(Charsets.US_ASCII).copyOf(80))
    buf.put("data\\hello.txt".toByteArray(Charsets.US_ASCII).copyOf(32))
    buf.putInt(payload.size)
    buf.putInt(payloadOffset)
    buf.put(payload)

    val source = com.example.io.ByteArrayDataSource(buf.array())
    val archive = com.example.io.PodArchiveReader.parseArchive("legacy.pod", source)
    assertNotNull(archive)
    assertEquals(com.example.model.PodFormat.POD1, archive!!.format)
    assertEquals("data/hello.txt", archive.entries[0].name)
    assertEquals(
      "hello pod1",
      String(com.example.io.PodArchiveReader.readEntry(source, archive.entries[0]), Charsets.US_ASCII),
    )
  }

  @Test
  fun `parse POD5 archive with 28-byte directory records`() {
    val payload = "pod5 content".toByteArray(Charsets.US_ASCII)
    val dirOffset = 296 + payload.size
    val strTable = "levels\\desert.lvl\u0000".toByteArray(Charsets.US_ASCII)
    val buf = ByteBuffer.allocate(dirOffset + 28 + strTable.size).order(ByteOrder.LITTLE_ENDIAN)
    buf.put("POD5".toByteArray(Charsets.US_ASCII))
    buf.putInt(0)
    buf.put("POD5 Test".toByteArray(Charsets.US_ASCII).copyOf(80))
    buf.putInt(1) // fileCount
    buf.putInt(0) // auditCount
    buf.putInt(3) // revision
    buf.putInt(500) // priority
    buf.put("Author5".toByteArray(Charsets.US_ASCII).copyOf(80))
    buf.put("Copy5".toByteArray(Charsets.US_ASCII).copyOf(80))
    buf.putInt(dirOffset)
    buf.putInt(0)
    buf.putInt(strTable.size)
    buf.put(ByteArray(20)) // rest of 296B header
    buf.put(payload)
    // 28-byte entry
    buf.putInt(0); buf.putInt(payload.size); buf.putInt(296); buf.putInt(0); buf.putInt(0); buf.putLong(0L)
    buf.put(strTable)

    val source = com.example.io.ByteArrayDataSource(buf.array())
    val archive = com.example.io.PodArchiveReader.parseArchive("extended.pod", source)
    assertNotNull(archive)
    assertEquals(com.example.model.PodFormat.POD5, archive!!.format)
    assertEquals("levels/desert.lvl", archive.entries[0].name)
    assertEquals(
      "pod5 content",
      String(com.example.io.PodArchiveReader.readEntry(source, archive.entries[0]), Charsets.US_ASCII),
    )
  }

  @Test
  fun `apply OPA opacity map as alpha channel and as truck paint mask`() {
    val act = ByteArray(768) { 0 }
    // Yellowish base color at index 1: (230, 190, 40)
    act[3] = 230.toByte()
    act[4] = 190.toByte()
    act[5] = 40.toByte()
    val palette = UncompressedImageDecoder.parseActPalette(act)!!

    val raw = ByteArray(16 * 16) { 1.toByte() }
    val opa =
      ByteArray(16 * 16) { idx ->
        if (idx == 0) 0 else 255.toByte() // pixel 0 transparent / unmasked, others 255
      }

    // 1. Standard object opacity mode
    val alphaTex =
      UncompressedImageDecoder.decodeRaw(
        name = "fence.raw",
        bytes = raw,
        width = 16,
        height = 16,
        format = RawPixelFormat.INDEXED_8,
        palette = palette,
        paletteName = "fence.act",
        opaBytes = opa,
        opaName = "fence.opa",
        opaAsPaintMask = false,
      )
    assertTrue(alphaTex.hasAlphaChannel)
    assertEquals("fence.opa", alphaTex.opaName)
    assertEquals(0, (alphaTex.argbPixels[0] ushr 24) and 0xFF)
    assertEquals(255, (alphaTex.argbPixels[1] ushr 24) and 0xFF)

    // 2. Truck paint mask + HSV shift mode (leaves pixel 0 untouched yellow trim, shifts pixel 1 blue)
    val paintedTex =
      UncompressedImageDecoder.decodeRaw(
        name = "xterray.raw",
        bytes = raw,
        width = 16,
        height = 16,
        format = RawPixelFormat.INDEXED_8,
        palette = palette,
        paletteName = "xterray.act",
        opaBytes = opa,
        opaName = "xterray.opa",
        opaAsPaintMask = true,
        paintHsvShift = Triple(187.5f, 6.25f, -62.08f),
        paintPreviewRgb = Triple(43, 55, 82),
      )
    // Pixel 0 unmasked stays original yellow RGB
    assertEquals(230, (paintedTex.argbPixels[0] ushr 16) and 0xFF)
    // Pixel 1 masked becomes dark blue (blue channel > red channel)
    val p1R = (paintedTex.argbPixels[1] ushr 16) and 0xFF
    val p1B = paintedTex.argbPixels[1] and 0xFF
    assertTrue("Expected painted pixel 1 to shift toward blue (R=$p1R, B=$p1B)", p1B > p1R)
  }

  @Test
  fun `parse MTM binary BIN 0x14 model with texture block and textured quad`() {
    val bos = ByteArrayOutputStream()
    fun putInt(v: Int) {
      val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
      bos.write(b)
    }

    // Header 0x14
    putInt(0x14)
    putInt(0x10000) // scale
    putInt(0)
    putInt(0)
    putInt(4) // 4 vertices

    // 4 vertices at (+/- 256, 0, +/- 256) => (+/- 1.0, 0, +/- 1.0)
    putInt(-256); putInt(0); putInt(-256)
    putInt(256); putInt(0); putInt(-256)
    putInt(256); putInt(512); putInt(256)
    putInt(-256); putInt(512); putInt(256)

    // Texture block 0x0D (flags=0 + 16-byte texture name)
    putInt(0x0D)
    putInt(0)
    bos.write("xbody.raw\u0000".toByteArray(Charsets.US_ASCII).copyOf(16))

    // Textured quad block 0x18 (4 verts, nx, ny, nz, d, 4*(idx, u, v))
    putInt(0x18)
    putInt(4)
    putInt(0); putInt(65536); putInt(0); putInt(0)
    putInt(0); putInt(0); putInt(0)
    putInt(1); putInt(255 shl 16); putInt(0)
    putInt(2); putInt(255 shl 16); putInt(255 shl 16)
    putInt(3); putInt(0); putInt(255 shl 16)

    // End block 0x00
    putInt(0x00)

    val model = BinModelParser.parse("truck.bin", bos.toByteArray())
    assertEquals(1, model.subMeshes.size)
    assertEquals(listOf("xbody.raw"), model.textureRefs)
    assertEquals(2, model.totalFaces) // Quad split into 2 triangles
    assertEquals(-1.0f, model.minBounds.x, 0.01f)
    assertEquals(2.0f, model.maxBounds.y, 0.01f)
  }

  @Test
  fun `parse real Build 5 Demo TRK truck files with wheel mounts stock parts and paint color`() {
    fun loadDemoTrk(name: String): String {
      val candidates = listOf(java.io.File("../DemoData/$name"), java.io.File("DemoData/$name"))
      val file = candidates.firstOrNull { it.exists() }
      assertNotNull("Missing sample file $name in DemoData", file)
      return file!!.readText(Charsets.UTF_8)
    }

    val b1 = TrackAndTruckParser.parseTruckSpec("XTRKB1.TRK", loadDemoTrk("XTRKB1.TRK"))
    assertEquals("Nissan Xterra (Blue)", b1.name)
    assertEquals("Nissan", b1.make)
    assertEquals("xterray", b1.modelRef)
    assertEquals("xtire", b1.tireModelRef)
    assertEquals(1, b1.quickClass)
    assertEquals(4, b1.wheelMounts.size)
    assertEquals(0, b1.stockParts.size)
    assertEquals(1, b1.paintColors.size)
    assertEquals(43, b1.paintColors[0].r)
    assertEquals(55, b1.paintColors[0].g)
    assertEquals(82, b1.paintColors[0].b)
    assertEquals(12, b1.collisionPoints.size)

    val b2 = TrackAndTruckParser.parseTruckSpec("XTRKB2.TRK", loadDemoTrk("XTRKB2.TRK"))
    assertEquals(2, b2.quickClass)
    assertEquals(16, b2.stockParts.size)
    assertTrue(b2.stockParts.contains("6LiftKit"))
    assertTrue(b2.stockParts.contains("33Tire"))

    val b3 = TrackAndTruckParser.parseTruckSpec("XTRKB3.TRK", loadDemoTrk("XTRKB3.TRK"))
    assertEquals(3, b3.quickClass)
    assertEquals(17, b3.stockParts.size)
    assertTrue(b3.stockParts.contains("12LiftKit"))
    assertTrue(b3.stockParts.contains("38Tire"))
    assertFalse(b3.modelRef.isNullOrBlank())
  }

  @Test
  fun `parse parts txt in multiple TRI formats with parts loc merging`() {
    // 1. Delimited table with header comment + prerequisites
    val tsv =
      """
      // id	name	category	cost	prereq
      ColdAirIntake	Cold Air Intake	Engine	350	none
      SportThrottleBody	Sport Throttle Body	Engine	500	ColdAirIntake
      Supercharger	Supercharger Kit	Engine	3200	ColdAirIntake,SportThrottleBody
      """.trimIndent()
    val tsvCat = com.example.parser.PartsTxtParser.parse("parts.txt", tsv)
    assertEquals(3, tsvCat.parts.size)
    assertEquals("Engine", tsvCat.parts[0].category)
    assertEquals(listOf("ColdAirIntake", "SportThrottleBody"), tsvCat.parts[2].prerequisites)

    // 2. Key-value fallback + parts.loc localization
    val kvFallback =
      """
      code = 6LiftKit
      category = Suspension
      cost = 1200
      prereq = none
      code = 33Tire
      category = Tires
      cost = 1800
      prereq = 6LiftKit
      incompatible = 38Tire
      """.trimIndent()
    val loc =
      """
      6LiftKit = "6-Inch Lift Kit|Raises ride height for larger tires."
      PART_33Tire = "33-Inch Off-Road Tires|Extra mud traction."
      """.trimIndent()
    val kvCat = com.example.parser.PartsTxtParser.parse("parts.txt", kvFallback, locText = loc, locFileName = "parts.loc")
    assertEquals(2, kvCat.parts.size)
    assertEquals("6-Inch Lift Kit", kvCat.parts[0].displayName)
    assertEquals("Raises ride height for larger tires.", kvCat.parts[0].description)
    assertEquals("33-Inch Off-Road Tires", kvCat.parts[1].displayName)
    assertEquals(listOf("6LiftKit"), kvCat.parts[1].prerequisites)
    assertEquals(listOf("38Tire"), kvCat.parts[1].incompatibles)

    // 3. Parse real DemoData/PARTS.TXT (99 parts, 9 types, boolean AND/OR expressions)
    val candidates = listOf(java.io.File("../DemoData/PARTS.TXT"), java.io.File("DemoData/PARTS.TXT"))
    val realFile = candidates.firstOrNull { it.exists() }
    assertNotNull("Missing DemoData/PARTS.TXT", realFile)
    val realCat = com.example.parser.PartsTxtParser.parse("PARTS.TXT", realFile!!.readText(Charsets.UTF_8))
    assertEquals(99, realCat.parts.size)
    assertEquals(
      listOf("Appearance", "Brakes", "Chassis", "Drivetrain", "Electronics", "Engine", "Lights", "Suspension", "Tires"),
      realCat.categories,
    )

    val realGraph = com.example.data.PartsGraphBuilder.build(realCat.parts)
    assertEquals(21, realGraph.gatedCount)
    assertTrue("Expected zero unresolved prereq codes in real PARTS.TXT: ${realGraph.missingPrereqRefs}", realGraph.missingPrereqRefs.isEmpty())

    // Simple prereq + models: FogLights <= Bushguard
    val fogLights = realGraph.findPart("FogLights")!!
    assertEquals("Lights", fogLights.category)
    assertEquals(listOf("FOGB1", "FOGB2", "FOGB3", "FOGB4"), fogLights.models)
    assertFalse(realGraph.isUnlocked(fogLights, emptySet()))
    assertTrue(realGraph.isUnlocked(fogLights, setOf("Bushguard")))

    // OR prereq: HighDrivingLights <= Rollbar | Rollbar2
    val highLights = realGraph.findPart("HighDrivingLights")!!
    assertFalse(realGraph.isUnlocked(highLights, emptySet()))
    assertTrue(realGraph.isUnlocked(highLights, setOf("Rollbar")))
    assertTrue(realGraph.isUnlocked(highLights, setOf("Rollbar2")))

    // Complex nested AND/OR: DynoTune2 <= DynoTune1 & FuelSystem & ( SportExhaust | RaceExhaust | FIExhaust ) & SportEcu
    val dyno2 = realGraph.findPart("DynoTune2")!!
    assertFalse(realGraph.isUnlocked(dyno2, setOf("DynoTune1", "FuelSystem", "SportEcu")))
    assertTrue(realGraph.isUnlocked(dyno2, setOf("DynoTune1", "FuelSystem", "SportExhaust", "SportEcu")))
    assertTrue(realGraph.isUnlocked(dyno2, setOf("DynoTune1", "FuelSystem", "FIExhaust", "SportEcu")))

    // Complex nested OR-of-AND: 35Tire <= ((Hood|Body) & (2|4|6Lift)) | (8|10|12|14Lift)
    val tire35 = realGraph.findPart("35Tire")!!
    assertFalse(realGraph.isUnlocked(tire35, setOf("4LiftKit")))
    assertTrue(realGraph.isUnlocked(tire35, setOf("FiberglassHood", "4LiftKit")))
    assertTrue(realGraph.isUnlocked(tire35, setOf("8LiftKit")))
    assertTrue(realGraph.activeConflictsFor(tire35, setOf("33Tire")).contains("33Tire"))
    assertEquals(listOf("35x12_"), tire35.models)

    // Reverse dependency role check: Bushguard strictly required by FogLights; Rollbar optional (OR) for HighDrivingLights
    val bushLinks = realGraph.dependentLinksById["Bushguard"].orEmpty()
    assertTrue(bushLinks.any { it.targetId == "FogLights" && it.isStrictlyRequired })
    val rollbarLinks = realGraph.dependentLinksById["Rollbar"].orEmpty()
    assertTrue(rollbarLinks.any { it.targetId == "HighDrivingLights" && !it.isStrictlyRequired })
  }
}
