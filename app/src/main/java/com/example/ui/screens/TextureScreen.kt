package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.ViewInAr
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DecodedTexture
import com.example.model.EvoAssetItem
import com.example.model.EvoAssetType
import com.example.model.RawPixelFormat
import com.example.parser.UncompressedImageDecoder
import com.example.ui.EvoStudioUiState
import com.example.ui.theme.SageTeal
import com.example.ui.theme.TelemetryBlue
import com.example.ui.theme.TrailAmber

@Composable
fun TextureScreen(
  uiState: EvoStudioUiState,
  onSelectTextureAsset: (EvoAssetItem) -> Unit,
  onChangeRawConfig: (width: Int?, height: Int?, format: RawPixelFormat?, palette: EvoAssetItem?) -> Unit,
  onToggleApplyOpa: () -> Unit,
  onToggleCrispPixels: () -> Unit,
  onApplyToStage: (DecodedTexture) -> Unit,
  modifier: Modifier = Modifier,
) {
  val textureAssets =
    uiState.catalog.filter { item ->
      (item.type == EvoAssetType.TEXTURE_RAW ||
        item.type == EvoAssetType.TEXTURE_OPA ||
        item.type == EvoAssetType.TEXTURE_IMAGE ||
        item.type == EvoAssetType.PALETTE_ACT) &&
        !com.example.ui.isTrackTerrainRawAsset(item, uiState.catalog)
    }
  val paletteAssets = uiState.catalog.filter { it.type == EvoAssetType.PALETTE_ACT }
  val decoded = uiState.decodedTexture

  val imageBitmap =
    remember(decoded) {
      decoded?.let { UncompressedImageDecoder.toBitmapOrNull(it)?.asImageBitmap() }
    }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    if (textureAssets.isNotEmpty()) {
      item {
        Text("Loaded Images & Palettes", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(textureAssets, key = { it.id }) { item ->
            FilterChip(
              selected = item.id == uiState.activeTextureItem?.id,
              onClick = { onSelectTextureAsset(item) },
              label = { Text(item.name, maxLines = 1) },
            )
          }
        }
      }
    }

    if (decoded != null && imageBitmap != null) {
      item {
        Card(
          shape = MaterialTheme.shapes.large,
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(decoded.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                  text = "${decoded.width} × ${decoded.height} px • ${decoded.formatLabel}",
                  style = MaterialTheme.typography.labelMedium,
                  color = TelemetryBlue,
                )
                decoded.opaName?.let { opa ->
                  Text(
                    text = "Opacity Map: $opa",
                    style = MaterialTheme.typography.labelSmall,
                    color = SageTeal,
                  )
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (uiState.activeTextureItem?.type != EvoAssetType.TEXTURE_OPA && uiState.activeTextureItem?.type != EvoAssetType.PALETTE_ACT) {
                  FilterChip(
                    selected = uiState.applyOpaInWorkbench,
                    onClick = onToggleApplyOpa,
                    label = { Text(if (uiState.applyOpaInWorkbench) ".OPA On" else ".OPA Off") },
                  )
                }
                FilterChip(
                  selected = uiState.crispPixelFilter,
                  onClick = onToggleCrispPixels,
                  leadingIcon = { Icon(Icons.Default.Gradient, contentDescription = null, modifier = Modifier.size(16.dp)) },
                  label = { Text(if (uiState.crispPixelFilter) "Nearest" else "Smooth") },
                )
              }
            }

            // Checkerboard alpha backdrop + decoded pixel image
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .aspectRatio(1f)
                  .clip(MaterialTheme.shapes.medium),
            ) {
              CheckerboardBackground(modifier = Modifier.fillMaxSize())
              Image(
                bitmap = imageBitmap,
                contentDescription = "Decoded texture ${decoded.name}",
                contentScale = ContentScale.Fit,
                filterQuality = if (uiState.crispPixelFilter) FilterQuality.None else FilterQuality.Medium,
                modifier = Modifier.fillMaxSize().padding(8.dp),
              )
            }

            Button(
              onClick = { onApplyToStage(decoded) },
              colors = ButtonDefaults.buttonColors(containerColor = TrailAmber),
              modifier = Modifier.fillMaxWidth().testTag("apply_texture_to_stage_button"),
            ) {
              Icon(Icons.Default.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Bind Texture to 3D Stage")
            }
          }
        }
      }

      // Raw Decoder Controls when viewing a .RAW file
      if (uiState.activeTextureItem?.type == EvoAssetType.TEXTURE_RAW) {
        item {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("Uncompressed RAW Layout Override", style = MaterialTheme.typography.titleMedium)

              Text("Pixel Encoding", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RawPixelFormat.entries) { fmt ->
                  val active = (uiState.rawFormatOverride == fmt) || (uiState.rawFormatOverride == null && decoded.formatLabel == fmt.label)
                  FilterChip(
                    selected = active,
                    onClick = {
                      onChangeRawConfig(
                        uiState.rawWidthOverride,
                        uiState.rawHeightOverride,
                        fmt,
                        uiState.selectedActPaletteItem,
                      )
                    },
                    label = { Text(fmt.name) },
                  )
                }
              }

              Text("Dimension Presets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              val presets = listOf(64 to 64, 128 to 128, 256 to 256, 512 to 512)
              LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets) { (w, h) ->
                  FilterChip(
                    selected = decoded.width == w && decoded.height == h,
                    onClick = {
                      onChangeRawConfig(w, h, uiState.rawFormatOverride, uiState.selectedActPaletteItem)
                    },
                    label = { Text("${w}×${h}") },
                  )
                }
              }

              if (paletteAssets.isNotEmpty()) {
                Text("ACT Color Table", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  items(paletteAssets, key = { it.id }) { pal ->
                    FilterChip(
                      selected = pal.name == decoded.paletteName,
                      onClick = {
                        onChangeRawConfig(
                          uiState.rawWidthOverride,
                          uiState.rawHeightOverride,
                          RawPixelFormat.INDEXED_8,
                          pal,
                        )
                      },
                      leadingIcon = { Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(16.dp)) },
                      label = { Text(pal.name) },
                    )
                  }
                }
              }
            }
          }
        }
      }

      // 256-Color Palette Strip if present
      val paletteColors = decoded.paletteColors
      if (paletteColors != null && paletteColors.isNotEmpty()) {
        item {
          Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = "256-Entry Palette (${decoded.paletteName ?: "Grayscale Ramp"})",
                style = MaterialTheme.typography.titleMedium,
                color = SageTeal,
              )
              Canvas(
                modifier = Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(8.dp)),
              ) {
                val cols = 32
                val rows = 8
                val cellW = size.width / cols
                val cellH = size.height / rows
                for (r in 0 until rows) {
                  for (c in 0 until cols) {
                    val idx = r * cols + c
                    if (idx < paletteColors.size) {
                      drawRect(
                        color = Color(paletteColors[idx]),
                        topLeft = Offset(c * cellW, r * cellH),
                        size = Size(cellW + 0.5f, cellH + 0.5f),
                      )
                    }
                  }
                }
              }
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
            Icon(Icons.Default.Image, contentDescription = null, tint = TelemetryBlue, modifier = Modifier.size(38.dp))
            Text("No Texture Loaded", style = MaterialTheme.typography.titleLarge)
            Text(
              text = "Pick a .RAW, .ACT, .TGA, or .BMP image from the Archive tab.",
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
private fun CheckerboardBackground(modifier: Modifier = Modifier) {
  Canvas(modifier = modifier.background(Color(0xFF1A1D24))) {
    val cell = 20.dp.toPx()
    val cols = (size.width / cell).toInt() + 1
    val rows = (size.height / cell).toInt() + 1
    for (r in 0..rows) {
      for (c in 0..cols) {
        if ((r + c) % 2 == 0) {
          drawRect(
            color = Color(0xFF232832),
            topLeft = Offset(c * cell, r * cell),
            size = Size(cell, cell),
          )
        }
      }
    }
  }
}
