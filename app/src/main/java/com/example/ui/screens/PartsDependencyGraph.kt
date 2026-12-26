package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PartsGraphData
import com.example.model.EvoAddonPart
import com.example.ui.theme.CanyonRust
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber
import java.text.NumberFormat
import java.util.Locale

private data class NodeAnchors(
  val leftCenter: Offset,
  val rightCenter: Offset,
)

@Composable
fun PartsDependencyGraph(
  graph: PartsGraphData,
  visiblePartIds: Set<String>,
  selectedPartId: String?,
  installedIds: Set<String>,
  onSelectPart: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val visibleColumns =
    remember(graph, visiblePartIds) {
      graph.columns
        .map { col -> col.filter { it.id in visiblePartIds } }
        .filter { it.isNotEmpty() }
    }

  val upstreamIds =
    remember(graph, selectedPartId) {
      if (selectedPartId != null) graph.upstreamChain(selectedPartId) else emptySet()
    }
  val downstreamIds =
    remember(graph, selectedPartId) {
      if (selectedPartId != null) graph.downstreamChain(selectedPartId) else emptySet()
    }

  val hScroll = rememberScrollState()
  val nodeCoords = remember(visiblePartIds, graph) { mutableStateMapOf<String, LayoutCoordinates>() }
  var graphRootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

  val defaultEdgeColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
  val upstreamColor = TrailAmber
  val downstreamColor = TelemetryBlue
  val satisfiedColor = SageTeal

  Surface(
    modifier = modifier.fillMaxWidth().testTag("parts_dependency_graph"),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      // Compact color legend bar
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        GraphLegendDot(color = TrailAmber, label = "Prereq")
        GraphLegendDot(color = TelemetryBlue, label = "Unlocks")
        GraphLegendDot(color = SageTeal, label = "Installed / Met")
        Text(
          text = "Scroll sideways for tiers →",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .horizontalScroll(hScroll)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .onGloballyPositioned { graphRootCoords = it },
      ) {
        // Compute anchor positions relative to graphRootCoords
        val anchorsById = mutableMapOf<String, NodeAnchors>()
        val root = graphRootCoords
        if (root != null && root.isAttached) {
          nodeCoords.forEach { (id, coords) ->
            if (coords.isAttached) {
              val topLeft = root.localPositionOf(coords, Offset.Zero)
              val w = coords.size.width.toFloat()
              val h = coords.size.height.toFloat()
              anchorsById[id] =
                NodeAnchors(
                  leftCenter = Offset(topLeft.x, topLeft.y + h * 0.5f),
                  rightCenter = Offset(topLeft.x + w, topLeft.y + h * 0.5f),
                )
            }
          }
        }

        // Underlying Bezier connector arrows
        Canvas(modifier = Modifier.matchParentSize()) {
          val canonicalByLower = graph.partsById.keys.associateBy { it.lowercase() }
          graph.partsById.values.forEach { target ->
            if (target.id !in visiblePartIds) return@forEach
            val end = anchorsById[target.id]?.leftCenter ?: return@forEach
            target.prerequisites.forEach { reqRaw ->
              val srcId = canonicalByLower[reqRaw.lowercase()] ?: return@forEach
              if (srcId !in visiblePartIds) return@forEach
              val start = anchorsById[srcId]?.rightCenter ?: return@forEach

              val isUpstreamEdge =
                selectedPartId != null &&
                  ((target.id == selectedPartId && srcId in upstreamIds) ||
                    (target.id in upstreamIds && srcId in upstreamIds))
              val isDownstreamEdge =
                selectedPartId != null &&
                  ((srcId == selectedPartId && target.id in downstreamIds) ||
                    (srcId in downstreamIds && target.id in downstreamIds))
              val bothInstalled =
                installedIds.any { it.equals(srcId, ignoreCase = true) } &&
                  installedIds.any { it.equals(target.id, ignoreCase = true) }
              val srcInstalled = installedIds.any { it.equals(srcId, ignoreCase = true) }

              val edgeColor =
                when {
                  isUpstreamEdge -> upstreamColor
                  isDownstreamEdge -> downstreamColor
                  bothInstalled -> satisfiedColor
                  srcInstalled -> satisfiedColor.copy(alpha = 0.65f)
                  else -> defaultEdgeColor
                }
              val strokeW =
                when {
                  isUpstreamEdge || isDownstreamEdge -> 5.5f
                  bothInstalled -> 4.0f
                  else -> 2.4f
                }

              val dx = ((end.x - start.x) * 0.5f).coerceAtLeast(36f)
              val path =
                Path().apply {
                  moveTo(start.x, start.y)
                  cubicTo(
                    start.x + dx,
                    start.y,
                    end.x - dx,
                    end.y,
                    end.x,
                    end.y,
                  )
                }
              drawPath(
                path = path,
                color = edgeColor,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
              )

              // Crisp arrowhead pointing into target left edge
              val arrowLen = if (isUpstreamEdge || isDownstreamEdge) 13f else 9f
              val arrowHalf = arrowLen * 0.55f
              val headPath =
                Path().apply {
                  moveTo(end.x, end.y)
                  lineTo(end.x - arrowLen, end.y - arrowHalf)
                  lineTo(end.x - arrowLen, end.y + arrowHalf)
                  close()
                }
              drawPath(path = headPath, color = edgeColor)
            }
          }
        }

        // Foreground topological columns
        Row(
          horizontalArrangement = Arrangement.spacedBy(38.dp),
          verticalAlignment = Alignment.Top,
          modifier = Modifier.padding(bottom = 12.dp),
        ) {
          visibleColumns.forEachIndexed { colIdx, colParts ->
            val tierLabel = graph.depthById[colParts.first().id] ?: colIdx
            Column(
              modifier = Modifier.width(172.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
              ) {
                Text(
                  text = if (tierLabel == 0) "TIER 0 • BASE" else "TIER $tierLabel • UPGRADE",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
              }

              colParts.forEach { part ->
                val isSelected = part.id == selectedPartId
                val isUpstream = part.id in upstreamIds
                val isDownstream = part.id in downstreamIds
                val isInstalled = installedIds.any { it.equals(part.id, ignoreCase = true) }
                val missingReqs = graph.missingPrereqsFor(part, installedIds)
                val isUnlocked = missingReqs.isEmpty()

                PartGraphNodeCard(
                  part = part,
                  isSelected = isSelected,
                  isUpstream = isUpstream,
                  isDownstream = isDownstream,
                  isInstalled = isInstalled,
                  isUnlocked = isUnlocked,
                  onPositioned = { coords -> nodeCoords[part.id] = coords },
                  onClick = { onSelectPart(part.id) },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PartGraphNodeCard(
  part: EvoAddonPart,
  isSelected: Boolean,
  isUpstream: Boolean,
  isDownstream: Boolean,
  isInstalled: Boolean,
  isUnlocked: Boolean,
  onPositioned: (LayoutCoordinates) -> Unit,
  onClick: () -> Unit,
) {
  val borderColor =
    when {
      isSelected -> MaterialTheme.colorScheme.primary
      isUpstream -> TrailAmber
      isDownstream -> TelemetryBlue
      isInstalled -> SageTeal
      else -> MaterialTheme.colorScheme.outlineVariant
    }
  val bgColor =
    when {
      isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
      isInstalled -> SageTeal.copy(alpha = 0.14f)
      isUpstream -> TrailAmber.copy(alpha = 0.12f)
      isDownstream -> TelemetryBlue.copy(alpha = 0.12f)
      else -> MaterialTheme.colorScheme.surfaceContainer
    }
  val statusIcon =
    when {
      isInstalled -> Icons.Default.CheckCircle
      isUnlocked -> Icons.Default.LockOpen
      else -> Icons.Default.Lock
    }
  val statusTint =
    when {
      isInstalled -> SageTeal
      isUnlocked -> TrailAmber
      else -> CanyonRust
    }

  Surface(
    modifier =
      Modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .onGloballyPositioned(onPositioned)
        .clickable(onClick = onClick)
        .testTag("part_node_${part.id}"),
    shape = RoundedCornerShape(12.dp),
    color = bgColor,
    border = BorderStroke(if (isSelected || isUpstream || isDownstream) 2.dp else 1.dp, borderColor),
    tonalElevation = if (isSelected) 4.dp else 1.dp,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = statusIcon,
          contentDescription =
            when {
              isInstalled -> "Installed"
              isUnlocked -> "Unlocked"
              else -> "Locked"
            },
          tint = statusTint,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = part.displayName,
          style = MaterialTheme.typography.labelLarge,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = part.cost?.let { formatCurrency(it) } ?: part.category,
          style = MaterialTheme.typography.labelSmall,
          color = if (part.cost != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        if (part.prerequisites.isNotEmpty()) {
          Spacer(Modifier.width(4.dp))
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
          ) {
            Text(
              text = "req:${part.prerequisites.size}",
              style = MaterialTheme.typography.labelSmall,
              color = TrailAmber,
              modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun GraphLegendDot(
  color: androidx.compose.ui.graphics.Color,
  label: String,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Surface(
      modifier = Modifier.size(10.dp),
      shape = RoundedCornerShape(5.dp),
      color = color,
      content = {},
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

internal fun formatCurrency(cost: Int): String =
  NumberFormat.getCurrencyInstance(Locale.US).apply {
    maximumFractionDigits = 0
  }.format(cost)
