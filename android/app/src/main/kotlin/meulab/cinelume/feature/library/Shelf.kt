package meulab.cinelume.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import meulab.cinelume.R
import meulab.cinelume.core.Item
import meulab.cinelume.ui.components.MediaCard
import meulab.cinelume.ui.components.SectionTitle
import meulab.cinelume.ui.theme.Space
import meulab.cinelume.ui.theme.metrics

/**
 * A titled horizontal row like MediaRail, with long press and per-card shape.
 * [wide] also decides which cards show their overview when [overview] is set.
 */
@Composable
internal fun Shelf(
    title: String,
    items: List<Item>,
    onOpen: (Item) -> Unit,
    onMenu: (Item) -> Unit,
    modifier: Modifier = Modifier,
    wide: (Item) -> Boolean = { false },
    overview: Boolean = false,
) {
    if (items.isEmpty()) return
    val m = metrics()
    val menuLabel = stringResource(R.string.library_options)
    Column(modifier) {
        SectionTitle(title, Modifier.padding(horizontal = m.page, vertical = Space.sm))
        LazyRow(contentPadding = PaddingValues(horizontal = m.page), horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
            items(items.distinctBy { it.id }, key = { it.id }) { item ->
                val isWide = wide(item)
                MediaCard(
                    item, { onOpen(item) }, Modifier.width(if (isWide) m.wideWidth else m.posterWidth), isWide,
                    showOverview = overview && isWide, onLongClick = { onMenu(item) }, onLongClickLabel = menuLabel,
                )
            }
        }
    }
}
