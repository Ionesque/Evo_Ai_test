package com.example.parser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.model.DecodedTexture
import com.example.model.RawPixelFormat
import kotlin.math.sqrt

/**
 * Decodes uncompressed 4x4 Evolution image formats:
 * - .ACT (768-byte 256-entry RGB palette)
 * - .RAW (8-bit indexed with .ACT, 8-bit grayscale, 16-bit RGB565, 24-bit RGB, 32-bit RGBA, 16-bit heightmap)
 * - .TGA (Truevision TGA uncompressed & RLE types 1, 2, 3, 9, 10, 11)
 * - .BMP (Windows uncompressed Bitmap)
 */
object UncompressedImageDecoder {

  fun parseActPalette(bytes: ByteArray): IntArray? {
    if (bytes.size < 768) return null
    return runCatching {
      IntArray(256) { idx ->
        val offset = idx * 3
        val r = bytes[offset].toInt() and 0xFF
        val g = bytes[offset + 1].toInt() and 0xFF
        val b = bytes[offset + 2].toInt() and 0xFF
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
      }
    }.getOrNull()
  }

  fun inferRawFormatAndSize(byteCount: Int, hasPalette: Boolean): Triple<RawPixelFormat, Int, Int> {
    // Check common exact square 8-bit sizes first (64x64, 128x128, 256x256, 512x512, 1024x1024)
    val sq1 = sqrt(byteCount.toDouble()).toInt()
    if (sq1 * sq1 == byteCount && sq1 >= 16) {
      val fmt = if (hasPalette) RawPixelFormat.INDEXED_8 else RawPixelFormat.GRAYSCALE_8
      return Triple(fmt, sq1, sq1)
    }

    // Check 32-bit RGBA square
    if (byteCount % 4 == 0) {
      val sq4 = sqrt((byteCount / 4).toDouble()).toInt()
      if (sq4 * sq4 == byteCount / 4 && sq4 >= 16) {
        return Triple(RawPixelFormat.RGBA_8888, sq4, sq4)
      }
    }

    // Check 24-bit RGB square
    if (byteCount % 3 == 0) {
      val sq3 = sqrt((byteCount / 3).toDouble()).toInt()
      if (sq3 * sq3 == byteCount / 3 && sq3 >= 16) {
        return Triple(RawPixelFormat.RGB_888, sq3, sq3)
      }
    }

    // Check 16-bit RGB565 square
    if (byteCount % 2 == 0) {
      val sq2 = sqrt((byteCount / 2).toDouble()).toInt()
      if (sq2 * sq2 == byteCount / 2 && sq2 >= 16) {
        return Triple(RawPixelFormat.RGB_565, sq2, sq2)
      }
    }

    // Non-square 2:1 or 4:1 common texture sizes
    val commonWidths = listOf(512, 256, 128, 64, 320, 640)
    for (w in commonWidths) {
      if (byteCount % w == 0 && byteCount / w in 16..1024) {
        val fmt = if (hasPalette) RawPixelFormat.INDEXED_8 else RawPixelFormat.GRAYSCALE_8
        return Triple(fmt, w, byteCount / w)
      }
    }

    val fallbackW = 256.coerceAtMost(byteCount.coerceAtLeast(1))
    val fallbackH = (byteCount / fallbackW).coerceAtLeast(1)
    val fmt = if (hasPalette) RawPixelFormat.INDEXED_8 else RawPixelFormat.GRAYSCALE_8
    return Triple(fmt, fallbackW, fallbackH)
  }

  fun decodeRaw(
    name: String,
    bytes: ByteArray,
    width: Int,
    height: Int,
    format: RawPixelFormat,
    palette: IntArray? = null,
    paletteName: String? = null,
    opaBytes: ByteArray? = null,
    opaName: String? = null,
    opaAsPaintMask: Boolean = false,
    paintHsvShift: Triple<Float, Float, Float>? = null,
    paintPreviewRgb: Triple<Int, Int, Int>? = null,
  ): DecodedTexture {
    val safeW = width.coerceIn(1, 2048)
    val safeH = height.coerceIn(1, 2048)
    val totalPixels = safeW * safeH
    val pixels = IntArray(totalPixels)

    val effectivePalette = palette ?: buildDefaultGrayscalePalette()

    when (format) {
      RawPixelFormat.INDEXED_8 -> {
        for (i in 0 until totalPixels) {
          val idx = if (i < bytes.size) bytes[i].toInt() and 0xFF else 0
          pixels[i] = effectivePalette[idx]
        }
      }
      RawPixelFormat.GRAYSCALE_8 -> {
        for (i in 0 until totalPixels) {
          val v = if (i < bytes.size) bytes[i].toInt() and 0xFF else 0
          pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
      }
      RawPixelFormat.RGB_565 -> {
        for (i in 0 until totalPixels) {
          val o = i * 2
          if (o + 1 < bytes.size) {
            val lo = bytes[o].toInt() and 0xFF
            val hi = bytes[o + 1].toInt() and 0xFF
            val c = (hi shl 8) or lo
            val r = ((c ushr 11) and 0x1F) * 255 / 31
            val g = ((c ushr 5) and 0x3F) * 255 / 63
            val b = (c and 0x1F) * 255 / 31
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
          }
        }
      }
      RawPixelFormat.RGB_888 -> {
        for (i in 0 until totalPixels) {
          val o = i * 3
          if (o + 2 < bytes.size) {
            val r = bytes[o].toInt() and 0xFF
            val g = bytes[o + 1].toInt() and 0xFF
            val b = bytes[o + 2].toInt() and 0xFF
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
          }
        }
      }
      RawPixelFormat.RGBA_8888 -> {
        for (i in 0 until totalPixels) {
          val o = i * 4
          if (o + 3 < bytes.size) {
            val r = bytes[o].toInt() and 0xFF
            val g = bytes[o + 1].toInt() and 0xFF
            val b = bytes[o + 2].toInt() and 0xFF
            val a = bytes[o + 3].toInt() and 0xFF
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
          }
        }
      }
      RawPixelFormat.HEIGHTMAP_16 -> {
        for (i in 0 until totalPixels) {
          val o = i * 2
          if (o + 1 < bytes.size) {
            val lo = bytes[o].toInt() and 0xFF
            val hi = bytes[o + 1].toInt() and 0xFF
            val v = ((hi shl 8) or lo) ushr 8
            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
          }
        }
      }
    }

    var hasAlpha = (format == RawPixelFormat.RGBA_8888)
    var appliedPaint: Triple<Int, Int, Int>? = null
    val hasValidOpa = opaBytes != null && opaBytes.size >= totalPixels

    if (paintHsvShift != null) {
      applyPaintShiftInPlace(
        pixels = pixels,
        maskBytes = if (hasValidOpa && opaAsPaintMask) opaBytes else null,
        hueShift = paintHsvShift.first,
        satShift = paintHsvShift.second,
        valShift = paintHsvShift.third,
      )
      appliedPaint = paintPreviewRgb
    }

    if (hasValidOpa && !opaAsPaintMask) {
      for (i in 0 until totalPixels) {
        val alpha = opaBytes!![i].toInt() and 0xFF
        pixels[i] = (alpha shl 24) or (pixels[i] and 0x00FFFFFF)
      }
      hasAlpha = true
    }

    val opaSuffix =
      when {
        hasValidOpa && opaAsPaintMask && paintHsvShift != null -> " + .OPA Paint Mask"
        hasValidOpa && !opaAsPaintMask -> " + .OPA Alpha"
        else -> ""
      }

    return DecodedTexture(
      name = name,
      formatLabel = "${format.label}$opaSuffix",
      width = safeW,
      height = safeH,
      argbPixels = pixels,
      hasPalette = palette != null && format == RawPixelFormat.INDEXED_8,
      paletteName = paletteName,
      paletteColors = if (format == RawPixelFormat.INDEXED_8) effectivePalette else null,
      opaName = if (hasValidOpa) opaName else null,
      hasAlphaChannel = hasAlpha,
      appliedPaintRgb = appliedPaint,
    )
  }

  fun applyOpaAlpha(texture: DecodedTexture, opaBytes: ByteArray, opaName: String): DecodedTexture {
    if (texture.width <= 0 || texture.height <= 0) return texture
    val totalLong = texture.width.toLong() * texture.height.toLong()
    if (totalLong <= 0L || totalLong > Int.MAX_VALUE) return texture
    val total = totalLong.toInt()
    if (texture.argbPixels.size < total || opaBytes.size < total) return texture
    return runCatching {
      val out = texture.argbPixels.copyOf()
      for (i in 0 until total) {
        val a = opaBytes[i].toInt() and 0xFF
        out[i] = (a shl 24) or (out[i] and 0x00FFFFFF)
      }
      texture.copy(
        formatLabel = "${texture.formatLabel} + .OPA Alpha",
        argbPixels = out,
        opaName = opaName,
        hasAlphaChannel = true,
      )
    }.getOrDefault(texture)
  }

  /**
   * Applies 4x4 Evolution TRK colorList[] HSB/HSV shifts (hueDeg, satPct, valPct)
   * to a decoded texture. When an .OPA paint mask is present, mask intensity (0..255)
   * blends smoothly between original trim/decals (0) and painted body panels (255).
   */
  fun applyPaintShiftInPlace(
    pixels: IntArray,
    maskBytes: ByteArray?,
    hueShift: Float,
    satShift: Float,
    valShift: Float,
  ) {
    val hsv = FloatArray(3)
    for (i in pixels.indices) {
      val weight = if (maskBytes != null && i < maskBytes.size) (maskBytes[i].toInt() and 0xFF) / 255.0f else 1.0f
      if (weight <= 0.01f) continue

      val px = pixels[i]
      val a = (px ushr 24) and 0xFF
      val r = (px ushr 16) and 0xFF
      val g = (px ushr 8) and 0xFF
      val b = px and 0xFF

      rgbToHsv(r, g, b, hsv)
      val newH = ((hsv[0] + hueShift) % 360.0f + 360.0f) % 360.0f
      val newS = (hsv[1] + satShift / 100.0f).coerceIn(0.0f, 1.0f)
      val newV = (hsv[2] + valShift / 100.0f).coerceIn(0.0f, 1.0f)
      val shiftedRgb = hsvToRgbInt(newH, newS, newV)

      if (weight >= 0.99f) {
        pixels[i] = (a shl 24) or shiftedRgb
      } else {
        val sr = (shiftedRgb ushr 16) and 0xFF
        val sg = (shiftedRgb ushr 8) and 0xFF
        val sb = shiftedRgb and 0xFF
        val mr = (r + (sr - r) * weight).toInt().coerceIn(0, 255)
        val mg = (g + (sg - g) * weight).toInt().coerceIn(0, 255)
        val mb = (b + (sb - b) * weight).toInt().coerceIn(0, 255)
        pixels[i] = (a shl 24) or (mr shl 16) or (mg shl 8) or mb
      }
    }
  }

  private fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
    val rf = r / 255.0f
    val gf = g / 255.0f
    val bf = b / 255.0f
    val maxC = maxOf(rf, gf, bf)
    val minC = minOf(rf, gf, bf)
    val delta = maxC - minC

    val h =
      when {
        delta < 1e-5f -> 0f
        maxC == rf -> 60f * (((gf - bf) / delta) % 6f)
        maxC == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
      }
    out[0] = (h + 360f) % 360f
    out[1] = if (maxC < 1e-5f) 0f else delta / maxC
    out[2] = maxC
  }

  private fun hsvToRgbInt(h: Float, s: Float, v: Float): Int {
    val c = v * s
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) =
      when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
      }
    val r = ((r1 + m) * 255f).toInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).toInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).toInt().coerceIn(0, 255)
    return (r shl 16) or (g shl 8) or b
  }

  fun decodeTga(name: String, bytes: ByteArray): DecodedTexture? {
    if (bytes.size < 18) return null
    return runCatching {
      val idLength = bytes[0].toInt() and 0xFF
      val colorMapType = bytes[1].toInt() and 0xFF
      val imageType = bytes[2].toInt() and 0xFF

      val colorMapFirst = u16(bytes, 3)
      val colorMapLength = u16(bytes, 5)
      val colorMapDepth = bytes[7].toInt() and 0xFF

      val width = u16(bytes, 12)
      val height = u16(bytes, 14)
      val bpp = bytes[16].toInt() and 0xFF
      val descriptor = bytes[17].toInt() and 0xFF
      val topDown = (descriptor and 0x20) != 0

      if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return@runCatching null
      val totalLong = width.toLong() * height.toLong()
      if (totalLong <= 0L || totalLong > 4096L * 4096L) return@runCatching null

      var cursor = 18 + idLength
      if (cursor > bytes.size) return@runCatching null
      val colorMapBytesPerEntry = ((colorMapDepth + 7) / 8).coerceAtLeast(1)
      val palette: IntArray? =
        if (colorMapType == 1 && colorMapLength > 0 && colorMapFirst + colorMapLength <= 65536) {
          val pal = IntArray(colorMapFirst + colorMapLength)
          for (i in 0 until colorMapLength) {
            if (cursor + colorMapBytesPerEntry <= bytes.size) {
              pal[colorMapFirst + i] = readTgaPixel(bytes, cursor, colorMapDepth)
            }
            cursor += colorMapBytesPerEntry
          }
          pal
        } else {
          null
        }

      if (cursor >= bytes.size) return@runCatching null
      val totalPixels = totalLong.toInt()
      val rawPixels = IntArray(totalPixels)
      val bytesPerPixel = ((bpp + 7) / 8).coerceAtLeast(1)
      val isRle = imageType == 9 || imageType == 10 || imageType == 11
      val baseType =
        when (imageType) {
          9 -> 1
          10 -> 2
          11 -> 3
          else -> imageType
        }
      if (baseType !in 1..3) return@runCatching null

      fun readNextPixel(): Int {
        if (cursor >= bytes.size) return 0xFF000000.toInt()
        return when (baseType) {
          1 -> {
            val idx = bytes[cursor++].toInt() and 0xFF
            palette?.getOrElse(idx) { 0xFF000000.toInt() } ?: ((0xFF shl 24) or (idx shl 16) or (idx shl 8) or idx)
          }
          2 -> {
            val px = readTgaPixel(bytes, cursor, bpp)
            cursor += bytesPerPixel
            px
          }
          3 -> {
            val g = bytes[cursor++].toInt() and 0xFF
            (0xFF shl 24) or (g shl 16) or (g shl 8) or g
          }
          else -> {
            cursor += bytesPerPixel
            0xFF000000.toInt()
          }
        }
      }

      if (!isRle) {
        for (i in 0 until totalPixels) {
          rawPixels[i] = readNextPixel()
        }
      } else {
        var pIdx = 0
        while (pIdx < totalPixels && cursor < bytes.size) {
          val header = bytes[cursor++].toInt() and 0xFF
          val count = (header and 0x7F) + 1
          if ((header and 0x80) != 0) {
            val px = readNextPixel()
            for (k in 0 until count) {
              if (pIdx < totalPixels) rawPixels[pIdx++] = px
            }
          } else {
            for (k in 0 until count) {
              if (pIdx < totalPixels) rawPixels[pIdx++] = readNextPixel()
            }
          }
        }
      }

      val orientedPixels =
        if (topDown) {
          rawPixels
        } else {
          IntArray(totalPixels).also { out ->
            for (y in 0 until height) {
              val srcRow = (height - 1 - y) * width
              val dstRow = y * width
              System.arraycopy(rawPixels, srcRow, out, dstRow, width)
            }
          }
        }

      val compressionStr = if (isRle) "RLE" else "Uncompressed"
      DecodedTexture(
        name = name,
        formatLabel = "TGA $compressionStr (${bpp}bpp)",
        width = width,
        height = height,
        argbPixels = orientedPixels,
        hasPalette = palette != null,
        paletteName = if (palette != null) "Embedded TGA ColorMap" else null,
        paletteColors = palette,
      )
    }.getOrNull()
  }

  fun decodeBmpOrStandardImage(name: String, bytes: ByteArray): DecodedTexture? {
    if (bytes.size < 4 || !hasKnownImageSignature(bytes)) return null
    return runCatching {
      val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching null
      try {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0 || w > 4096 || h > 4096) return@runCatching null
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        DecodedTexture(
          name = name,
          formatLabel = "Uncompressed ${name.substringAfterLast('.', "BMP").uppercase()}",
          width = w,
          height = h,
          argbPixels = pixels,
          hasPalette = false,
          paletteName = null,
          paletteColors = null,
        )
      } finally {
        if (!bmp.isRecycled) {
          bmp.recycle()
        }
      }
    }.getOrNull()
  }

  private fun hasKnownImageSignature(bytes: ByteArray): Boolean {
    if (bytes.size < 4) return false
    val b0 = bytes[0].toInt() and 0xFF
    val b1 = bytes[1].toInt() and 0xFF
    val b2 = bytes[2].toInt() and 0xFF
    val b3 = bytes[3].toInt() and 0xFF
    // BMP / OS2 DIB headers
    val isBmp =
      bytes.size >= 14 &&
        ((b0 == 0x42 && b1 == 0x4D) || // BM
          (b0 == 0x42 && b1 == 0x41) || // BA
          (b0 == 0x43 && b1 == 0x49) || // CI
          (b0 == 0x43 && b1 == 0x50) || // CP
          (b0 == 0x49 && b1 == 0x43) || // IC
          (b0 == 0x50 && b1 == 0x54)) // PT
    if (isBmp) return true
    // PNG
    if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return true
    // JPEG
    if (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) return true
    // GIF
    if (b0 == 0x47 && b1 == 0x49 && b2 == 0x46 && b3 == 0x38) return true
    // WebP (RIFF....WEBP)
    if (
      bytes.size >= 12 &&
        b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
        bytes[8].toInt() == 0x57 && bytes[9].toInt() == 0x45 &&
        bytes[10].toInt() == 0x42 && bytes[11].toInt() == 0x50
    ) {
      return true
    }
    return false
  }

  fun toBitmapOrNull(texture: DecodedTexture, forceOpaque: Boolean = false): Bitmap? {
    val w = texture.width
    val h = texture.height
    if (w <= 0 || h <= 0 || w > 4096 || h > 4096) return null
    val totalLong = w.toLong() * h.toLong()
    if (totalLong <= 0L || totalLong > Int.MAX_VALUE) return null
    val needed = totalLong.toInt()
    if (texture.argbPixels.size < needed) return null

    return runCatching {
      val colors =
        if (forceOpaque) {
          IntArray(needed) { idx -> texture.argbPixels[idx] or 0xFF000000.toInt() }
        } else {
          texture.argbPixels
        }
      Bitmap.createBitmap(
        colors,
        w,
        h,
        Bitmap.Config.ARGB_8888,
      )
    }.getOrNull()
  }

  fun toBitmap(texture: DecodedTexture, forceOpaque: Boolean = false): Bitmap {
    return toBitmapOrNull(texture, forceOpaque = forceOpaque)
      ?: Bitmap.createBitmap(intArrayOf(0xFF808080.toInt()), 1, 1, Bitmap.Config.ARGB_8888)
  }

  private fun readTgaPixel(bytes: ByteArray, offset: Int, bpp: Int): Int {
    if (offset >= bytes.size) return 0xFF000000.toInt()
    return when (bpp) {
      16,
      15 -> {
        if (offset + 1 >= bytes.size) return 0xFF000000.toInt()
        val v = u16(bytes, offset)
        val r = ((v ushr 10) and 0x1F) * 255 / 31
        val g = ((v ushr 5) and 0x1F) * 255 / 31
        val b = (v and 0x1F) * 255 / 31
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
      }
      24 -> {
        if (offset + 2 >= bytes.size) return 0xFF000000.toInt()
        val b = bytes[offset].toInt() and 0xFF
        val g = bytes[offset + 1].toInt() and 0xFF
        val r = bytes[offset + 2].toInt() and 0xFF
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
      }
      32 -> {
        if (offset + 3 >= bytes.size) return 0xFF000000.toInt()
        val b = bytes[offset].toInt() and 0xFF
        val g = bytes[offset + 1].toInt() and 0xFF
        val r = bytes[offset + 2].toInt() and 0xFF
        val a = bytes[offset + 3].toInt() and 0xFF
        (a shl 24) or (r shl 16) or (g shl 8) or b
      }
      else -> {
        val g = bytes[offset].toInt() and 0xFF
        (0xFF shl 24) or (g shl 16) or (g shl 8) or g
      }
    }
  }

  private fun u16(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
  }

  private fun buildDefaultGrayscalePalette(): IntArray {
    return IntArray(256) { i -> (0xFF shl 24) or (i shl 16) or (i shl 8) or i }
  }
}
