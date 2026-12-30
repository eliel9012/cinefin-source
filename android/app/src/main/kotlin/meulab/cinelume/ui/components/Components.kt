package meulab.cinelume.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.ImageKind
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.ui.theme.*

/** Loading / failed / ready, for every screen that fetches. */
sealed interface Load<out T> {
    data object Busy : Load<Nothing>
    data class Failed(val error: Throwable) : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

@Composable
fun errorText(error: Throwable): String = when (error) {
    is ApiException.Unreachable -> stringResource(R.string.common_error_unreachable)
    is ApiException.Http -> stringResource(R.string.common_error_server, error.code)
    else -> stringResource(R.string.common_error_generic)
}

@Composable
fun BusyBox(modifier: Modifier = Modifier.fillMaxSize()) {
    val label = stringResource(R.string.common_loading)
    Box(modifier, Alignment.Center) { CircularProgressIndicator(Modifier.semantics { contentDescription = label }) }
}

@Composable
fun MessageBox(text: String, modifier: Modifier = Modifier.fillMaxSize(), actionLabel: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.padding(Space.xl), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(text, textAlign = TextAlign.Center, color = Brand.Muted, modifier = Modifier.widthIn(max = 420.dp))
        if (actionLabel != null) {
            Spacer(Modifier.height(Space.lg))
            Button(onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun ErrorBox(error: Throwable, onRetry: () -> Unit, modifier: Modifier = Modifier.fillMaxSize()) =
    MessageBox(errorText(error), modifier, stringResource(R.string.common_try_again), onRetry)

/** 2:3 art for a movie, series, season. Falls back to the parent series. */
fun posterUrl(api: JellyfinApi, item: Item, width: Int): String? = when {
    item.type == "Episode" && item.seriesId != null -> api.image(item.seriesId, ImageKind.Primary, item.seriesPrimaryTag, width)
    item.imageTags["Primary"] != null -> api.image(item.id, ImageKind.Primary, item.imageTags["Primary"], width)
    item.type == "Audio" && item.albumId != null && item.albumPrimaryTag != null -> api.image(item.albumId, ImageKind.Primary, item.albumPrimaryTag, width)
    item.seriesId != null && item.seriesPrimaryTag != null -> api.image(item.seriesId, ImageKind.Primary, item.seriesPrimaryTag, width)
    else -> null
}

/** 16:9 art: the episode still, a thumb, or a backdrop. */
fun wideUrl(api: JellyfinApi, item: Item, width: Int): String? = when {
    item.type == "Episode" && item.imageTags["Primary"] != null -> api.image(item.id, ImageKind.Primary, item.imageTags["Primary"], width)
    item.imageTags["Thumb"] != null -> api.image(item.id, ImageKind.Thumb, item.imageTags["Thumb"], width)
    item.backdropTags.isNotEmpty() -> api.image(item.id, ImageKind.Backdrop, item.backdropTags.first(), width)
    item.parentThumbId != null -> api.image(item.parentThumbId, ImageKind.Thumb, item.parentThumbTag, width)
    item.parentBackdropId != null -> api.image(item.parentBackdropId, ImageKind.Backdrop, item.parentBackdropTags.firstOrNull(), width)
    else -> null
}

/** Artwork with a quiet placeholder underneath, so a missing image never leaves a hole. */
@Composable
fun Artwork(model: Any?, type: String, modifier: Modifier = Modifier, corner: Dp = Radius.poster) {
    Box(modifier.clip(RoundedCornerShape(corner)).background(Brand.SurfaceHigh), Alignment.Center) {
        val icon = when (type) {
            "Series", "Season", "Episode" -> Icons.Rounded.Tv
            "MusicAlbum", "Audio", "Playlist" -> Icons.Rounded.Album
            "MusicArtist", "Person" -> Icons.Rounded.Person
            "CollectionFolder", "Folder", "BoxSet" -> Icons.Rounded.Folder
            else -> Icons.Rounded.Movie
        }
        Icon(icon, null, tint = Color(0xFF55555E), modifier = Modifier.fillMaxSize(0.3f))
        if (model != null) AsyncImage(model, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun ProgressSliver(progress: Float, modifier: Modifier = Modifier) = LinearProgressIndicator(
    progress = { progress }, modifier = modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
    color = Brand.Amber, trackColor = Color.Black.copy(alpha = 0.55f), gapSize = 0.dp, drawStopIndicator = {},
)

@Composable
fun itemSubtitle(item: Item): String? = when (item.type) {
    "Episode" -> listOfNotNull(episodeCode(item), item.name.ifEmpty { null }).joinToString(" · ")
    "MusicAlbum", "Audio" -> item.albumArtist ?: item.artists.firstOrNull()
    else -> item.year?.toString()
}

@Composable
fun episodeCode(item: Item): String? {
    val season = item.parentIndex ?: return null
    return stringResource(R.string.common_episode_code, season, item.index ?: return null)
}

/** The standard card. [wide] gives 16:9 art; otherwise 2:3, or square for music. */
@Composable
fun MediaCard(
    item: Item, onClick: () -> Unit, modifier: Modifier = Modifier, wide: Boolean = false, showOverview: Boolean = false,
    onLongClick: (() -> Unit)? = null, onLongClickLabel: String? = null,
) {
    val api = LocalApp.current.api ?: return
    val music = item.type in setOf("MusicAlbum", "Audio", "MusicArtist", "Playlist")
    val watchedLabel = stringResource(R.string.common_watched)
    Column(modifier.clip(RoundedCornerShape(Radius.poster)).combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = onLongClickLabel)) {
        Box {
            Artwork(
                if (wide) wideUrl(api, item, 640) ?: posterUrl(api, item, 640) else posterUrl(api, item, 480), item.type,
                Modifier.fillMaxWidth().aspectRatio(if (wide) 16f / 9f else if (music) 1f else 2f / 3f),
            )
            if (item.userData.played) {
                Icon(
                    Icons.Rounded.Check, watchedLabel, tint = Brand.OnAmber,
                    modifier = Modifier.align(Alignment.TopEnd).padding(Space.sm).size(22.dp).background(Brand.Amber, CircleShape).padding(3.dp),
                )
            }
            item.progress?.let { ProgressSliver(it, Modifier.align(Alignment.BottomCenter).padding(Space.sm)) }
        }
        Column(Modifier.padding(top = Space.sm, bottom = Space.xs)) {
            Text(if (item.type == "Episode") item.seriesName ?: item.name else item.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            itemSubtitle(item)?.let {
                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
            }
            if (showOverview && !item.overview.isNullOrBlank()) {
                Text(item.overview, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Brand.Muted)
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
)

/** A titled horizontal shelf. */
@Composable
fun MediaRail(title: String, items: List<Item>, onOpen: (Item) -> Unit, modifier: Modifier = Modifier, wide: (Item) -> Boolean = { false }, showOverview: Boolean = false) {
    if (items.isEmpty()) return
    val m = metrics()
    Column(modifier) {
        SectionTitle(title, Modifier.padding(horizontal = m.page, vertical = Space.sm))
        LazyRow(contentPadding = PaddingValues(horizontal = m.page), horizontalArrangement = Arrangement.spacedBy(m.gutter), verticalAlignment = Alignment.Bottom) {
            items(items, key = { it.playlistItemId ?: it.id }) { item ->
                val w = wide(item)
                MediaCard(item, { onOpen(item) }, Modifier.width(if (w) m.wideWidth else m.posterWidth), w, showOverview)
            }
        }
    }
}
