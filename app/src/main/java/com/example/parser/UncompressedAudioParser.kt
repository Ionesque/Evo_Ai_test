package com.example.parser

import com.example.model.DecodedAudio
import kotlin.math.abs

/**
 * Parses uncompressed RIFF/WAVE (.WAV) PCM audio and headerless raw PCM/SND sound data
 * used in 4x4 Evolution (engine loops, horn, mud splash, ambient audio).
 */
object UncompressedAudioParser {

  fun parseWav(name: String, bytes: ByteArray): DecodedAudio? {
    if (bytes.size < 44) return null
    val riff = String(bytes, 0, 4, Charsets.US_ASCII)
    val wave = String(bytes, 8, 4, Charsets.US_ASCII)
    if (riff != "RIFF" || wave != "WAVE") return null

    var sampleRate = 22050
    var channels = 1
    var bitsPerSample = 16
    var audioFormat = 1
    var dataOffset = -1
    var dataSize = 0

    var pos = 12
    while (pos + 8 <= bytes.size) {
      val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
      val chunkSize = u32(bytes, pos + 4)
      val payloadStart = pos + 8

      if (chunkId == "fmt " && payloadStart + 16 <= bytes.size) {
        audioFormat = u16(bytes, payloadStart)
        channels = u16(bytes, payloadStart + 2).coerceIn(1, 2)
        sampleRate = u32(bytes, payloadStart + 4).coerceIn(4000, 96000)
        bitsPerSample = u16(bytes, payloadStart + 14)
      } else if (chunkId == "data") {
        dataOffset = payloadStart
        dataSize = chunkSize.coerceAtMost(bytes.size - payloadStart)
        break
      }

      val paddedSize = chunkSize + (chunkSize and 1)
      pos = payloadStart + paddedSize
    }

    if (dataOffset < 0 || dataSize <= 0) return null
    val pcmBytes = bytes.copyOfRange(dataOffset, dataOffset + dataSize)
    val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
    val totalFrames = pcmBytes.size / (channels * bytesPerSample)
    val durationSec = totalFrames.toFloat() / sampleRate.toFloat()
    val peaks = computeWaveformPeaks(pcmBytes, bitsPerSample, channels)

    val fmtTagStr = if (audioFormat == 1) "PCM" else "Fmt#$audioFormat"
    return DecodedAudio(
      name = name,
      formatLabel = "WAV $fmtTagStr • ${sampleRate}Hz • ${bitsPerSample}-bit • ${if (channels == 1) "Mono" else "Stereo"}",
      sampleRate = sampleRate,
      channels = channels,
      bitsPerSample = bitsPerSample,
      pcmData = pcmBytes,
      isWav = true,
      durationSec = durationSec,
      waveformPeaks = peaks,
    )
  }

  fun parseRawPcm(
    name: String,
    bytes: ByteArray,
    sampleRate: Int = 22050,
    channels: Int = 1,
    bitsPerSample: Int = 16,
  ): DecodedAudio {
    val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
    val totalFrames = (bytes.size / (channels * bytesPerSample)).coerceAtLeast(1)
    val durationSec = totalFrames.toFloat() / sampleRate.toFloat()
    val peaks = computeWaveformPeaks(bytes, bitsPerSample, channels)

    return DecodedAudio(
      name = name,
      formatLabel = "Raw PCM • ${sampleRate}Hz • ${bitsPerSample}-bit • ${if (channels == 1) "Mono" else "Stereo"}",
      sampleRate = sampleRate,
      channels = channels,
      bitsPerSample = bitsPerSample,
      pcmData = bytes,
      isWav = false,
      durationSec = durationSec,
      waveformPeaks = peaks,
    )
  }

  fun computeWaveformPeaks(
    pcmBytes: ByteArray,
    bitsPerSample: Int,
    channels: Int,
    buckets: Int = 140,
  ): FloatArray {
    val peaks = FloatArray(buckets)
    val bytesPerFrame = ((bitsPerSample / 8).coerceAtLeast(1)) * channels
    val totalFrames = pcmBytes.size / bytesPerFrame
    if (totalFrames <= 0) return peaks

    val framesPerBucket = (totalFrames / buckets).coerceAtLeast(1)
    for (b in 0 until buckets) {
      val startFrame = (b.toLong() * totalFrames / buckets).toInt()
      val endFrame = ((b + 1).toLong() * totalFrames / buckets).toInt().coerceAtMost(totalFrames)
      var maxAmp = 0f
      val step = (framesPerBucket / 16).coerceAtLeast(1)
      var f = startFrame
      while (f < endFrame) {
        val offset = f * bytesPerFrame
        val amp =
          if (bitsPerSample >= 16 && offset + 1 < pcmBytes.size) {
            val sample = (pcmBytes[offset].toInt() and 0xFF) or (pcmBytes[offset + 1].toInt() shl 8)
            abs(sample.toShort().toInt()) / 32768f
          } else if (offset < pcmBytes.size) {
            val unsigned = pcmBytes[offset].toInt() and 0xFF
            abs(unsigned - 128) / 128f
          } else {
            0f
          }
        if (amp > maxAmp) maxAmp = amp
        f += step
      }
      peaks[b] = maxAmp.coerceIn(0f, 1f)
    }
    return peaks
  }

  private fun u16(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
  }

  private fun u32(bytes: ByteArray, offset: Int): Int {
    return (bytes[offset].toInt() and 0xFF) or
      ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
      ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
      ((bytes[offset + 3].toInt() and 0xFF) shl 24)
  }
}
