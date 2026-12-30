package meulab.cinelume.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Same palette and rhythm as DesignSystem.swift in the Apple app. Always dark, like a cinema. */
object Brand {
    val Amber = Color(0xFFFFB310)
    val OnAmber = Color(0xFF1C1200)
    val Ink = Color(0xFF000000)
    val Surface = Color(0xFF161618)
    val SurfaceHigh = Color(0xFF232326)
    val Muted = Color(0xFFA0A0A8)
    val Curtain = Color(0xFF3A0B16)
}

object Space {
    val xs = 4.dp; val sm = 8.dp; val md = 12.dp; val lg = 16.dp; val xl = 24.dp; val xxl = 32.dp; val xxxl = 48.dp
}

object Radius { val poster = 16.dp; val card = 20.dp; val chip = 10.dp }

/** Sizes that change between phone-width and tablet-width windows. */
data class Metrics(
    val compact: Boolean,
    val page: Dp, val gutter: Dp, val posterWidth: Dp, val wideWidth: Dp, val gridMin: Dp, val detailPoster: Dp,
)

@Composable
@ReadOnlyComposable
fun metrics(): Metrics =
    if (LocalConfiguration.current.screenWidthDp < 600) Metrics(true, 16.dp, 12.dp, 110.dp, 196.dp, 104.dp, 220.dp)
    else Metrics(false, 24.dp, 20.dp, 164.dp, 260.dp, 150.dp, 280.dp)

private val Colors = darkColorScheme(
    primary = Brand.Amber, onPrimary = Brand.OnAmber,
    primaryContainer = Brand.Amber, onPrimaryContainer = Brand.OnAmber,
    secondary = Brand.Amber, onSecondary = Brand.OnAmber,
    secondaryContainer = Color(0xFF3B2C08), onSecondaryContainer = Brand.Amber,
    background = Brand.Ink, onBackground = Color.White,
    surface = Brand.Ink, onSurface = Color.White,
    surfaceVariant = Brand.SurfaceHigh, onSurfaceVariant = Brand.Muted,
    surfaceContainerLowest = Brand.Ink, surfaceContainerLow = Brand.Surface, surfaceContainer = Brand.Surface,
    surfaceContainerHigh = Brand.SurfaceHigh, surfaceContainerHighest = Color(0xFF2E2E32),
    outline = Color(0xFF5A5A62), outlineVariant = Color(0xFF34343A),
)

@Composable
fun CinelumeTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = Colors,
    shapes = Shapes(small = RoundedCornerShape(Radius.chip), medium = RoundedCornerShape(Radius.poster), large = RoundedCornerShape(Radius.card)),
    content = content,
)
