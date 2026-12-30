package meulab.cinelume.feature.music

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import meulab.cinelume.R
import meulab.cinelume.core.AppContainer
import meulab.cinelume.core.Item
import meulab.cinelume.ui.components.Artwork
import meulab.cinelume.ui.components.posterUrl
import meulab.cinelume.ui.theme.Brand
import meulab.cinelume.ui.theme.Radius
import meulab.cinelume.ui.theme.Space

/** The downloaded cover when there is one, otherwise the server's. */
internal fun artOf(app: AppContainer, item: Item, width: Int): Any? =
    runCatching { app.downloads.localArtwork(item.id) }.getOrNull()
        ?: app.api?.let { posterUrl(it, item, width) }

/** The average colour of the art, darkened enough for white text on top. */
@Composable
internal fun rememberArtColor(model: Any?): Color {
    val context = LocalContext.current
    var color by remember { mutableStateOf(Brand.Curtain) }
    LaunchedEffect(model) {
        if (model == null) { color = Brand.Curtain; return@LaunchedEffect }
        val request = ImageRequest.Builder(context).data(model).size(24).allowHardware(false).build()
        val result = try {
            SingletonImageLoader.get(context).execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (result is SuccessResult) {
            val pixel = Bitmap.createScaledBitmap(result.image.toBitmap(), 1, 1, true).getPixel(0, 0)
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(pixel, hsl)
            hsl[2] = hsl[2].coerceAtMost(0.28f)
            color = Color(ColorUtils.HSLToColor(hsl))
        }
    }
    return color
}

internal fun Modifier.wash(color: Color) = background(Brush.verticalGradient(listOf(color, color.copy(alpha = 0.35f), Color.Transparent)))

@Composable
internal fun PlayShuffleButtons(onPlay: () -> Unit, onShuffle: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Button(onPlay, Modifier.weight(1f).heightIn(min = 48.dp), enabled = enabled) {
            Icon(Icons.Rounded.PlayArrow, null)
            Spacer(Modifier.width(Space.xs))
            Text(stringResource(R.string.common_play), maxLines = 1)
        }
        FilledTonalButton(onShuffle, Modifier.weight(1f).heightIn(min = 48.dp), enabled = enabled) {
            Icon(Icons.Rounded.Shuffle, null)
            Spacer(Modifier.width(Space.xs))
            Text(stringResource(R.string.music_shuffle), maxLines = 1)
        }
    }
}

/** One song. [number] replaces the cover on album pages. */
@Composable
internal fun SongRow(
    song: Item,
    app: AppContainer,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    current: Boolean = false,
    downloaded: Boolean = false,
    trailing: @Composable () -> Unit = { SongMenu(app, song) },
) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(start = Space.lg, end = Space.xs, top = Space.xs, bottom = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text(number.toString(), Modifier.width(32.dp), color = if (current) Brand.Amber else Brand.Muted)
        } else {
            Artwork(artOf(app, song, 160), "Audio", Modifier.size(44.dp), Radius.chip)
            Spacer(Modifier.width(Space.md))
        }
        Column(Modifier.weight(1f)) {
            Text(
                song.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (current) FontWeight.Bold else null,
                color = if (current) Brand.Amber else Color.Unspecified,
            )
            val artist = song.artists.joinToString(", ").ifEmpty { song.albumArtist.orEmpty() }
            if (artist.isNotEmpty()) {
                Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
            }
        }
        if (downloaded) {
            Icon(Icons.Rounded.DownloadDone, stringResource(R.string.music_downloaded), Modifier.padding(start = Space.sm).size(16.dp), Brand.Muted)
        }
        if (song.runtimeMs > 0) {
            Text(clock(song.runtimeMs), Modifier.padding(start = Space.sm), style = MaterialTheme.typography.bodySmall, color = Brand.Muted)
        }
        trailing()
    }
}

@Composable
private fun SongMenu(app: AppContainer, song: Item) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.music_more), tint = Brand.Muted) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.music_add_to_queue)) },
                onClick = { open = false; app.music.addToQueue(listOf(song)) },
                leadingIcon = { Icon(Icons.Rounded.AddToQueue, null) },
            )
        }
    }
}
