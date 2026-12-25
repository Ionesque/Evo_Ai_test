package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val EvoDarkColorScheme = darkColorScheme(
  primary = TrailAmber,
  onPrimary = BasaltBlack,
  primaryContainer = ColorTokens.AmberContainerDark,
  onPrimaryContainer = TrailAmberLight,
  secondary = CanyonRust,
  onSecondary = SandWhite,
  secondaryContainer = ColorTokens.RustContainerDark,
  onSecondaryContainer = SandWhite,
  tertiary = SageTeal,
  onTertiary = BasaltBlack,
  background = BasaltBlack,
  onBackground = SandWhite,
  surface = VolcanicSlate,
  onSurface = SandWhite,
  surfaceVariant = CarbonSurface,
  onSurfaceVariant = AshGray,
  surfaceContainerLow = VolcanicSlate,
  surfaceContainer = CarbonSurface,
  surfaceContainerHigh = SteelSurfaceHigh,
  outline = GraphiteOutline,
  outlineVariant = ColorTokens.SubtleBorderDark,
  error = SignalCrimson,
  onError = SandWhite,
)

private val EvoLightColorScheme = lightColorScheme(
  primary = BurntOchre,
  onPrimary = SandWhite,
  primaryContainer = ColorTokens.AmberContainerLight,
  onPrimaryContainer = DeepBasaltInk,
  secondary = CanyonRust,
  onSecondary = SandWhite,
  tertiary = SageTeal,
  onTertiary = DeepBasaltInk,
  background = CanyonParchment,
  onBackground = DeepBasaltInk,
  surface = CanyonParchment,
  onSurface = DeepBasaltInk,
  surfaceVariant = SandstoneSurface,
  onSurfaceVariant = WarmSlateInk,
  surfaceContainerLow = SandstoneSurface,
  surfaceContainer = SandstoneSurface,
  surfaceContainerHigh = SandstoneHigh,
  outline = ColorTokens.BorderLight,
  error = SignalCrimson,
  onError = SandWhite,
)

private object ColorTokens {
  val AmberContainerDark = androidx.compose.ui.graphics.Color(0xFF3A2809)
  val RustContainerDark = androidx.compose.ui.graphics.Color(0xFF421C0D)
  val SubtleBorderDark = androidx.compose.ui.graphics.Color(0xFF282E38)
  val AmberContainerLight = androidx.compose.ui.graphics.Color(0xFFFDE68A)
  val BorderLight = androidx.compose.ui.graphics.Color(0xFFD6CEC0)
}

val EvoShapes = Shapes(
  extraSmall = RoundedCornerShape(6.dp),
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(18.dp),
  extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun Evo4x4Theme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) EvoDarkColorScheme else EvoLightColorScheme
  MaterialTheme(
    colorScheme = colorScheme,
    typography = EvoTypography,
    shapes = EvoShapes,
    content = content,
  )
}
