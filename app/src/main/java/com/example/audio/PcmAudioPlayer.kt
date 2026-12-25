package com.example.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.model.DecodedAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AudioPlaybackState(
  val isPlaying: Boolean = false,
  val isLooping: Boolean = false,
  val progress: Float = 0f,
  val elapsedSec: Float = 0f,
  val errorMessage: String? = null,
)

class PcmAudioPlayer {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val _state = MutableStateFlow(AudioPlaybackState())
  val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

  private var audioTrack: AudioTrack? = null
  private var playbackJob: Job? = null

  fun setLooping(loop: Boolean) {
    _state.value = _state.value.copy(isLooping = loop)
  }

  fun play(audio: DecodedAudio) {
    stop()
    val loop = _state.value.isLooping
    playbackJob =
      scope.launch {
        runCatching {
          val pcm16 = ensurePcm16(audio.pcmData, audio.bitsPerSample)
          val channelMask =
            if (audio.channels <= 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
          val minBuf =
            AudioTrack.getMinBufferSize(
              audio.sampleRate,
              channelMask,
              AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(4096)

          val track =
            AudioTrack.Builder()
              .setAudioAttributes(
                AudioAttributes.Builder()
                  .setUsage(AudioAttributes.USAGE_MEDIA)
                  .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                  .build()
              )
              .setAudioFormat(
                AudioFormat.Builder()
                  .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                  .setSampleRate(audio.sampleRate)
                  .setChannelMask(channelMask)
                  .build()
              )
              .setBufferSizeInBytes(minBuf)
              .setTransferMode(AudioTrack.MODE_STREAM)
              .build()

          audioTrack = track
          track.play()
          _state.value = _state.value.copy(isPlaying = true, progress = 0f, elapsedSec = 0f, errorMessage = null)

          val chunkSize = 2048
          do {
            var offset = 0
            while (offset < pcm16.size && isActive) {
              val toWrite = minOf(chunkSize, pcm16.size - offset)
              val written = track.write(pcm16, offset, toWrite)
              if (written <= 0) break
              offset += written
              val frac = (offset.toFloat() / pcm16.size.coerceAtLeast(1)).coerceIn(0f, 1f)
              _state.value =
                _state.value.copy(
                  progress = frac,
                  elapsedSec = frac * audio.durationSec,
                )
              delay(16L)
            }
          } while (_state.value.isLooping && isActive)

          track.stop()
          track.release()
          audioTrack = null
          _state.value = _state.value.copy(isPlaying = false, progress = 0f, elapsedSec = 0f)
        }.onFailure { err ->
          _state.value =
            _state.value.copy(
              isPlaying = false,
              errorMessage = err.localizedMessage ?: "Audio playback failed",
            )
        }
      }
  }

  fun stop() {
    playbackJob?.cancel()
    playbackJob = null
    runCatching {
      audioTrack?.stop()
      audioTrack?.release()
    }
    audioTrack = null
    _state.value = _state.value.copy(isPlaying = false, progress = 0f, elapsedSec = 0f)
  }

  fun release() {
    stop()
  }

  private fun ensurePcm16(bytes: ByteArray, bitsPerSample: Int): ByteArray {
    if (bitsPerSample >= 16) return bytes
    // Convert unsigned 8-bit PCM to signed 16-bit LE PCM
    val out = ByteArray(bytes.size * 2)
    for (i in bytes.indices) {
      val sample16 = ((bytes[i].toInt() and 0xFF) - 128) shl 8
      out[i * 2] = (sample16 and 0xFF).toByte()
      out[i * 2 + 1] = ((sample16 ushr 8) and 0xFF).toByte()
    }
    return out
  }
}
