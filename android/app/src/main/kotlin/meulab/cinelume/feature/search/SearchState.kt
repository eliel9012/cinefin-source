package meulab.cinelume.feature.search

import meulab.cinelume.core.Item

/** Result sections in the order they appear; [type] is the Jellyfin item type. */
internal enum class SearchSection(val type: String) {
    Movies("Movie"), Series("Series"), Episodes("Episode"),
    Artists("MusicArtist"), Albums("MusicAlbum"), Songs("Audio"),
}

internal sealed interface SearchState {
    data object Idle : SearchState
    data object Busy : SearchState
    data class Failed(val error: Throwable) : SearchState
    /** [error] is set when some sections could not be searched. Empty [sections] with no error means no results. */
    data class Ready(val term: String, val sections: Map<SearchSection, List<Item>>, val error: Throwable? = null) : SearchState

    companion object {
        fun of(term: String, results: List<Pair<SearchSection, Result<List<Item>>>>): SearchState {
            val error = results.firstNotNullOfOrNull { it.second.exceptionOrNull() }
            val found = results.mapNotNull { (section, result) ->
                result.getOrNull()?.takeIf { it.isNotEmpty() }?.let { section to it.distinctBy(Item::id) }
            }.toMap()
            return if (found.isEmpty() && error != null) Failed(error) else Ready(term, found, error)
        }
    }
}

internal const val MAX_RECENT = 10

/** Newest first, without repeating a term in another case. */
internal fun addRecent(recent: List<String>, term: String): List<String> {
    val clean = term.trim().replace('\n', ' ')
    if (clean.isEmpty()) return recent
    return (listOf(clean) + recent.filterNot { it.equals(clean, ignoreCase = true) }).take(MAX_RECENT)
}
