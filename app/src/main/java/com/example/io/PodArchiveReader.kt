package com.example.io

import com.example.model.PodArchive
import com.example.model.PodEntry
import com.example.model.PodFormat
import java.io.InputStream

/**
 * Core Terminal Reality .POD archive reader supporting:
 * - POD1 (Legacy TRI format: fileCount + 80B description + 40B fixed entries)
 * - POD2 (4x4 Evolution 1: "POD2" magic + 96B header + 20B entries + string table)
 * - POD3 (4x4 Evolution 2: "POD3" magic + 288B header + end-of-file dirOffset + 20B entries + string table)
 * - POD5 (TRI Extended: "POD5" magic + 296B header + end-of-file dirOffset + 28B/20B entries + string table)
 * - EPD  (TRI Dev Archive: "EPD\0" magic + 272B header + 80B entries)
 *
 * Uses SeekableDataSource to read ONLY headers, directory tables, and individual requested entries,
 * enabling instant mounting of multi-hundred-megabyte .POD files on Android.
 */
object PodArchiveReader {

  private const val MAX_FILE_COUNT = 100_000
  private const val MAX_ENTRY_BYTES = 64 * 1024 * 1024

  fun parseArchive(archiveName: String, source: SeekableDataSource): PodArchive? {
    val totalSize = source.size
    if (totalSize < 84L) return null

    val header = source.readAt(0L, minOf(304L, totalSize).toInt())
    if (header.size < 84) return null

    val magic = String(header, 0, 4, Charsets.US_ASCII)
    return when (magic) {
      "POD2" -> parsePod2(archiveName, header, source)
      "POD3" -> parsePod3(archiveName, header, source)
      "POD5" -> parsePod5(archiveName, header, source)
      "EPD\u0000" -> parseEpd(archiveName, header, source)
      else -> parsePod1IfValid(archiveName, header, source)
    }
  }

  fun readEntry(source: SeekableDataSource, entry: PodEntry): ByteArray {
    if (entry.size <= 0L || entry.offset < 0L || entry.offset >= source.size) return ByteArray(0)
    val safeLen = entry.size.coerceAtMost(MAX_ENTRY_BYTES.toLong()).toInt()
    return source.readAt(entry.offset, safeLen)
  }

  fun openEntryStream(source: SeekableDataSource, entry: PodEntry): InputStream {
    return source.openStreamAt(entry.offset, entry.size)
  }

  fun findEntry(archive: PodArchive, reference: String): PodEntry? {
    val normalizedRef = reference.replace('\\', '/').trim().trimStart('/')
    if (normalizedRef.isEmpty()) return null

    // 1. Exact case-insensitive relative path inside POD
    archive.entries.firstOrNull { it.name.equals(normalizedRef, ignoreCase = true) }?.let { return it }

    // 2. Suffix path match (e.g. "models/truck.smf" matching "art/models/truck.smf")
    archive.entries.firstOrNull {
      it.name.endsWith("/$normalizedRef", ignoreCase = true)
    }?.let { return it }

    // 3. Filename-only match
    val fileNameOnly = normalizedRef.substringAfterLast('/')
    archive.entries.firstOrNull {
      it.name.substringAfterLast('/').equals(fileNameOnly, ignoreCase = true)
    }?.let { return it }

    // 4. Stem match for paired resources (e.g. texture ref without or with alt extension)
    val stem = fileNameOnly.substringBeforeLast('.')
    return archive.entries.firstOrNull {
      it.name.substringAfterLast('/').substringBeforeLast('.').equals(stem, ignoreCase = true)
    }
  }

  private fun parsePod2(archiveName: String, header: ByteArray, source: SeekableDataSource): PodArchive? {
    if (header.size < 96) return null
    val description = readCString(header, 8, 80)
    val fileCount = u32(header, 88)
    val auditCount = u32(header, 92)
    if (fileCount <= 0 || fileCount > MAX_FILE_COUNT) return null

    val dirOffset = 96L
    val dirSize = fileCount.toLong() * 20L
    val stringTableOffset = dirOffset + dirSize
    if (stringTableOffset >= source.size) return null

    val dirBytes = source.readAt(dirOffset, dirSize.toInt())
    if (dirBytes.size < dirSize.toInt()) return null

    // First pass: find the earliest payload offset so we know the exact string table byte range
    var minPayloadOffset = source.size
    var maxNameOffset = 0L
    for (i in 0 until fileCount) {
      val pos = i * 20
      val nameOff = u32Long(dirBytes, pos)
      val payloadOff = u32Long(dirBytes, pos + 8)
      if (nameOff > maxNameOffset) maxNameOffset = nameOff
      if (payloadOff > stringTableOffset && payloadOff < minPayloadOffset) {
        minPayloadOffset = payloadOff
      }
    }

    val estimatedStrLen =
      (minPayloadOffset - stringTableOffset)
        .coerceAtLeast(maxNameOffset + 260L)
        .coerceAtMost(minOf(4L * 1024L * 1024L, source.size - stringTableOffset))
        .toInt()
    val stringTable = source.readAt(stringTableOffset, estimatedStrLen)

    val entries = ArrayList<PodEntry>(fileCount)
    for (i in 0 until fileCount) {
      val pos = i * 20
      val nameOff = u32(dirBytes, pos)
      val size = u32Long(dirBytes, pos + 4)
      val offset = u32Long(dirBytes, pos + 8)
      val timestamp = u32Long(dirBytes, pos + 12)
      val checksum = u32Long(dirBytes, pos + 16)
      val rawName = readNullTerminated(stringTable, nameOff)
      if (rawName.isNotEmpty() && offset + size <= source.size) {
        entries +=
          PodEntry(
            name = rawName.replace('\\', '/'),
            size = size,
            offset = offset,
            timestamp = timestamp,
            checksum = checksum,
          )
      }
    }

    return PodArchive(
      name = archiveName,
      format = PodFormat.POD2,
      magic = "POD2",
      description = description,
      author = "",
      copyright = "",
      revision = auditCount,
      priority = 0,
      dirOffset = dirOffset,
      entries = entries,
    )
  }

  private fun parsePod3(archiveName: String, header: ByteArray, source: SeekableDataSource): PodArchive? {
    if (header.size < 288) return null
    val description = readCString(header, 8, 80)
    val fileCount = u32(header, 88)
    val revision = u32(header, 96)
    val priority = u32(header, 100)
    val author = readCString(header, 104, 80)
    val copyright = readCString(header, 184, 80)
    val dirOffset = u32Long(header, 264)
    val strTableSize = u32Long(header, 272)

    if (fileCount <= 0 || fileCount > MAX_FILE_COUNT || dirOffset <= 0L || dirOffset >= source.size) {
      return null
    }

    val dirSize = fileCount.toLong() * 20L
    if (dirOffset + dirSize > source.size) return null

    val dirBytes = source.readAt(dirOffset, dirSize.toInt())
    if (dirBytes.size < dirSize.toInt()) return null

    val strOffset = dirOffset + dirSize
    val availableAfterDir = (source.size - strOffset).coerceAtLeast(0L)
    val actualStrSize =
      (if (strTableSize in 1L..availableAfterDir) strTableSize else minOf(availableAfterDir, 4L * 1024L * 1024L)).toInt()
    val stringTable = source.readAt(strOffset, actualStrSize)

    val entries = ArrayList<PodEntry>(fileCount)
    for (i in 0 until fileCount) {
      val pos = i * 20
      val nameOff = u32(dirBytes, pos)
      val size = u32Long(dirBytes, pos + 4)
      val offset = u32Long(dirBytes, pos + 8)
      val timestamp = u32Long(dirBytes, pos + 12)
      val checksum = u32Long(dirBytes, pos + 16)
      val rawName = readNullTerminated(stringTable, nameOff)
      if (rawName.isNotEmpty() && offset + size <= source.size) {
        entries +=
          PodEntry(
            name = rawName.replace('\\', '/'),
            size = size,
            offset = offset,
            timestamp = timestamp,
            checksum = checksum,
          )
      }
    }

    return PodArchive(
      name = archiveName,
      format = PodFormat.POD3,
      magic = "POD3",
      description = description,
      author = author,
      copyright = copyright,
      revision = revision,
      priority = priority,
      dirOffset = dirOffset,
      entries = entries,
    )
  }

  private fun parsePod5(archiveName: String, header: ByteArray, source: SeekableDataSource): PodArchive? {
    if (header.size < 296) return null
    val description = readCString(header, 8, 80)
    val fileCount = u32(header, 88)
    val revision = u32(header, 96)
    val priority = u32(header, 100)
    val author = readCString(header, 104, 80)
    val copyright = readCString(header, 184, 80)
    val dirOffset = u32Long(header, 264)
    val strTableSize = u32Long(header, 272)

    if (fileCount <= 0 || fileCount > MAX_FILE_COUNT || dirOffset <= 0L || dirOffset >= source.size) {
      return null
    }

    // POD5 uses 28-byte directory records (20B standard + 8B extra hash/flags) or 20-byte records
    val remaining = source.size - dirOffset
    val entryStride =
      if (fileCount.toLong() * 28L + strTableSize <= remaining) 28 else 20
    val dirSize = fileCount.toLong() * entryStride.toLong()
    if (dirOffset + dirSize > source.size) return null

    val dirBytes = source.readAt(dirOffset, dirSize.toInt())
    if (dirBytes.size < dirSize.toInt()) return null

    val strOffset = dirOffset + dirSize
    val availableAfterDir = (source.size - strOffset).coerceAtLeast(0L)
    val actualStrSize =
      (if (strTableSize in 1L..availableAfterDir) strTableSize else minOf(availableAfterDir, 4L * 1024L * 1024L)).toInt()
    val stringTable = source.readAt(strOffset, actualStrSize)

    val entries = ArrayList<PodEntry>(fileCount)
    for (i in 0 until fileCount) {
      val pos = i * entryStride
      val nameOff = u32(dirBytes, pos)
      val size = u32Long(dirBytes, pos + 4)
      val offset = u32Long(dirBytes, pos + 8)
      val timestamp = u32Long(dirBytes, pos + 12)
      val checksum = u32Long(dirBytes, pos + 16)
      val rawName = readNullTerminated(stringTable, nameOff)
      if (rawName.isNotEmpty() && offset + size <= source.size) {
        entries +=
          PodEntry(
            name = rawName.replace('\\', '/'),
            size = size,
            offset = offset,
            timestamp = timestamp,
            checksum = checksum,
          )
      }
    }

    return PodArchive(
      name = archiveName,
      format = PodFormat.POD5,
      magic = "POD5",
      description = description,
      author = author,
      copyright = copyright,
      revision = revision,
      priority = priority,
      dirOffset = dirOffset,
      entries = entries,
    )
  }

  private fun parseEpd(archiveName: String, header: ByteArray, source: SeekableDataSource): PodArchive? {
    if (header.size < 272) return null
    val description = readCString(header, 4, 256)
    val fileCount = u32(header, 260)
    val version = u32(header, 264)
    if (fileCount <= 0 || fileCount > MAX_FILE_COUNT) return null

    val dirOffset = 272L
    val dirSize = fileCount.toLong() * 80L
    if (dirOffset + dirSize > source.size) return null

    val dirBytes = source.readAt(dirOffset, dirSize.toInt())
    if (dirBytes.size < dirSize.toInt()) return null

    val entries = ArrayList<PodEntry>(fileCount)
    for (i in 0 until fileCount) {
      val pos = i * 80
      val rawName = readCString(dirBytes, pos, 64)
      val size = u32Long(dirBytes, pos + 64)
      val offset = u32Long(dirBytes, pos + 68)
      val timestamp = u32Long(dirBytes, pos + 72)
      val checksum = u32Long(dirBytes, pos + 76)
      if (rawName.isNotEmpty() && offset + size <= source.size) {
        entries +=
          PodEntry(
            name = rawName.replace('\\', '/'),
            size = size,
            offset = offset,
            timestamp = timestamp,
            checksum = checksum,
          )
      }
    }

    return PodArchive(
      name = archiveName,
      format = PodFormat.EPD,
      magic = "EPD",
      description = description,
      author = "",
      copyright = "",
      revision = version,
      priority = 0,
      dirOffset = dirOffset,
      entries = entries,
    )
  }

  /**
   * POD1 legacy format has no magic signature:
   * - 0x00..0x03: uint32 fileCount
   * - 0x04..0x53: char[80] description
   * - 0x54..    : fileCount * 40B records (char[32] name, uint32 size, uint32 offset)
   */
  private fun parsePod1IfValid(archiveName: String, header: ByteArray, source: SeekableDataSource): PodArchive? {
    val fileCount = u32(header, 0)
    if (fileCount !in 1..20_000) return null

    val dirOffset = 84L
    val dirSize = fileCount.toLong() * 40L
    if (dirOffset + dirSize >= source.size) return null

    // Validate first entry looks like a clean ASCII filename & valid payload bounds
    val firstRecord = source.readAt(dirOffset, 40)
    if (firstRecord.size < 40) return null
    val firstName = readCString(firstRecord, 0, 32)
    val firstSize = u32Long(firstRecord, 32)
    val firstOffset = u32Long(firstRecord, 36)
    if (firstName.isEmpty() || !isPrintableAscii(firstName)) return null
    if (firstOffset < dirOffset + dirSize || firstOffset + firstSize > source.size) return null

    val description = readCString(header, 4, 80)
    val dirBytes = source.readAt(dirOffset, dirSize.toInt())
    if (dirBytes.size < dirSize.toInt()) return null

    val entries = ArrayList<PodEntry>(fileCount)
    for (i in 0 until fileCount) {
      val pos = i * 40
      val rawName = readCString(dirBytes, pos, 32)
      val size = u32Long(dirBytes, pos + 32)
      val offset = u32Long(dirBytes, pos + 36)
      if (rawName.isNotEmpty() && offset >= dirOffset + dirSize && offset + size <= source.size) {
        entries +=
          PodEntry(
            name = rawName.replace('\\', '/'),
            size = size,
            offset = offset,
            timestamp = 0L,
            checksum = 0L,
          )
      }
    }

    if (entries.isEmpty()) return null

    return PodArchive(
      name = archiveName,
      format = PodFormat.POD1,
      magic = "POD1",
      description = description,
      author = "",
      copyright = "",
      revision = 1,
      priority = 0,
      dirOffset = dirOffset,
      entries = entries,
    )
  }

  private fun isPrintableAscii(text: String): Boolean {
    return text.all { ch -> ch.code in 32..126 }
  }

  private fun u32(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or
      ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
      ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
      ((bytes[offset + 3].toInt() and 0xFF) shl 24)
  }

  private fun u32Long(bytes: ByteArray, offset: Int): Long {
    return u32(bytes, offset).toLong() and 0xFFFFFFFFL
  }

  private fun readCString(bytes: ByteArray, start: Int, maxLen: Int): String {
    val end = (start + maxLen).coerceAtMost(bytes.size)
    var actualEnd = start
    while (actualEnd < end && bytes[actualEnd] != 0.toByte()) {
      actualEnd++
    }
    return String(bytes, start, actualEnd - start, Charsets.US_ASCII).trim()
  }

  private fun readNullTerminated(bytes: ByteArray, start: Int): String {
    if (start < 0 || start >= bytes.size) return ""
    var end = start
    while (end < bytes.size && bytes[end] != 0.toByte() && end - start < 260) {
      end++
    }
    return String(bytes, start, end - start, Charsets.US_ASCII).trim()
  }
}
