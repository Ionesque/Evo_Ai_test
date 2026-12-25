package com.example.io

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Random-access binary data source abstraction used to mount large .POD archives
 * without loading entire multi-hundred-megabyte archive files into memory.
 */
interface SeekableDataSource : Closeable {
  val size: Long

  fun readAt(offset: Long, length: Int): ByteArray

  fun openStreamAt(offset: Long, length: Long): InputStream
}

class ByteArrayDataSource(private val data: ByteArray) : SeekableDataSource {
  override val size: Long
    get() = data.size.toLong()

  override fun readAt(offset: Long, length: Int): ByteArray {
    if (offset < 0L || offset >= data.size || length <= 0) return ByteArray(0)
    val start = offset.toInt()
    val end = minOf(data.size, start + length)
    return data.copyOfRange(start, end)
  }

  override fun openStreamAt(offset: Long, length: Long): InputStream {
    val bytes = readAt(offset, length.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    return ByteArrayInputStream(bytes)
  }

  override fun close() = Unit
}

/**
 * Random-access FileChannel reader backed by ParcelFileDescriptor (Android SAF)
 * or FileInputStream. Supports O(1) seeking to POD3/POD5 end-of-file directory tables
 * and individual entry payloads.
 */
class FileChannelDataSource(
  private val pfd: ParcelFileDescriptor?,
  private val stream: FileInputStream,
  private val channel: FileChannel,
  override val size: Long,
) : SeekableDataSource {

  override fun readAt(offset: Long, length: Int): ByteArray {
    if (offset < 0L || offset >= size || length <= 0) return ByteArray(0)
    val clampedLen = minOf(length.toLong(), size - offset).toInt()
    val result = ByteArray(clampedLen)
    val buffer = ByteBuffer.wrap(result)
    var pos = offset
    while (buffer.hasRemaining()) {
      val read = channel.read(buffer, pos)
      if (read <= 0) break
      pos += read
    }
    return if (buffer.position() == clampedLen) result else result.copyOf(buffer.position())
  }

  override fun openStreamAt(offset: Long, length: Long): InputStream {
    return BoundedChannelInputStream(channel, offset, minOf(length, (size - offset).coerceAtLeast(0L)))
  }

  override fun close() {
    runCatching { channel.close() }
    runCatching { stream.close() }
    runCatching { pfd?.close() }
  }
}

private class BoundedChannelInputStream(
  private val channel: FileChannel,
  startOffset: Long,
  private val length: Long,
) : InputStream() {
  private var cursor = startOffset
  private var remaining = length

  override fun read(): Int {
    if (remaining <= 0L) return -1
    val single = ByteBuffer.allocate(1)
    val n = channel.read(single, cursor)
    if (n <= 0) return -1
    cursor++
    remaining--
    return single.get(0).toInt() and 0xFF
  }

  override fun read(b: ByteArray, off: Int, len: Int): Int {
    if (remaining <= 0L) return -1
    val toRead = minOf(len.toLong(), remaining).toInt()
    if (toRead <= 0) return 0
    val buf = ByteBuffer.wrap(b, off, toRead)
    val n = channel.read(buf, cursor)
    if (n <= 0) return -1
    cursor += n
    remaining -= n
    return n
  }
}

/**
 * Fallback sequential stream reader for virtual SAF documents or compressed APK assets
 * that do not expose a seekable file descriptor.
 */
class StreamFallbackDataSource(
  private val totalSizeHint: Long,
  private val streamOpener: () -> InputStream?,
) : SeekableDataSource {

  override val size: Long by lazy {
    if (totalSizeHint > 0L) {
      totalSizeHint
    } else {
      streamOpener()?.use { input ->
        val buf = ByteArray(16384)
        var total = 0L
        while (true) {
          val n = input.read(buf)
          if (n <= 0) break
          total += n
        }
        total
      } ?: 0L
    }
  }

  override fun readAt(offset: Long, length: Int): ByteArray {
    if (offset < 0L || length <= 0) return ByteArray(0)
    val input = streamOpener() ?: return ByteArray(0)
    return input.use { stream ->
      skipFully(stream, offset)
      val out = ByteArray(length)
      var total = 0
      while (total < length) {
        val n = stream.read(out, total, length - total)
        if (n <= 0) break
        total += n
      }
      if (total == length) out else out.copyOf(total)
    }
  }

  override fun openStreamAt(offset: Long, length: Long): InputStream {
    val bytes = readAt(offset, length.coerceAtMost(32L * 1024L * 1024L).toInt())
    return ByteArrayInputStream(bytes)
  }

  override fun close() = Unit

  private fun skipFully(stream: InputStream, bytesToSkip: Long) {
    var remaining = bytesToSkip
    val scratch = ByteArray(8192)
    while (remaining > 0L) {
      val skipped = stream.skip(remaining)
      if (skipped > 0L) {
        remaining -= skipped
      } else {
        val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
        if (n <= 0) break
        remaining -= n
      }
    }
  }
}

object DataSourceFactory {

  fun openFile(file: java.io.File): SeekableDataSource {
    val fis = FileInputStream(file)
    val ch = fis.channel
    return FileChannelDataSource(null, fis, ch, file.length())
  }

  fun openUri(context: Context, uri: Uri, knownSize: Long = -1L): SeekableDataSource {
    val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
    if (pfd != null) {
      val statSize = pfd.statSize
      if (statSize > 0L) {
        val fis = FileInputStream(pfd.fileDescriptor)
        val ch = fis.channel
        val seekable = runCatching { ch.size() }.isSuccess
        if (seekable) {
          return FileChannelDataSource(pfd, fis, ch, ch.size())
        }
        runCatching { ch.close() }
        runCatching { fis.close() }
      }
      runCatching { pfd.close() }
    }

    return StreamFallbackDataSource(knownSize) {
      context.contentResolver.openInputStream(uri)
    }
  }

  fun openBundledAsset(context: Context, assetPath: String): SeekableDataSource {
    val afd = runCatching { context.assets.openFd(assetPath) }.getOrNull()
    if (afd != null && afd.length > 0L) {
      val fis = afd.createInputStream()
      val ch = fis.channel
      val start = afd.startOffset
      val len = afd.length
      return object : SeekableDataSource {
        override val size: Long = len

        override fun readAt(offset: Long, length: Int): ByteArray {
          if (offset < 0L || offset >= len || length <= 0) return ByteArray(0)
          val clamped = minOf(length.toLong(), len - offset).toInt()
          val out = ByteArray(clamped)
          val buf = ByteBuffer.wrap(out)
          var pos = start + offset
          while (buf.hasRemaining()) {
            val n = ch.read(buf, pos)
            if (n <= 0) break
            pos += n
          }
          return if (buf.position() == clamped) out else out.copyOf(buf.position())
        }

        override fun openStreamAt(offset: Long, length: Long): InputStream {
          return BoundedChannelInputStream(ch, start + offset, minOf(length, (len - offset).coerceAtLeast(0L)))
        }

        override fun close() {
          runCatching { ch.close() }
          runCatching { fis.close() }
          runCatching { afd.close() }
        }
      }
    }

    return StreamFallbackDataSource(-1L) {
      context.assets.open(assetPath)
    }
  }
}
