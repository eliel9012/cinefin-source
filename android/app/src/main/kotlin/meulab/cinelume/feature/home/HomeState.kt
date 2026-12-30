package meulab.cinelume.feature.home

import meulab.cinelume.core.Item

/** What Home shows. A rail that fails to reload keeps what it had, so one bad request never blanks the page. */
internal data class HomeState(
    val resume: List<Item> = emptyList(),
    val nextUp: List<Item> = emptyList(),
    /** Visible libraries that can have a "Recently Added" rail, in server order. */
    val libraries: List<Item> = emptyList(),
    val latest: Map<String, List<Item>> = emptyMap(),
    /** True once one whole load has finished. */
    val loaded: Boolean = false,
    /** The last load had at least one failure; [error] is the first of them. */
    val error: Throwable? = null,
) {
    val isEmpty get() = resume.isEmpty() && nextUp.isEmpty() && libraries.all { latest[it.id].isNullOrEmpty() }

    /** An empty page goes back to the spinner, so a retry never flashes "nothing here". */
    fun started() = copy(error = null, loaded = loaded && !isEmpty)

    fun resume(result: Result<List<Item>>) = result.fold({ copy(resume = it) }, ::failed)

    fun nextUp(result: Result<List<Item>>) = result.fold({ copy(nextUp = it) }, ::failed)

    fun libraries(result: Result<List<Item>>, hidden: Set<String>) = result.fold(
        { all ->
            val visible = all.filter { it.id !in hidden && it.collectionType !in noLatest }
            val ids = visible.mapTo(mutableSetOf()) { it.id }
            copy(libraries = visible, latest = latest.filterKeys { it in ids })
        },
        // Still honour a library the person has just hidden.
        { failed(it).copy(libraries = libraries.filter { library -> library.id !in hidden }) },
    )

    fun latest(libraryId: String, result: Result<List<Item>>) =
        result.fold({ copy(latest = latest + (libraryId to it)) }, ::failed)

    fun finished() = copy(loaded = true)

    private fun failed(cause: Throwable) = copy(error = error ?: cause)

    private companion object {
        val noLatest = setOf("boxsets", "playlists", "livetv")
    }
}
