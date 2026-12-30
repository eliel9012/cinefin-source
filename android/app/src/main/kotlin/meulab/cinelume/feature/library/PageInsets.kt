package meulab.cinelume.feature.library

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import meulab.cinelume.ui.theme.metrics

/** Sides and bottom of a page inside the shell. On tablets the side rail already covers the start edge. */
@Composable
internal fun Modifier.pageInsets(): Modifier {
    val sides = if (metrics().compact) WindowInsetsSides.Horizontal else WindowInsetsSides.End
    return windowInsetsPadding(WindowInsets.safeDrawing.only(sides + WindowInsetsSides.Bottom))
}
