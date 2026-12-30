package meulab.cinelume.feature.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import meulab.cinelume.R
import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.ImageKind
import meulab.cinelume.core.Item
import meulab.cinelume.core.JellyfinApi
import meulab.cinelume.core.Person
import meulab.cinelume.core.TICKS_PER_MS
import meulab.cinelume.ui.components.*
import meulab.cinelume.ui.theme.*
import java.util.Locale

/** Phone: artwork on top. Wide windows: poster on the left, everything else beside it. */
@Composable
internal fun Header(
    api: JellyfinApi,
    data: DetailData,
    actions: @Composable () -> Unit,
    onSeries: () -> Unit,
    onChapter: (Long) -> Unit,
) {
    val m = metrics()
    val item = data.item
    val episode = item.type == "Episode"
    if (m.compact) {
        Column(Modifier.padding(horizontal = m.page), Arrangement.spacedBy(Space.md)) {
            Artwork(
                wideUrl(api, item, 960) ?: posterUrl(api, item, 720), item.type,
                Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
            Titles(item, onSeries)
            MetaLine(item)
            actions()
            Facts(item, onChapter)
        }
    } else {
        Row(Modifier.padding(horizontal = m.page), Arrangement.spacedBy(Space.xl)) {
            val art = if (episode) Modifier.width(m.detailPoster + 80.dp).aspectRatio(16f / 9f)
            else Modifier.width(m.detailPoster).aspectRatio(2f / 3f)
            Artwork(if (episode) wideUrl(api, item, 720) else posterUrl(api, item, 720), item.type, art)
            Column(Modifier.weight(1f).widthIn(max = 720.dp), Arrangement.spacedBy(Space.md)) {
                Titles(item, onSeries)
                MetaLine(item)
                actions()
                Facts(item, onChapter)
            }
        }
    }
}

@Composable
private fun Titles(item: Item, onSeries: () -> Unit) {
    Column {
        if (item.type == "Episode" && item.seriesName != null) {
            Text(
                item.seriesName, color = Brand.Amber, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onSeries).heightIn(min = 48.dp).wrapContentHeight(),
            )
        }
        Text(item.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaLine(item: Item) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        val style = MaterialTheme.typography.bodyMedium
        val mid = Modifier.align(Alignment.CenterVertically)
        episodeCode(item)?.takeIf { item.type == "Episode" }?.let { Text(it, mid, color = Brand.Muted, style = style) }
        item.year?.let { Text(it.toString(), mid, color = Brand.Muted, style = style) }
        if (item.runtimeMinutes > 0 && item.type != "Series") {
            Text(stringResource(R.string.common_minutes, item.runtimeMinutes), mid, color = Brand.Muted, style = style)
        }
        item.officialRating?.takeIf { it.isNotBlank() }?.let {
            Text(
                it, mid.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp),
                color = Brand.Muted, style = MaterialTheme.typography.labelMedium,
            )
        }
        item.communityRating?.let {
            val value = String.format(LocalConfiguration.current.locales[0], "%.1f", it)
            val label = stringResource(R.string.detail_rating_label, value)
            Row(mid.semantics(mergeDescendants = true) { contentDescription = label }, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Star, null, Modifier.size(16.dp), tint = Brand.Amber)
                Spacer(Modifier.width(Space.xs))
                Text(value, color = Brand.Amber, style = style)
            }
        }
        if (item.userData.played) {
            Icon(Icons.Rounded.CheckCircle, stringResource(R.string.common_watched), mid.size(18.dp), tint = Brand.Amber)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Actions(
    data: DetailData,
    entry: DownloadEntry?,
    play: (Item, Long) -> Unit,
    onPlayed: () -> Unit,
    onFavorite: () -> Unit,
    onDownload: (DownloadUi) -> Unit,
) {
    val item = data.item
    val compact = metrics().compact
    val target = if (data.isShow) data.next else item
    val resuming = target != null && target.progress != null && !target.userData.played
    val label = when {
        target == null -> null
        data.isShow -> stringResource(
            if (resuming) R.string.detail_resume_episode else R.string.detail_play_episode,
            episodeCode(target) ?: target.name,
        )
        resuming -> remainingMinutes(target).let { pluralStringResource(R.plurals.detail_resume_left, it, it) }
        else -> stringResource(R.string.common_play)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        val wide = if (compact) Modifier.fillMaxWidth() else Modifier
        if (target != null && label != null) {
            Button({ play(target, -1) }, wide.heightIn(min = 52.dp)) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(Space.sm))
                Text(label, fontWeight = FontWeight.SemiBold)
            }
            if (resuming) {
                SecondaryButton(Icons.Rounded.Replay, stringResource(R.string.detail_play_from_start), wide) { play(target, 0) }
            }
        }
        if (item.isVideo) {
            val ui = downloadUi(entry)
            val (icon, text) = when (ui) {
                DownloadUi.None -> Icons.Rounded.Download to stringResource(R.string.detail_download)
                DownloadUi.Queued -> Icons.Rounded.Schedule to stringResource(R.string.detail_download_queued)
                is DownloadUi.Running -> Icons.Rounded.Close to
                    (ui.percent?.let { stringResource(R.string.detail_download_running, it) } ?: stringResource(R.string.detail_downloading))
                DownloadUi.Done -> Icons.Rounded.DownloadDone to stringResource(R.string.detail_downloaded)
                DownloadUi.Failed -> Icons.Rounded.ErrorOutline to stringResource(R.string.detail_download_retry)
            }
            val action = when (ui) {
                DownloadUi.Queued, is DownloadUi.Running -> stringResource(R.string.detail_cancel_download)
                DownloadUi.Done -> stringResource(R.string.detail_delete_download)
                else -> null
            }
            SecondaryButton(icon, text, wide, action) { onDownload(ui) }
        }
        SecondaryButton(
            if (item.userData.played) Icons.Rounded.RemoveDone else Icons.Rounded.CheckCircleOutline,
            stringResource(if (item.userData.played) R.string.detail_mark_unwatched else R.string.detail_mark_watched),
            wide, onClick = onPlayed,
        )
        SecondaryButton(
            if (item.userData.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            stringResource(if (item.userData.favorite) R.string.detail_favorite_remove else R.string.detail_favorite_add),
            wide, onClick = onFavorite,
        )
    }
}

@Composable
private fun SecondaryButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    modifier: Modifier,
    actionLabel: String? = null,
    onClick: () -> Unit,
) {
    val semantics = if (actionLabel == null) Modifier else Modifier.semantics { contentDescription = "$text. $actionLabel" }
    FilledTonalButton(
        onClick, modifier.heightIn(min = 48.dp).then(semantics),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Brand.SurfaceHigh.copy(alpha = 0.85f), contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(Space.sm))
        Text(text, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Facts(item: Item, onChapter: (Long) -> Unit) {
    item.taglines.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
        Text(it, color = Brand.Muted, fontStyle = FontStyle.Italic, style = MaterialTheme.typography.bodyLarge)
    }
    if (item.genres.isNotEmpty()) {
        Text(item.genres.joinToString(" · "), color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
    }
    val cast = item.people.filter { it.type == "Actor" || it.type == "GuestStar" }.take(3).map { it.name }
    val directors = item.people.filter { it.type == "Director" }.map { it.name }
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (cast.isNotEmpty()) Credit(stringResource(R.string.detail_cast), cast)
        if (directors.isNotEmpty()) Credit(stringResource(R.string.detail_director), directors)
        if (item.studios.isNotEmpty()) Credit(stringResource(R.string.detail_studio), item.studios.map { it.name })
    }
    val chips = technicalChips(item.mediaSources.firstOrNull(), LocalConfiguration.current.locales[0])
    if (chips.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            chips.forEach {
                Text(
                    it, Modifier.background(Brand.SurfaceHigh, RoundedCornerShape(Radius.chip)).padding(horizontal = Space.sm, vertical = Space.xs),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
    item.overview?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    if (item.chapters.size > 1 && item.isVideo) {
        SectionTitle(stringResource(R.string.detail_chapters))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            itemsIndexed(item.chapters) { index, chapter ->
                val start = chapter.startTicks / TICKS_PER_MS
                Column(
                    Modifier.clip(RoundedCornerShape(Radius.chip)).background(Brand.SurfaceHigh)
                        .clickable { onChapter(start) }.heightIn(min = 48.dp).widthIn(min = 96.dp, max = 200.dp).padding(Space.md),
                ) {
                    Text(chapter.name?.takeIf { it.isNotBlank() } ?: (index + 1).toString(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    Text(clock(start), color = Brand.Muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun Credit(label: String, names: List<String>) {
    val muted = Brand.Muted
    val text: AnnotatedString = buildAnnotatedString {
        withStyle(SpanStyle(color = muted)) { append(label); append(": ") }
        append(names.joinToString(", "))
    }
    Text(text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun SeasonPicker(data: DetailData, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = data.seasons.firstOrNull { it.id == data.seasonId }
    Box {
        TextButton({ open = true }, Modifier.heightIn(min = 48.dp), enabled = data.seasons.size > 1) {
            Text(
                current?.let { seasonName(it) } ?: stringResource(R.string.detail_episodes),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            )
            if (data.seasons.size > 1) Icon(Icons.Rounded.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            data.seasons.forEach { season ->
                DropdownMenuItem(
                    text = { Text(seasonName(season)) },
                    onClick = { open = false; onSelect(season.id) },
                    trailingIcon = if (season.id == data.seasonId) {
                        { Icon(Icons.Rounded.Check, null) }
                    } else null,
                )
            }
        }
    }
}

@Composable
private fun seasonName(season: Item): String =
    season.name.ifBlank { stringResource(R.string.detail_season_number, season.index ?: 0) }

@Composable
internal fun EpisodeRow(api: JellyfinApi, episode: Item, download: DownloadUi, onOpen: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    val compact = metrics().compact
    Surface(onOpen, modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.card), color = Brand.Surface.copy(alpha = 0.9f)) {
        Row(Modifier.padding(Space.md), Arrangement.spacedBy(Space.md)) {
            val playLabel = stringResource(R.string.common_play)
            Box(Modifier.width(if (compact) 120.dp else 220.dp).aspectRatio(16f / 9f).clickable(onClickLabel = playLabel, onClick = onPlay), Alignment.Center) {
                Artwork(wideUrl(api, episode, 480), episode.type, Modifier.fillMaxSize(), Radius.chip)
                Icon(
                    Icons.Rounded.PlayArrow, playLabel,
                    Modifier.size(36.dp).background(Brand.Ink.copy(alpha = 0.55f), CircleShape).padding(Space.sm),
                )
                episode.progress?.takeIf { !episode.userData.played }?.let {
                    ProgressSliver(it, Modifier.align(Alignment.BottomCenter).padding(Space.xs))
                }
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(Space.xs)) {
                Text(itemSubtitle(episode) ?: episode.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                episode.overview?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Brand.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                    if (episode.runtimeMinutes > 0) {
                        Text(stringResource(R.string.common_minutes, episode.runtimeMinutes), style = MaterialTheme.typography.labelSmall, color = Brand.Muted)
                    }
                    if (episode.userData.played) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.common_watched), Modifier.size(16.dp), tint = Brand.Amber)
                    if (download == DownloadUi.Done) Icon(Icons.Rounded.DownloadDone, stringResource(R.string.detail_downloaded), Modifier.size(16.dp), tint = Brand.Amber)
                    else if (download != DownloadUi.None && download != DownloadUi.Failed) {
                        Icon(Icons.Rounded.Downloading, stringResource(R.string.detail_downloading), Modifier.size(16.dp), tint = Brand.Muted)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CastRail(api: JellyfinApi, people: List<Person>) {
    val m = metrics()
    val shown = people.take(30)
    Column {
        SectionTitle(stringResource(R.string.detail_cast), Modifier.padding(horizontal = m.page, vertical = Space.sm))
        LazyRow(contentPadding = PaddingValues(horizontal = m.page), horizontalArrangement = Arrangement.spacedBy(m.gutter)) {
            itemsIndexed(shown) { _, person ->
                Column(Modifier.width(96.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    val photo = person.id?.takeIf { person.imageTag != null }?.let { api.image(it, ImageKind.Primary, person.imageTag, 240) }
                    Artwork(photo, "Person", Modifier.size(80.dp), 40.dp)
                    Text(person.name, Modifier.padding(top = Space.sm), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    person.role?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = Brand.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
