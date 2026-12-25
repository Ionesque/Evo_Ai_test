package com.example.parser

import com.example.io.ByteArrayDataSource
import com.example.io.PodArchiveReader
import com.example.io.StreamFallbackDataSource
import com.example.model.PodArchive
import java.io.InputStream

/**
 * Compatibility facade over [PodArchiveReader] for byte-array and stream callers.
 */
object PodArchiveParser {

  fun parseHeader(archiveName: String, bytes: ByteArray): PodArchive? {
    return ByteArrayDataSource(bytes).use { source ->
      PodArchiveReader.parseArchive(archiveName, source)
    }
  }

  fun readEntryBytes(inputStream: InputStream, offset: Long, size: Long): ByteArray {
    val safeSize = size.coerceIn(0L, 64L * 1024L * 1024L).toInt()
    if (safeSize == 0) return ByteArray(0)
    val fallback = StreamFallbackDataSource(offset + safeSize) { inputStream }
    return fallback.readAt(offset, safeSize)
  }
}
