package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import kotlin.math.hypot

/**
 * Dual translucent virtual joystick overlay for Free Camera exploration across the endless track.
 * Uses independent `awaitEachGesture` handlers so Move and Look sticks support simultaneous
 * multi-touch input, plus hold-to-elevate Up/Down buttons for flying above props and collision boxes.
 */
@Composable
fun FreeCamJoystickOverlay(
  onStepCamera: (moveX: Float, moveY: Float, lookX: Float, lookY: Float, elevDelta: Float, dtSec: Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  var moveX by remember { mutableFloatStateOf(0f) }
  var moveY by remember { mutableFloatStateOf(0f) }
  var lookX by remember { mutableFloatStateOf(0f) }
  var lookY by remember { mutableFloatStateOf(0f) }
  var elevateUp by remember { mutableStateOf(false) }
  var elevateDown by remember { mutableStateOf(false) }

  val hasInput =
    moveX != 0f || moveY != 0f || lookX != 0f || lookY != 0f || elevateUp || elevateDown

  LaunchedEffect(hasInput) {
    if (!hasInput) return@LaunchedEffect
    var lastNanos = withFrameNanos { it }
    while (true) {
      val now = withFrameNanos { it }
      val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
      lastNanos = now
      val elev = (if (elevateUp) 1f else 0f) + (if (elevateDown) -1f else 0f)
      onStepCamera(moveX, moveY, lookX, lookY, elev, dtSec)
    }
  }

  Row(
    modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Bottom,
  ) {
    // Left stick: Move (Strafe X, Forward/Back Y)
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      VirtualJoystickPad(
        label = "Move",
        accentColor = SageTeal,
        onAxisChanged = { x, y ->
          moveX = x
          moveY = y
        },
        modifier = Modifier.testTag("freecam_move_joystick"),
      )
      Text(
        text = "MOVE",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
      )
    }

    // Right side: Altitude hold buttons + Look stick
    Row(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.Bottom,
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 18.dp),
      ) {
        HoldAltitudeButton(
          icon = Icons.Default.ArrowUpward,
          contentDesc = "Raise free camera altitude",
          active = elevateUp,
          onPressedChanged = { elevateUp = it },
          modifier = Modifier.testTag("freecam_elevate_up"),
        )
        HoldAltitudeButton(
          icon = Icons.Default.ArrowDownward,
          contentDesc = "Lower free camera altitude",
          active = elevateDown,
          onPressedChanged = { elevateDown = it },
          modifier = Modifier.testTag("freecam_elevate_down"),
        )
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        VirtualJoystickPad(
          label = "Look",
          accentColor = TelemetryBlue,
          onAxisChanged = { x, y ->
            lookX = x
            lookY = y
          },
          modifier = Modifier.testTag("freecam_look_joystick"),
        )
        Text(
          text = "LOOK",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        )
      }
    }
  }
}

@Composable
private fun HoldAltitudeButton(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  contentDesc: String,
  active: Boolean,
  onPressedChanged: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val bg =
    if (active) {
      MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f)
    } else {
      MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    }
  val border =
    if (active) {
      MaterialTheme.colorScheme.primary
    } else {
      MaterialTheme.colorScheme.outlineVariant
    }
  Surface(
    shape = CircleShape,
    color = bg,
    border = BorderStroke(1.dp, border),
    modifier =
      modifier
        .size(48.dp)
        .semantics { contentDescription = contentDesc }
        .pointerInput(Unit) {
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            onPressedChanged(true)
            try {
              do {
                val event = awaitPointerEvent()
              } while (event.changes.any { it.pressed })
            } finally {
              onPressedChanged(false)
            }
          }
        },
  ) {
    Box(contentAlignment = Alignment.Center) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(22.dp),
      )
    }
  }
}

@Composable
private fun VirtualJoystickPad(
  label: String,
  accentColor: Color,
  size: Dp = 116.dp,
  onAxisChanged: (x: Float, y: Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  var thumbOffset by remember { mutableStateOf(Offset.Zero) }
  var isDragging by remember { mutableStateOf(false) }

  val baseColor = MaterialTheme.colorScheme.surface.copy(alpha = if (isDragging) 0.74f else 0.56f)
  val ringColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)

  Box(
    modifier =
      modifier
        .size(size)
        .semantics { contentDescription = "$label joystick" }
        .pointerInput(Unit) {
          awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointerId = down.id
            val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
            val maxRadius = (minOf(this.size.width, this.size.height) * 0.36f).coerceAtLeast(1f)

            fun updateFromPos(pos: Offset) {
              val raw = pos - center
              val dist = hypot(raw.x, raw.y)
              val clamped =
                if (dist > maxRadius) {
                  Offset(raw.x / dist * maxRadius, raw.y / dist * maxRadius)
                } else {
                  raw
                }
              thumbOffset = clamped
              // X: right is +, Y: up is + (invert screen Y)
              onAxisChanged(clamped.x / maxRadius, -clamped.y / maxRadius)
            }

            isDragging = true
            down.consume()
            updateFromPos(down.position)

            try {
              while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                if (!change.pressed) {
                  change.consume()
                  break
                }
                change.consume()
                updateFromPos(change.position)
              }
            } finally {
              isDragging = false
              thumbOffset = Offset.Zero
              onAxisChanged(0f, 0f)
            }
          }
        },
  ) {
    Canvas(modifier = Modifier.matchParentSize()) {
      val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
      val outerR = minOf(this.size.width, this.size.height) * 0.48f
      val guideR = outerR * 0.62f

      drawCircle(color = baseColor, radius = outerR, center = center)
      drawCircle(color = if (isDragging) accentColor.copy(alpha = 0.8f) else ringColor, radius = outerR, center = center, style = Stroke(width = 2.dp.toPx()))
      drawCircle(color = ringColor.copy(alpha = 0.4f), radius = guideR, center = center, style = Stroke(width = 1.dp.toPx()))

      // Subtle crosshair guides
      drawLine(color = ringColor.copy(alpha = 0.35f), start = Offset(center.x - outerR * 0.7f, center.y), end = Offset(center.x + outerR * 0.7f, center.y), strokeWidth = 1.dp.toPx())
      drawLine(color = ringColor.copy(alpha = 0.35f), start = Offset(center.x, center.y - outerR * 0.7f), end = Offset(center.x, center.y + outerR * 0.7f), strokeWidth = 1.dp.toPx())

      // Thumb nub
      val thumbCenter = center + thumbOffset
      drawCircle(color = accentColor.copy(alpha = if (isDragging) 0.88f else 0.68f), radius = outerR * 0.34f, center = thumbCenter)
      drawCircle(color = Color.White.copy(alpha = 0.75f), radius = outerR * 0.34f, center = thumbCenter, style = Stroke(width = 1.5.dp.toPx()))
    }
  }
}
