package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PartsGraphData
import com.example.model.EvoAddonPart
import com.example.model.PrereqExpr
import com.example.parser.PrerequisiteExpressionParser
import com.example.ui.theme.CanyonRust
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber
import java.text.NumberFormat
import java.util.Locale

/**
 * Structured visual renderer for boolean prerequisite trees (`AND` / `OR` / parentheses)
 * used in Terminal Reality `PARTS.TXT`. Avoids spaghetti node-graph crossings while
 * making complex rules like `( ( Hood | Body ) & ( 2" | 4" ) ) | 8"+` immediately scannable.
 */
@Composable
fun PrereqLogicTree(
  expr: PrereqExpr,
  graph: PartsGraphData,
  installedIds: Set<String>,
  onJumpToPart: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  PrereqNodeBlock(
    expr = expr,
    graph = graph,
    installedIds = installedIds,
    onJumpToPart = onJumpToPart,
    depth = 0,
    modifier = modifier.testTag("prereq_logic_tree"),
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrereqNodeBlock(
  expr: PrereqExpr,
  graph: PartsGraphData,
  installedIds: Set<String>,
  onJumpToPart: (String) -> Unit,
  depth: Int,
  modifier: Modifier = Modifier,
) {
  val satisfied = PrerequisiteExpressionParser.evaluate(expr, installedIds)
  when (expr) {
    is PrereqExpr.PartRef -> {
      PrereqPartChip(
        code = expr.code,
        graph = graph,
        installedIds = installedIds,
        onClick = { onJumpToPart(expr.code) },
        modifier = modifier,
      )
    }

    is PrereqExpr.And,
    is PrereqExpr.Or -> {
      val isAnd = expr is PrereqExpr.And
      val terms = if (expr is PrereqExpr.And) expr.terms else (expr as PrereqExpr.Or).terms
      val accent: Color =
        when {
          satisfied -> SageTeal
          isAnd -> TrailAmber
          else -> TelemetryBlue
        }
      val badgeLabel = if (isAnd) "ALL OF (AND)" else "ANY OF (OR)"
      val allSimpleRefs = terms.all { it is PrereqExpr.PartRef }

      Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = if (depth == 0) 0.10f else 0.06f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = if (satisfied) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
              contentDescription = if (satisfied) "Satisfied" else "Not met",
              tint = accent,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = badgeLabel,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = accent,
            )
            if (satisfied) {
              Text(
                text = "MET",
                style = MaterialTheme.typography.labelSmall,
                color = SageTeal,
              )
            }
          }

          if (allSimpleRefs) {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              terms.forEach { term ->
                val ref = term as PrereqExpr.PartRef
                PrereqPartChip(
                  code = ref.code,
                  graph = graph,
                  installedIds = installedIds,
                  onClick = { onJumpToPart(ref.code) },
                )
              }
            }
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              terms.forEachIndexed { idx, term ->
                Row(
                  modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Box(
                    modifier =
                      Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(accent.copy(alpha = 0.55f), RoundedCornerShape(2.dp)),
                  )
                  Spacer(Modifier.width(8.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    if (!isAnd && idx > 0) {
                      Text(
                        text = "OR",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = TelemetryBlue,
                        modifier = Modifier.padding(bottom = 3.dp),
                      )
                    } else if (isAnd && idx > 0) {
                      Text(
                        text = "AND",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = TrailAmber,
                        modifier = Modifier.padding(bottom = 3.dp),
                      )
                    }
                    PrereqNodeBlock(
                      expr = term,
                      graph = graph,
                      installedIds = installedIds,
                      onJumpToPart = onJumpToPart,
                      depth = depth + 1,
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PrereqPartChip(
  code: String,
  graph: PartsGraphData,
  installedIds: Set<String>,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val part = graph.findPart(code)
  val installed = graph.isInstalled(code, installedIds)
  val tint =
    when {
      installed -> SageTeal
      part == null -> CanyonRust
      else -> MaterialTheme.colorScheme.onSurface
    }
  val borderColor =
    when {
      installed -> SageTeal
      part == null -> CanyonRust.copy(alpha = 0.6f)
      else -> MaterialTheme.colorScheme.outline
    }
  val bg =
    when {
      installed -> SageTeal.copy(alpha = 0.16f)
      part == null -> CanyonRust.copy(alpha = 0.10f)
      else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

  Surface(
    modifier =
      modifier
        .heightIn(min = 34.dp)
        .clickable(enabled = part != null, onClick = onClick)
        .testTag("prereq_chip_$code"),
    shape = RoundedCornerShape(8.dp),
    color = bg,
    border = BorderStroke(1.dp, borderColor),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = if (installed) Icons.Default.CheckCircle else Icons.Default.Lock,
        contentDescription = null,
        tint = if (installed) SageTeal else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(13.dp),
      )
      Text(
        text = part?.displayName ?: code,
        style = MaterialTheme.typography.labelSmall,
        color = tint,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/**
 * Focused visual card showing one prerequisite-gated part and its exact AND/OR requirement tree.
 */
@Composable
fun DependencyRuleCard(
  part: EvoAddonPart,
  graph: PartsGraphData,
  isSelected: Boolean,
  installedIds: Set<String>,
  onSelectPart: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isInstalled = graph.isInstalled(part.id, installedIds)
  val isUnlocked = graph.isUnlocked(part, installedIds)
  val statusTint =
    when {
      isInstalled -> SageTeal
      isUnlocked -> TrailAmber
      else -> CanyonRust
    }

  Surface(
    modifier =
      modifier
        .fillMaxWidth()
        .clickable { onSelectPart(part.id) }
        .testTag("dep_rule_card_${part.id}"),
    shape = RoundedCornerShape(14.dp),
    color =
      if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
      else MaterialTheme.colorScheme.surfaceContainer,
    border =
      BorderStroke(
        width = if (isSelected) 2.dp else 1.dp,
        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
      ),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector =
            when {
              isInstalled -> Icons.Default.CheckCircle
              isUnlocked -> Icons.Default.LockOpen
              else -> Icons.Default.Lock
            },
          contentDescription = null,
          tint = statusTint,
          modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = part.displayName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${part.category} • ${part.id}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
        part.cost?.let { cost ->
          Text(
            text = formatCurrency(cost),
            style = MaterialTheme.typography.labelMedium,
            color = TrailAmber,
          )
        }
      }

      val expr = part.prerequisiteExpr
      if (expr != null) {
        PrereqLogicTree(
          expr = expr,
          graph = graph,
          installedIds = installedIds,
          onJumpToPart = onSelectPart,
        )
      }
    }
  }
}

internal fun formatCurrency(cost: Int): String =
  NumberFormat.getCurrencyInstance(Locale.US).apply {
    maximumFractionDigits = 0
  }.format(cost)
