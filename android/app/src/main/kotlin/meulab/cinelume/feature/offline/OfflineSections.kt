package meulab.cinelume.feature.offline

import meulab.cinelume.core.DownloadStatus

data class SeasonGroup(val number: Int?, val name: String?, val episodes: List<Record>)
data class ShowGroup(val key: String, val name: String, val seasons: List<SeasonGroup>)
data class AlbumGroup(val key: String, val name: String, val artist: String?, val tracks: List<Record>)

data class OfflineSections(
    val inProgress: List<Record> = emptyList(),
    val movies: List<Record> = emptyList(),
    val shows: List<ShowGroup> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
) {
    val isEmpty get() = inProgress.isEmpty() && movies.isEmpty() && shows.isEmpty() && albums.isEmpty()
}

/** Splits the list into what the screen shows. */
fun offlineSections(records: List<Record>): OfflineSections {
    val (done, rest) = records.partition { it.entry.status == DownloadStatus.Done }
    val episodes = done.filter { it.entry.item.type == "Episode" }
    val tracks = done.filter { it.entry.item.type == "Audio" }
    val movies = done.filterNot { it.entry.item.type == "Episode" || it.entry.item.type == "Audio" }

    val shows = episodes.groupBy { it.entry.item.seriesId ?: it.entry.item.seriesName.orEmpty() }.map { (key, list) ->
        val seasons = list.groupBy { it.entry.item.parentIndex }
            // Specials (season 0) and unnumbered episodes go last.
            .entries.sortedBy { it.key?.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }
            .map { (number, inSeason) ->
                SeasonGroup(number, inSeason.first().entry.item.seasonName, inSeason.sortedBy { it.entry.item.index ?: Int.MAX_VALUE })
            }
        ShowGroup(key, list.first().entry.item.seriesName.orEmpty(), seasons)
    }.sortedBy { it.name.lowercase() }

    val albums = tracks.groupBy { it.entry.item.albumId ?: it.entry.item.album.orEmpty() }.map { (key, list) ->
        val first = list.first().entry.item
        AlbumGroup(
            key, first.album.orEmpty(), first.albumArtist ?: first.artists.firstOrNull(),
            list.sortedWith(compareBy({ it.entry.item.parentIndex ?: 0 }, { it.entry.item.index ?: Int.MAX_VALUE })),
        )
    }.sortedBy { it.name.lowercase() }

    return OfflineSections(rest, movies.sortedBy { it.entry.item.name.lowercase() }, shows, albums)
}
