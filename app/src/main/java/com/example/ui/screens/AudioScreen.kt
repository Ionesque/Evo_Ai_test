package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.audio.AudioPlaybackState
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TrailAmber

@Composable
fun AudioScreen(
  uiState: EvoStudioUiState,
  playbackState: AudioPlaybackState,
  onSelectAudioAsset: (EvoAssetItem) -> Unit,
  onTogglePlay: () -> Unit,
  onToggleLoop: () -> Unit,
  onChangeRawPcm: (sampleRate: Int, channels: Int, bits: Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val audioAssets =
    uiState.catalog.filter {
      it.type == EvoAssetType.AUDIO_WAV || it.type == EvoAssetType.AUDIO_PCM
    }
  val audio = uiState.decodedAudio

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    if (audioAssets.isNotEmpty()) {
      item {
        Text("Uncompressed Sound Bank", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(audioAssets, key = { it.id }) { item ->
            FilterChip(
              selected = item.id == uiState.activeAudioItem?.id,
              onClick = { onSelectAudioAsset(item) },
              label = { Text(item.name, maxLines = 1) },
            )
          }
        }
      }
    }

    if (audio != null) {
      item {
        Card(
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(audio.name, style = MaterialTheme.typography.headlineSmall)
                Text(audio.formatLabel, style = MaterialTheme.typography.labelMedium, color = SageTeal)
              }
              Surface(
                color = SageTeal.copy(alpha = 0.14f),
                shape = RoundedCornerShape(8.dp),
              ) {
                Text(
                  text = String.format("%.2fs", audio.durationSec),
                  style = MaterialTheme.typography.labelLarge,
                  color = SageTeal,
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
              }
            }

            // Live Waveform Oscilloscope
            Surface(
              shape = MaterialTheme.shapes.medium,
              color = MaterialTheme.colorScheme.background,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth().height(160.dp),
            ) {
              WaveformVisualizer(
                peaks = audio.waveformPeaks,
                progress = playbackState.progress,
                modifier = Modifier.fillMaxSize().padding(12.dp),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Button(
                onClick = onTogglePlay,
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = if (playbackState.isPlaying) MaterialTheme.colorScheme.error else TrailAmber,
                  ),
                modifier = Modifier.weight(1f).testTag("audio_play_stop_button"),
              ) {
                Icon(
                  imageVector = if (playbackState.isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow,
                  contentDescription = null,
                  modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(if (playbackState.isPlaying) "Stop Playback" else "Play Uncompressed PCM")
              }

              FilterChip(
                selected = playbackState.isLooping,
                onClick = onToggleLoop,
                leadingIcon = { Icon(Icons.Default.Repeat, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Loop") },
                modifier = Modifier.testTag("audio_loop_chip"),
              )
            }

            playbackState.errorMessage?.let { err ->
              Text(err, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
          }
        }
      }

      if (!audio.isWav) {
        item {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("Raw Headerless PCM Controls", style = MaterialTheme.typography.titleMedium)

              Text("Sample Rate", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(11025, 22050, 44100).forEach { rate ->
                  FilterChip(
                    selected = uiState.rawPcmSampleRate == rate,
                    onClick = { onChangeRawPcm(rate, uiState.rawPcmChannels, uiState.rawPcmBits) },
                    label = { Text("${rate}Hz") },
                  )
                }
              }

              Text("Bit Depth & Channels", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                  selected = uiState.rawPcmBits == 8,
                  onClick = { onChangeRawPcm(uiState.rawPcmSampleRate, uiState.rawPcmChannels, 8) },
                  label = { Text("8-bit") },
                )
                FilterChip(
                  selected = uiState.rawPcmBits == 16,
                  onClick = { onChangeRawPcm(uiState.rawPcmSampleRate, uiState.rawPcmChannels, 16) },
                  label = { Text("16-bit") },
                )
                FilterChip(
                  selected = uiState.rawPcmChannels == 1,
                  onClick = { onChangeRawPcm(uiState.rawPcmSampleRate, 1, uiState.rawPcmBits) },
                  label = { Text("Mono") },
                )
                FilterChip(
                  selected = uiState.rawPcmChannels == 2,
                  onClick = { onChangeRawPcm(uiState.rawPcmSampleRate, 2, uiState.rawPcmBits) },
                  label = { Text("Stereo") },
                )
              }
            }
          }
        }
      }

      item {
        Card(
          shape = MaterialTheme.shapes.medium,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column {
              Text("RATE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text("${audio.sampleRate} Hz", style = MaterialTheme.typography.titleMedium)
            }
            Column {
              Text("DEPTH", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text("${audio.bitsPerSample}-bit", style = MaterialTheme.typography.titleMedium)
            }
            Column {
              Text("CHANNELS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(if (audio.channels == 1) "Mono" else "Stereo", style = MaterialTheme.typography.titleMedium)
            }
            Column {
              Text("PCM PAYLOAD", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Text(formatBytes(audio.pcmData.size.toLong()), style = MaterialTheme.typography.titleMedium)
            }
          }
        }
      }
    } else {
      item {
        Surface(
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(Icons.Default.AudioFile, contentDescription = null, tint = SageTeal, modifier = Modifier.size(38.dp))
            Text("No Sound Loaded", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Select a .WAV or raw .PCM/.SND file from the Archive tab.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun WaveformVisualizer(
  peaks: FloatArray,
  progress: Float,
  modifier: Modifier = Modifier,
) {
  val activeColor = TrailAmber
  val inactiveColor = MaterialTheme.colorScheme.outline
  val centerLineColor = MaterialTheme.colorScheme.outlineVariant

  Canvas(modifier = modifier) {
    val midY = size.height / 2f
    drawLine(
      color = centerLineColor,
      start = Offset(0f, midY),
      end = Offset(size.width, midY),
      strokeWidth = 1.dp.toPx(),
    )

    if (peaks.isEmpty()) return@Canvas
    val barSlot = size.width / peaks.size
    val barWidth = (barSlot * 0.65f).coerceAtLeast(2f)

    for (i in peaks.indices) {
      val frac = i.toFloat() / peaks.size
      val amp = peaks[i].coerceIn(0.03f, 1f)
      val barH = amp * (size.height * 0.86f)
      val x = i * barSlot
      val color = if (frac <= progress) activeColor else inactiveColor
      drawRoundRect(
        color = color,
        topLeft = Offset(x, midY - barH / 2f),
        size = Size(barWidth, barH),
        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
      )
    }

    if (progress > 0f) {
      val headX = (progress * size.width).coerceIn(0f, size.width)
      drawLine(
        color = SageTeal,
        start = Offset(headX, 0f),
        end = Offset(headX, size.height),
        strokeWidth = 2.dp.toPx(),
      )
    }
  }
}
