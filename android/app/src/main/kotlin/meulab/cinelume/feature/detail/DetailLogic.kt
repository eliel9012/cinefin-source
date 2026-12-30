package meulab.cinelume.feature.detail

import meulab.cinelume.core.DownloadEntry
import meulab.cinelume.core.DownloadStatus
import meulab.cinelume.core.Item
import meulab.cinelume.core.MediaSource
import java.util.Locale

/**
 * The episode a series page should offer: one already in progress, else the first unwatched after the
 * last watched one, else the first unwatched, else the first. Specials only when there is nothing else.
 */
fun nextEpisode(episodes: List<Item>): Item? {
    val regular = episodes.filter { it.parentIndex != 0 }.ifEmpty { episodes }
    regular.lastOrNull { !it.userData.played && it.progress != null }?.let { return it }
    val lastWatched = regular.indexOfLast { it.userData.played }
    return regular.drop(lastWatched + 1).firstOrNull { !it.userData.played }
        ?: regular.firstOrNull { !it.userData.played }
        ?: regular.firstOrNull()
}

/** Keeps the chosen season if it still exists; otherwise the one holding the next episode. */
fun pickSeason(seasons: List<Item>, chosen: String?, next: Item?): String? =
    chosen?.takeIf { id -> seasons.any { it.id == id } }
        ?: next?.seasonId?.takeIf { id -> seasons.any { it.id == id } }
        ?: (seasons.firstOrNull { it.index != 0 } ?: seasons.firstOrNull())?.id

/** What a season download still has to queue. */
fun episodesToDownload(episodes: List<Item>, entries: List<DownloadEntry>): List<Item> {
    val held = entries.filter { it.status != DownloadStatus.Failed }.mapTo(HashSet()) { it.item.id }
    return episodes.filterNot { it.id in held }
}

sealed interface DownloadUi {
    data object None : DownloadUi
    data object Queued : DownloadUi
    /** [percent] is null while the size is unknown. */
    data class Running(val percent: Int?) : DownloadUi
    data object Done : DownloadUi
    data object Failed : DownloadUi
}

fun downloadUi(entry: DownloadEntry?): DownloadUi = when (entry?.status) {
    null -> DownloadUi.None
    DownloadStatus.Queued -> DownloadUi.Queued
    DownloadStatus.Running -> DownloadUi.Running(
        entry.totalBytes?.takeIf { it > 0 }?.let { (entry.bytes * 100 / it).toInt().coerceIn(0, 100) },
    )
    DownloadStatus.Done -> DownloadUi.Done
    DownloadStatus.Failed -> DownloadUi.Failed
}

fun remainingMinutes(item: Item): Int = ((item.runtimeMs - item.resumeMs + 59_999) / 60_000).toInt().coerceAtLeast(1)

/** 1:02:03 or 2:03. */
fun clock(ms: Long): String {
    val total = ms / 1000
    val hours = total / 3600
    val minutes = total / 60 % 60
    val seconds = total % 60
    return if (hours > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    else String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}

/** Short technical labels such as 4K, HEVC, HDR10, EAC3, 24.0 Mbps, MKV. */
fun technicalChips(source: MediaSource?, locale: Locale): List<String> {
    if (source == null) return emptyList()
    val video = source.streams.firstOrNull { it.type == "Video" }
    val audio = source.streams.firstOrNull { it.type == "Audio" && it.index == source.defaultAudio }
        ?: source.streams.firstOrNull { it.type == "Audio" }
    val width = video?.width ?: 0
    val height = video?.height ?: 0
    val resolution = when {
        width >= 3800 || height >= 2000 -> "4K"
        width >= 1900 || height >= 1060 -> "1080p"
        width >= 1260 || height >= 700 -> "720p"
        height > 0 -> "SD"
        else -> null
    }
    val range = video?.videoRangeType?.uppercase(Locale.ROOT)?.let {
        when {
            it.startsWith("DOVI") -> "Dolby Vision"
            it == "HDR10PLUS" -> "HDR10+"
            it == "HDR10" || it == "HLG" || it == "HDR" -> it
            else -> null
        }
    }
    return listOfNotNull(
        resolution,
        video?.codec?.uppercase(Locale.ROOT),
        range,
        audio?.codec?.uppercase(Locale.ROOT),
        source.bitrate?.takeIf { it > 0 }?.let { String.format(locale, "%.1f Mbps", it / 1_000_000.0) },
        source.container?.substringBefore(',')?.uppercase(Locale.ROOT)?.ifEmpty { null },
    )
}
