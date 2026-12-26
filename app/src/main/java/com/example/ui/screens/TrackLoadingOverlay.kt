package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.SageTeal
import kotlin.math.roundToInt

/**
 * Full-screen scrim that pauses all UI interactions while a track (.SIT/.LVL + atlas + props +
 * distant bitmap) is loading and displays determinate percentage progress and stage status.
 */
@Composable
fun TrackLoadingOverlay(
  visible: Boolean,
  trackName: String?,
  progress: Float,
  stage: String,
  modifier: Modifier = Modifier,
) {
  if (!visible) return
  val clampedProgress = progress.coerceIn(0f, 1f)
  val percent = (clampedProgress * 100f).roundToInt()
  val interactionSource = remember { MutableInteractionSource() }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.68f))
        .clickable(
          interactionSource = interactionSource,
          indication = null,
          onClick = { /* Intentionally intercept all taps while track loads */ },
        )
        .semantics { contentDescription = "Loading track ${trackName.orEmpty()} $percent percent" }
        .testTag("track_loading_overlay"),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      tonalElevation = 6.dp,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier =
        Modifier
          .padding(24.dp)
          .fillMaxWidth()
          .widthIn(max = 420.dp)
          .testTag("track_loading_card"),
    ) {
      Column(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Default.Terrain,
            contentDescription = null,
            tint = SageTeal,
            modifier = Modifier.size(28.dp),
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Loading Track",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = trackName ?: "Track Asset",
              style = MaterialTheme.typography.bodyMedium,
              color = SageTeal,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Text(
            text = "$percent%",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = SageTeal,
            modifier = Modifier.testTag("track_loading_percent"),
          )
        }

        LinearProgressIndicator(
          progress = { clampedProgress },
          color = SageTeal,
          trackColor = MaterialTheme.colorScheme.surfaceVariant,
          modifier = Modifier.fillMaxWidth().height(8.dp).testTag("track_loading_progress_bar"),
        )

        Text(
          text = stage.ifBlank { "Actions paused while track assets load…" },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.testTag("track_loading_stage"),
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text = "All controls paused until loading completes",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
      }
    }
  }
}
