package meulab.cinelume.feature.library

import meulab.cinelume.core.Item
import meulab.cinelume.core.ItemsPage

internal const val PAGE_SIZE = 60

/** "#" in the A-Z rail: every title that sorts before A. */
internal const val NUMBERS = "#"
internal val LETTERS = listOf(NUMBERS) + ('A'..'Z').map { it.toString() }

internal enum class SortField(val api: String) {
    Name("SortName"),
    Added("DateCreated,SortName"),
    Release("PremiereDate,SortName"),
    Rating("CommunityRating,SortName"),
}

internal enum class Watched { All, Watched, Unwatched }

/** Everything that decides what the grid asks for. Equal queries give equal results. */
internal data class LibraryQuery(
    val parentId: String,
    val collectionType: String?,
    /** Null keeps the server's own order (the curated order of a collection). */
    val sort: SortField? = if (collectionType == "BoxSet") null else SortField.Name,
    val descending: Boolean = false,
    val watched: Watched = Watched.All,
    val favorites: Boolean = false,
    val genre: String? = null,
    val letter: String? = null,
) {
    val isFiltered get() = watched != Watched.All || favorites || genre != null || letter != null

    /** Newest and best first is what people mean by these sorts. */
    fun sortedBy(field: SortField) =
        copy(sort = field, descending = field != SortField.Name, letter = letter.takeIf { field == SortField.Name })

    fun params(start: Int, limit: Int = PAGE_SIZE): Array<Pair<String, Any?>> {
        val types = when (collectionType) {
            "movies" -> "Movie"
            "tvshows" -> "Series"
            "boxsets" -> "BoxSet"
            else -> null
        }
        return arrayOf(
            "parentId" to parentId,
            "includeItemTypes" to types,
            "recursive" to (types != null),
            "sortBy" to sort?.api,
            "sortOrder" to sort?.let { if (descending) "Descending" else "Ascending" },
            "startIndex" to start,
            "limit" to limit,
            "isPlayed" to when (watched) {
                Watched.All -> null
                Watched.Watched -> true
                Watched.Unwatched -> false
            },
            "isFavorite" to true.takeIf { favorites },
            "genres" to genre,
            "nameStartsWith" to letter?.takeIf { it != NUMBERS },
            "nameLessThan" to "A".takeIf { letter == NUMBERS },
        )
    }
}

/** The loaded part of the grid. */
internal data class Paged(
    val items: List<Item> = emptyList(),
    val total: Int = 0,
    /** Server offset of the next page; differs from items.size when the server repeats an item. */
    val next: Int = 0,
    val loading: Boolean = false,
    /** True once any page arrived, so an empty result is not mistaken for loading. */
    val loaded: Boolean = false,
    val error: Throwable? = null,
) {
    val canLoadMore get() = loaded && !loading && error == null && next < total

    fun requested() = copy(loading = true, error = null)

    fun appended(page: ItemsPage): Paged {
        val next = next + page.items.size
        return copy(
            items = (items + page.items).distinctBy { it.id },
            // An empty page ends the list even if the total says otherwise.
            total = if (page.items.isEmpty()) next else page.total,
            next = next, loading = false, loaded = true, error = null,
        )
    }

    fun replaced(page: ItemsPage) = Paged().appended(page)

    fun failed(cause: Throwable) = copy(loading = false, error = cause)
}
