package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SimCheckpoint
import com.example.data.SimOverlayState
import com.example.data.SimRaceOverlayEngine
import com.example.data.TruckDriveState
import com.example.data.TruckPhysicsProfile
import com.example.model.EvoTrackData
import com.example.model.TimeOfDay
import com.example.model.TransferCaseType
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SageTeal
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val OVERLAY_LABEL_YELLOW = Color(0xFFFDE047)
private val OVERLAY_NIGHT_PHOSPHOR = Color(0xFF88FC88)
private val OVERLAY_FINDER_GREEN = Color(0xFF22E55A)
private val OVERLAY_FINDER_RED = Color(0xFFEF4444)
private val OVERLAY_REDLINE_CRIMSON = Color(0xFFC81E1E)
private val OVERLAY_DIAL_BG = Color(0xCC0D1015)

private const val GAUGE_ANG_MIN_RAD = (0.75 * PI).toFloat()
private const val GAUGE_ANG_MAX_RAD = (2.25 * PI).toFloat()
private const val GAUGE_SWEEP_RAD = GAUGE_ANG_MAX_RAD - GAUGE_ANG_MIN_RAD
private const val MPH_TO_KPH = 1.6093472f
private const val FEET_TO_METERS = 0.3048f

@Composable
fun DrivingUpperOverlayRow(
  track: EvoTrackData,
  driveState: TruckDriveState,
  timeOfDay: TimeOfDay,
  distantBitmap: Bitmap?,
  useMetricUnits: Boolean,
  showInfoOverlay: Boolean,
  onToggleInfoOverlay: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val overlay = driveState.overlay
  val checkpoints =
    remember(track.trackStem, track.waypoints.size, track.collisionBoxes.size) {
      SimRaceOverlayEngine.resolveCheckpoints(track)
    }
  val gaugeInk = if (timeOfDay == TimeOfDay.DAY) Color.White else OVERLAY_NIGHT_PHOSPHOR
  var radarZoomed by remember { mutableStateOf(false) }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.Top,
    ) {
      // 1. Lap Status & Timer block (ported from OVERLAY.CPP::drawRaceInformation)
      LapStatusTimerCard(
        overlay = overlay,
        inkColor = gaugeInk,
        expanded = showInfoOverlay,
        onToggleExpanded = onToggleInfoOverlay,
        modifier = Modifier.weight(1.15f).testTag("drive_overlay_lap_info"),
      )

      // 2. 3D-style Checkpoint Finder Arrow (ported from OVERLAY.CPP::drawFinder)
      FinderArrowIndicator(
        overlay = overlay,
        inkColor = gaugeInk,
        useMetricUnits = useMetricUnits,
        modifier = Modifier.width(74.dp).testTag("drive_overlay_finder"),
      )

      // 3. Live Track Map / Radar
      TrackMinimapCard(
        track = track,
        checkpoints = checkpoints,
        driveState = driveState,
        distantBitmap = distantBitmap,
        inkColor = gaugeInk,
        radarZoomed = radarZoomed,
        onToggleZoom = { radarZoomed = !radarZoomed },
        modifier = Modifier.size(96.dp).testTag("drive_overlay_map"),
      )
    }

    // Transient Checkpoint / Lap completion fade banner (OVERLAY.CPP::getFadePercent)
    val bannerText =
      when {
        overlay.newLapBannerSec > 0f && overlay.lapsFinished > 0 ->
          if (overlay.newLapWasFastest) {
            "LAP ${overlay.lapsFinished} COMPLETE • NEW FASTEST ${SimRaceOverlayEngine.formatTime(overlay.previousLapTimeSec)}"
          } else {
            "LAP ${overlay.lapsFinished}/${overlay.totalLaps} COMPLETE • ${SimRaceOverlayEngine.formatTime(overlay.previousLapTimeSec)}"
          }
        overlay.newCheckpointBannerSec > 0f && overlay.totalCheckpoints > 0 ->
          "CHECKPOINT ${overlay.nextCheckpointIndex}/${overlay.totalCheckpoints}"
        else -> null
      }

    AnimatedVisibility(
      visible = bannerText != null,
      enter = fadeIn(),
      exit = fadeOut(),
      modifier = Modifier.align(Alignment.CenterHorizontally),
    ) {
      Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(0xCC0D1015),
        border = BorderStroke(1.dp, if (overlay.newLapWasFastest && overlay.newLapBannerSec > 0f) TrailAmber else SageTeal),
      ) {
        Text(
          text = bannerText.orEmpty(),
          style = MaterialTheme.typography.labelMedium,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = if (overlay.newLapWasFastest && overlay.newLapBannerSec > 0f) OVERLAY_LABEL_YELLOW else gaugeInk,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun LapStatusTimerCard(
  overlay: SimOverlayState,
  inkColor: Color,
  expanded: Boolean,
  onToggleExpanded: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeLapNumber = (overlay.lapsFinished + 1).coerceAtMost(overlay.totalLaps)
  Surface(
    onClick = onToggleExpanded,
    shape = RoundedCornerShape(12.dp),
    color = OVERLAY_DIAL_BG,
    border = BorderStroke(1.dp, inkColor.copy(alpha = 0.24f)),
    modifier = modifier.heightIn(min = 48.dp),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      TimerLineRow(
        label = "CUR",
        value = SimRaceOverlayEngine.formatTime(overlay.currentLapTimeSec),
        valueColor = inkColor,
      )
      if (expanded) {
        TimerLineRow(
          label = "PRV",
          value = SimRaceOverlayEngine.formatTime(overlay.previousLapTimeSec),
          valueColor = inkColor,
        )
        TimerLineRow(
          label = "FST",
          value = SimRaceOverlayEngine.formatTime(overlay.fastestLapTimeSec),
          valueColor = inkColor,
        )
        if (overlay.hasLeadTrail) {
          val isAhead = overlay.leadTrailSec >= 0f
          TimerLineRow(
            label = if (isAhead) "LEAD" else "TRL",
            value = SimRaceOverlayEngine.formatTime(overlay.leadTrailSec, includePlusOrMinus = true),
            valueColor = if (isAhead) SageTeal else TrailAmber,
          )
        }
      }
      Row(
        modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text =
            if (overlay.totalCheckpoints > 0) {
              String.format("LAP %02d/%02d", activeLapNumber, overlay.totalLaps)
            } else {
              "FREE RUN"
            },
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = OVERLAY_LABEL_YELLOW,
          fontSize = 10.sp,
        )
        Text(
          text =
            if (overlay.totalCheckpoints > 0) {
              String.format("CP %02d/%02d", overlay.nextCheckpointIndex + 1, overlay.totalCheckpoints)
            } else {
              if (expanded) "HIDE" else "INFO"
            },
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = inkColor.copy(alpha = 0.9f),
          fontSize = 10.sp,
        )
      }
    }
  }
}

@Composable
private fun TimerLineRow(
  label: String,
  value: String,
  valueColor: Color,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      fontFamily = JetBrainsMonoFamily,
      fontWeight = FontWeight.Bold,
      color = OVERLAY_LABEL_YELLOW,
      fontSize = 10.sp,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.labelSmall,
      fontFamily = JetBrainsMonoFamily,
      fontWeight = FontWeight.SemiBold,
      color = valueColor,
      fontSize = 10.sp,
      maxLines = 1,
    )
  }
}

@Composable
private fun FinderArrowIndicator(
  overlay: SimOverlayState,
  inkColor: Color,
  useMetricUnits: Boolean,
  modifier: Modifier = Modifier,
) {
  val arrowMainColor = if (overlay.finderIsAhead) OVERLAY_FINDER_GREEN else OVERLAY_FINDER_RED
  val arrowShadeColor = if (overlay.finderIsAhead) Color(0xFF108A36) else Color(0xFF991B1B)
  val arrowHighlightColor = if (overlay.finderIsAhead) Color(0xFF86EFAC) else Color(0xFFFCA5A5)
  val angleDeg = Math.toDegrees(overlay.finderAngleRad.toDouble()).toFloat()

  val badgeLabel =
    when {
      overlay.totalCheckpoints > 0 -> "${overlay.nextCheckpointIndex + 1}"
      overlay.finderHasTarget -> "S"
      else -> "N"
    }

  val distLabel =
    if (!overlay.finderHasTarget) {
      "—"
    } else if (useMetricUnits) {
      "${(overlay.finderDistanceFt * FEET_TO_METERS).roundToInt()}m"
    } else {
      "${overlay.finderDistanceFt.roundToInt()}ft"
    }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = OVERLAY_DIAL_BG,
    border = BorderStroke(1.dp, arrowMainColor.copy(alpha = 0.45f)),
    modifier = modifier.semantics { contentDescription = "Checkpoint finder arrow" },
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(2.dp),
      modifier = Modifier.padding(vertical = 5.dp, horizontal = 4.dp),
    ) {
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(54.dp),
      ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          val cx = size.width * 0.5f
          val cy = size.height * 0.5f
          val outerR = size.minDimension * 0.46f

          drawCircle(
            color = Color.White.copy(alpha = 0.14f),
            radius = outerR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.5.dp.toPx()),
          )

          rotate(degrees = angleDeg, pivot = Offset(cx, cy)) {
            val tipY = cy - outerR * 0.88f
            val tailY = cy + outerR * 0.72f
            val notchY = cy + outerR * 0.28f
            val wingX = outerR * 0.62f

            // Left faceted 3D wing (lit)
            val leftPath =
              Path().apply {
                moveTo(cx, tipY)
                lineTo(cx - wingX, tailY)
                lineTo(cx, notchY)
                close()
              }
            drawPath(leftPath, color = arrowMainColor)

            // Right faceted 3D wing (shaded)
            val rightPath =
              Path().apply {
                moveTo(cx, tipY)
                lineTo(cx, notchY)
                lineTo(cx + wingX, tailY)
                close()
              }
            drawPath(rightPath, color = arrowShadeColor)

            // Crisp specular edge highlight
            val outlinePath =
              Path().apply {
                moveTo(cx, tipY)
                lineTo(cx + wingX, tailY)
                lineTo(cx, notchY)
                lineTo(cx - wingX, tailY)
                close()
              }
            drawPath(
              outlinePath,
              color = arrowHighlightColor,
              style = Stroke(width = 1.2.dp.toPx()),
            )
          }
        }
        Surface(
          shape = CircleShape,
          color = Color(0xD90A0D12),
          border = BorderStroke(1.dp, inkColor.copy(alpha = 0.4f)),
        ) {
          Text(
            text = badgeLabel,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = inkColor,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
          )
        }
      }

      Text(
        text = distLabel,
        style = MaterialTheme.typography.labelSmall,
        fontFamily = JetBrainsMonoFamily,
        color = inkColor.copy(alpha = 0.88f),
        fontSize = 10.sp,
        maxLines = 1,
      )
    }
  }
}

@Composable
private fun TrackMinimapCard(
  track: EvoTrackData,
  checkpoints: List<SimCheckpoint>,
  driveState: TruckDriveState,
  distantBitmap: Bitmap?,
  inkColor: Color,
  radarZoomed: Boolean,
  onToggleZoom: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val mapImage: ImageBitmap? =
    remember(distantBitmap) {
      distantBitmap?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
  val grid = (track.terrainData?.gridSize ?: track.terrainGridSize).coerceAtLeast(1)
  val gridF = grid.toFloat()
  val activeCpIdx = driveState.overlay.nextCheckpointIndex

  Surface(
    onClick = onToggleZoom,
    shape = RoundedCornerShape(12.dp),
    color = OVERLAY_DIAL_BG,
    border = BorderStroke(1.5.dp, inkColor.copy(alpha = 0.35f)),
    modifier = modifier.semantics { contentDescription = "Track map overlay" },
  ) {
    Box(modifier = Modifier.fillMaxSize().padding(3.dp)) {
      Canvas(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))) {
        val w = size.width
        val h = size.height

        fun mapTilePoint(tx: Float, tz: Float): Offset {
          return if (!radarZoomed) {
            Offset((tx / gridF) * w, (tz / gridF) * h)
          } else {
            val viewTiles = 56f
            var dx = (tx - driveState.tileX) % gridF
            if (dx > gridF * 0.5f) dx -= gridF
            if (dx < -gridF * 0.5f) dx += gridF
            var dz = (tz - driveState.tileZ) % gridF
            if (dz > gridF * 0.5f) dz -= gridF
            if (dz < -gridF * 0.5f) dz += gridF
            Offset(
              x = w * 0.5f + (dx / viewTiles) * w,
              y = h * 0.5f + (dz / viewTiles) * h,
            )
          }
        }

        if (mapImage != null) {
          if (!radarZoomed) {
            drawImage(
              image = mapImage,
              dstOffset = IntOffset.Zero,
              dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
              alpha = 0.85f,
            )
          } else {
            val viewTiles = 56f
            val scale = gridF / viewTiles
            val centerPxX = (driveState.tileX / gridF) * w * scale
            val centerPxY = (driveState.tileZ / gridF) * h * scale
            val imgW = (w * scale).roundToInt().coerceAtLeast(1)
            val imgH = (h * scale).roundToInt().coerceAtLeast(1)
            val baseOffX = (w * 0.5f - centerPxX).roundToInt()
            val baseOffY = (h * 0.5f - centerPxY).roundToInt()
            clipRect {
              for (ox in -1..1) {
                for (oy in -1..1) {
                  val dx = baseOffX + ox * imgW
                  val dy = baseOffY + oy * imgH
                  if (dx + imgW >= 0 && dx <= w && dy + imgH >= 0 && dy <= h) {
                    drawImage(
                      image = mapImage,
                      dstOffset = IntOffset(dx, dy),
                      dstSize = IntSize(imgW, imgH),
                      alpha = 0.85f,
                    )
                  }
                }
              }
            }
          }
        } else {
          drawRect(color = Color(0xFF151921))
        }

        // Subtle darkening scrim for waypoint/player contrast
        drawRect(color = Color.Black.copy(alpha = 0.25f))

        // Draw course loop lines connecting checkpoints/waypoints
        if (checkpoints.size >= 2) {
          for (i in checkpoints.indices) {
            val a = checkpoints[i]
            val b = checkpoints[(i + 1) % checkpoints.size]
            val dTileX = kotlin.math.abs(a.tileX - b.tileX)
            val dTileZ = kotlin.math.abs(a.tileZ - b.tileZ)
            if (dTileX < gridF * 0.5f && dTileZ < gridF * 0.5f) {
              drawLine(
                color = Color.White.copy(alpha = 0.58f),
                start = mapTilePoint(a.tileX, a.tileZ),
                end = mapTilePoint(b.tileX, b.tileZ),
                strokeWidth = 1.4.dp.toPx(),
              )
            }
          }
        }

        // Draw checkpoints (active target highlighted bright green/yellow)
        for (i in checkpoints.indices) {
          val cp = checkpoints[i]
          val pt = mapTilePoint(cp.tileX, cp.tileZ)
          val isActive = i == activeCpIdx
          if (isActive) {
            drawCircle(
              color = OVERLAY_FINDER_GREEN.copy(alpha = 0.36f),
              radius = 6.dp.toPx(),
              center = pt,
            )
            drawCircle(
              color = OVERLAY_FINDER_GREEN,
              radius = 3.2.dp.toPx(),
              center = pt,
            )
          } else {
            drawCircle(
              color = OVERLAY_LABEL_YELLOW.copy(alpha = 0.82f),
              radius = 1.8.dp.toPx(),
              center = pt,
            )
          }
        }

        // Draw Player Truck directional chevron
        val playerPt = mapTilePoint(driveState.tileX, driveState.tileZ)
        rotate(degrees = driveState.headingDeg, pivot = playerPt) {
          val r = 5.5.dp.toPx()
          val chevron =
            Path().apply {
              moveTo(playerPt.x, playerPt.y - r)
              lineTo(playerPt.x + r * 0.72f, playerPt.y + r * 0.72f)
              lineTo(playerPt.x, playerPt.y + r * 0.32f)
              lineTo(playerPt.x - r * 0.72f, playerPt.y + r * 0.72f)
              close()
            }
          drawPath(chevron, color = TelemetryBlue)
          drawPath(chevron, color = Color.White, style = Stroke(width = 1.dp.toPx()))
        }
      }

      Surface(
        shape = RoundedCornerShape(4.dp),
        color = Color(0xB8090C10),
        modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp),
      ) {
        Text(
          text = if (radarZoomed) "RADAR" else "MAP",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = inkColor,
          fontSize = 8.sp,
          modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp),
        )
      }
    }
  }
}

@Composable
fun DrivingBottomGaugesRow(
  profile: TruckPhysicsProfile,
  driveState: TruckDriveState,
  timeOfDay: TimeOfDay,
  useMetricUnits: Boolean,
  showGraphicsSheet: Boolean,
  onToggleGraphics: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val gaugeInk = if (timeOfDay == TimeOfDay.DAY) Color.White else OVERLAY_NIGHT_PHOSPHOR
  val speedDisplay = if (useMetricUnits) driveState.mph * MPH_TO_KPH else driveState.mph
  val maxSpeedo = if (useMetricUnits) 280f else 140f
  val speedSkip = if (useMetricUnits) 40 else 20
  val speedUnit = if (useMetricUnits) "KPH" else "MPH"
  val redlineBucket = (profile.redlineRpm.toInt() / 1000) + 2
  val maxRpm = (redlineBucket * 1000).coerceAtLeast(5000)

  val driveModeLabel =
    when (profile.transferCaseType) {
      TransferCaseType.TWO_WD -> "2WD"
      TransferCaseType.AWD_LSD -> if (driveState.lowRange) "AWD L" else "AWD"
      TransferCaseType.FULL_TIME_4WD -> if (driveState.lowRange) "4WD L" else "4WD H"
      TransferCaseType.PART_TIME_4WD -> if (driveState.lowRange) "4WD L" else "4WD H"
    }

  BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
    val dialSize = ((maxWidth - 112.dp) * 0.5f).coerceIn(98.dp, 134.dp)

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Bottom,
    ) {
      // Left Dial: Speedometer + Scrolling Odometer (`drawSpeedo` + `drawOdom`)
      ClassicSpeedometerDial(
        speed = speedDisplay,
        maxSpeed = maxSpeedo,
        majorSkip = speedSkip,
        unitLabel = speedUnit,
        odometerText = SimRaceOverlayEngine.formatOdometer(driveState.overlay.odometerFt, useMetricUnits),
        rollingDigits = driveState.overlay.rollingOdomDigits,
        inkColor = gaugeInk,
        dialSize = dialSize,
        modifier = Modifier.testTag("drive_overlay_speedo"),
      )

      // Center Module: Gear + Transfer Case + Status + Graphics button (`drawMisc`)
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.width(96.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = OVERLAY_DIAL_BG,
          border = BorderStroke(1.dp, gaugeInk.copy(alpha = 0.28f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
          ) {
            Row(
              verticalAlignment = Alignment.Bottom,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = driveState.gearLabel,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                color = TrailAmber,
                modifier = Modifier.testTag("drive_gear_value"),
              )
              Text(
                text = "A.T.",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFamily,
                color = gaugeInk.copy(alpha = 0.85f),
                fontSize = 9.sp,
                modifier = Modifier.padding(bottom = 2.dp),
              )
            }
            Text(
              text = driveModeLabel,
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFamily,
              fontWeight = FontWeight.Bold,
              color = if (driveState.lowRange) TrailAmber else SageTeal,
              fontSize = 10.sp,
            )
            val statusText =
              when {
                driveState.isColliding -> "IMPACT"
                driveState.isAirborne -> "AIRBORNE"
                else -> "SLOPE ${driveState.slopeDeg.roundToInt()}°"
              }
            val statusColor =
              when {
                driveState.isColliding -> SignalCrimson
                driveState.isAirborne -> TrailAmber
                else -> gaugeInk.copy(alpha = 0.78f)
              }
            Text(
              text = statusText,
              style = MaterialTheme.typography.labelSmall,
              fontFamily = JetBrainsMonoFamily,
              color = statusColor,
              fontSize = 9.sp,
              maxLines = 1,
            )
          }
        }

        OutlinedButton(
          onClick = onToggleGraphics,
          shape = RoundedCornerShape(10.dp),
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
          colors =
            ButtonDefaults.outlinedButtonColors(
              containerColor = if (showGraphicsSheet) TrailAmber.copy(alpha = 0.28f) else OVERLAY_DIAL_BG,
              contentColor = gaugeInk,
            ),
          border = BorderStroke(1.dp, if (showGraphicsSheet) TrailAmber else gaugeInk.copy(alpha = 0.35f)),
          modifier =
            Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("drive_bottom_graphics_button"),
        ) {
          Icon(Icons.Default.Tune, contentDescription = "Graphics settings", modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("FX", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
      }

      // Right Dial: Tachometer + Redline Arc (`drawTach`)
      ClassicTachometerDial(
        rpm = driveState.rpm,
        maxRpm = maxRpm,
        redlineRpm = profile.redlineRpm,
        inkColor = gaugeInk,
        dialSize = dialSize,
        modifier = Modifier.testTag("drive_overlay_tach"),
      )
    }
  }
}

@Composable
private fun ClassicSpeedometerDial(
  speed: Float,
  maxSpeed: Float,
  majorSkip: Int,
  unitLabel: String,
  odometerText: String,
  rollingDigits: FloatArray,
  inkColor: Color,
  dialSize: Dp,
  modifier: Modifier = Modifier,
) {
  val textPaint =
    remember {
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
        isFakeBoldText = true
      }
    }

  Surface(
    shape = CircleShape,
    color = OVERLAY_DIAL_BG,
    border = BorderStroke(1.5.dp, inkColor.copy(alpha = 0.32f)),
    modifier = modifier.size(dialSize),
  ) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val scaleR = (size.minDimension * 0.5f) / 80f

        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(Color(0x331E293B), Color.Transparent),
              center = Offset(cx, cy),
              radius = size.minDimension * 0.48f,
            ),
          radius = size.minDimension * 0.48f,
          center = Offset(cx, cy),
        )

        textPaint.color = inkColor.toArgb()
        textPaint.textSize = 9.2f * scaleR

        val maxInt = maxSpeed.toInt()
        var sp = 0
        while (sp <= maxInt) {
          val frac = sp.toFloat() / maxSpeed
          val ang = GAUGE_ANG_MIN_RAD + frac * GAUGE_SWEEP_RAD
          val c = cos(ang)
          val s = sin(ang)
          drawLine(
            color = inkColor,
            start = Offset(cx + c * 65f * scaleR, cy + s * 65f * scaleR),
            end = Offset(cx + c * 77f * scaleR, cy + s * 77f * scaleR),
            strokeWidth = 2.0f * scaleR,
            cap = StrokeCap.Round,
          )
          val labelR = if (sp >= 100) 49f * scaleR else 53f * scaleR
          drawContext.canvas.nativeCanvas.drawText(
            sp.toString(),
            cx + c * labelR,
            cy + s * labelR + textPaint.textSize * 0.36f,
            textPaint,
          )

          if (sp < maxInt) {
            val minorAng = GAUGE_ANG_MIN_RAD + ((sp + majorSkip * 0.5f) / maxSpeed) * GAUGE_SWEEP_RAD
            val mc = cos(minorAng)
            val ms = sin(minorAng)
            drawLine(
              color = inkColor.copy(alpha = 0.78f),
              start = Offset(cx + mc * 68f * scaleR, cy + ms * 68f * scaleR),
              end = Offset(cx + mc * 77f * scaleR, cy + ms * 77f * scaleR),
              strokeWidth = 1.3f * scaleR,
              cap = StrokeCap.Round,
            )
          }
          sp += majorSkip
        }

        val speedFrac = (speed / maxSpeed).coerceIn(0f, 1.05f)
        val needleAng = GAUGE_ANG_MIN_RAD + speedFrac * GAUGE_SWEEP_RAD
        drawGaugeNeedle(cx, cy, needleAng, scaleR, inkColor)
      }

      // Integrated lower cavity: Digital speed + Scrolling 000000.0 Odometer + MPH/KPH
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
      ) {
        Text(
          text = "${speed.roundToInt()}",
          style = MaterialTheme.typography.labelLarge,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = inkColor,
          modifier = Modifier.testTag("drive_mph_value"),
        )
        Surface(
          shape = RoundedCornerShape(4.dp),
          color = Color(0xE6050709),
          border = BorderStroke(0.75.dp, inkColor.copy(alpha = 0.35f)),
          modifier = Modifier.testTag("drive_overlay_odometer"),
        ) {
          OdometerDrumRow(
            odomText = odometerText,
            rollingDigits = rollingDigits,
            inkColor = inkColor,
          )
        }
        Text(
          text = unitLabel,
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = inkColor.copy(alpha = 0.85f),
          fontSize = 8.sp,
        )
      }
    }
  }
}

@Composable
private fun OdometerDrumRow(
  odomText: String,
  rollingDigits: FloatArray,
  inkColor: Color,
) {
  Row(
    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    for (i in 0 until 8) {
      val ch = odomText.getOrNull(i) ?: '0'
      val fracOffset =
        if (i != 6 && ch in '0'..'9') {
          val target = (ch - '0').toFloat()
          val actual = rollingDigits.getOrElse(i) { target }
          (actual - target).coerceIn(-0.45f, 0.45f)
        } else {
          0f
        }
      Text(
        text = ch.toString(),
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 9.sp,
        color = if (i == 7) TrailAmber else inkColor,
        modifier = Modifier.padding(top = if (fracOffset > 0.1f) 1.dp else 0.dp),
      )
    }
  }
}

@Composable
private fun ClassicTachometerDial(
  rpm: Float,
  maxRpm: Int,
  redlineRpm: Float,
  inkColor: Color,
  dialSize: Dp,
  modifier: Modifier = Modifier,
) {
  val textPaint =
    remember {
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
        isFakeBoldText = true
      }
    }

  Surface(
    shape = CircleShape,
    color = OVERLAY_DIAL_BG,
    border = BorderStroke(1.5.dp, inkColor.copy(alpha = 0.32f)),
    modifier = modifier.size(dialSize),
  ) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
      Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val scaleR = (size.minDimension * 0.5f) / 80f

        drawCircle(
          brush =
            Brush.radialGradient(
              colors = listOf(Color(0x331E293B), Color.Transparent),
              center = Offset(cx, cy),
              radius = size.minDimension * 0.48f,
            ),
          radius = size.minDimension * 0.48f,
          center = Offset(cx, cy),
        )

        val maxRpmF = maxRpm.toFloat()

        // Redline outer band (OVERLAY.CPP::tick2 segments from redlineRpm to maxRpm)
        val redStartFrac = (redlineRpm / maxRpmF).coerceIn(0f, 1f)
        val redStartDeg = Math.toDegrees((GAUGE_ANG_MIN_RAD + redStartFrac * GAUGE_SWEEP_RAD).toDouble()).toFloat()
        val redSweepDeg = Math.toDegrees(((1f - redStartFrac) * GAUGE_SWEEP_RAD).toDouble()).toFloat()
        if (redSweepDeg > 1f) {
          val bandR = 73.5f * scaleR
          drawArc(
            color = OVERLAY_REDLINE_CRIMSON,
            startAngle = redStartDeg,
            sweepAngle = redSweepDeg,
            useCenter = false,
            topLeft = Offset(cx - bandR, cy - bandR),
            size = Size(bandR * 2f, bandR * 2f),
            style = Stroke(width = 7.5f * scaleR, cap = StrokeCap.Butt),
          )
        }

        textPaint.color = inkColor.toArgb()
        textPaint.textSize = 9.5f * scaleR

        var r = 0
        while (r <= maxRpm) {
          val frac = r.toFloat() / maxRpmF
          val ang = GAUGE_ANG_MIN_RAD + frac * GAUGE_SWEEP_RAD
          val c = cos(ang)
          val s = sin(ang)
          val tickClr = if (r >= redlineRpm) OVERLAY_FINDER_RED else inkColor
          drawLine(
            color = tickClr,
            start = Offset(cx + c * 65f * scaleR, cy + s * 65f * scaleR),
            end = Offset(cx + c * 77f * scaleR, cy + s * 77f * scaleR),
            strokeWidth = 2.0f * scaleR,
            cap = StrokeCap.Round,
          )
          val labelR = 54f * scaleR
          drawContext.canvas.nativeCanvas.drawText(
            (r / 1000).toString(),
            cx + c * labelR,
            cy + s * labelR + textPaint.textSize * 0.36f,
            textPaint,
          )

          if (r < maxRpm) {
            val thirdA = GAUGE_ANG_MIN_RAD + ((r + 333.3f) / maxRpmF) * GAUGE_SWEEP_RAD
            val thirdB = GAUGE_ANG_MIN_RAD + ((r + 666.6f) / maxRpmF) * GAUGE_SWEEP_RAD
            drawLine(
              color = inkColor.copy(alpha = 0.75f),
              start = Offset(cx + cos(thirdA) * 70f * scaleR, cy + sin(thirdA) * 70f * scaleR),
              end = Offset(cx + cos(thirdA) * 77f * scaleR, cy + sin(thirdA) * 77f * scaleR),
              strokeWidth = 1.2f * scaleR,
            )
            drawLine(
              color = inkColor.copy(alpha = 0.75f),
              start = Offset(cx + cos(thirdB) * 70f * scaleR, cy + sin(thirdB) * 70f * scaleR),
              end = Offset(cx + cos(thirdB) * 77f * scaleR, cy + sin(thirdB) * 77f * scaleR),
              strokeWidth = 1.2f * scaleR,
            )
          }
          r += 1000
        }

        val rpmFrac = (rpm / maxRpmF).coerceIn(0f, 1.05f)
        val needleAng = GAUGE_ANG_MIN_RAD + rpmFrac * GAUGE_SWEEP_RAD
        drawGaugeNeedle(cx, cy, needleAng, scaleR, inkColor)
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
      ) {
        Text(
          text = "${rpm.roundToInt()}",
          style = MaterialTheme.typography.labelLarge,
          fontFamily = JetBrainsMonoFamily,
          fontWeight = FontWeight.Bold,
          color = if (rpm >= redlineRpm) OVERLAY_FINDER_RED else inkColor,
          modifier = Modifier.testTag("drive_rpm_value"),
        )
        Text(
          text = "x1000/min",
          style = MaterialTheme.typography.labelSmall,
          fontFamily = JetBrainsMonoFamily,
          color = inkColor.copy(alpha = 0.85f),
          fontSize = 8.sp,
        )
      }
    }
  }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGaugeNeedle(
  cx: Float,
  cy: Float,
  angleRad: Float,
  scaleR: Float,
  inkColor: Color,
) {
  val cosA = cos(angleRad)
  val sinA = sin(angleRad)
  val perpX = -sinA
  val perpY = cosA

  val tipX = cx + cosA * 66f * scaleR
  val tipY = cy + sinA * 66f * scaleR
  val tailX = cx - cosA * 14f * scaleR
  val tailY = cy - sinA * 14f * scaleR
  val halfBase = 3.6f * scaleR

  val needlePath =
    Path().apply {
      moveTo(tipX, tipY)
      lineTo(tailX + perpX * halfBase, tailY + perpY * halfBase)
      lineTo(tailX - perpX * halfBase, tailY - perpY * halfBase)
      close()
    }
  drawPath(needlePath, color = Color(0xFFFF4D2D))
  drawPath(needlePath, color = inkColor.copy(alpha = 0.7f), style = Stroke(width = 0.8f * scaleR))

  // Center pivot cap
  drawCircle(color = Color(0xFF1F242D), radius = 6.5f * scaleR, center = Offset(cx, cy))
  drawCircle(color = inkColor.copy(alpha = 0.8f), radius = 6.5f * scaleR, center = Offset(cx, cy), style = Stroke(width = 1.2f * scaleR))
}
