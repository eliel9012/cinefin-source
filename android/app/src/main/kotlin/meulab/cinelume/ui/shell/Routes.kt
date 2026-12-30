package meulab.cinelume.ui.shell

import androidx.navigation.NavController
import kotlinx.serialization.Serializable
import meulab.cinelume.core.Item

@Serializable data object HomeRoute
@Serializable data object LibrariesRoute
@Serializable data object MusicRoute
@Serializable data object OfflineRoute
@Serializable data object SearchRoute
@Serializable data object SettingsRoute
/** One library, collection or folder shown as a grid. */
@Serializable data class LibraryRoute(val id: String, val title: String, val collectionType: String? = null)
/** Movie, Series, Season or Episode. */
@Serializable data class DetailRoute(val id: String)
@Serializable data class AlbumRoute(val id: String)
@Serializable data class ArtistRoute(val id: String)
@Serializable data class PlaylistRoute(val id: String)
@Serializable data object NowPlayingRoute
/** startMs = -1 resumes from the saved position. offline forces the downloaded file. */
@Serializable data class PlayerRoute(val id: String, val startMs: Long = -1, val offline: Boolean = false)

/** The one place that decides which screen an item opens. */
fun NavController.open(item: Item) {
    when (item.type) {
        "MusicAlbum" -> navigate(AlbumRoute(item.id))
        "Audio" -> item.albumId?.let { navigate(AlbumRoute(it)) }
        "MusicArtist" -> navigate(ArtistRoute(item.id))
        "Playlist" -> navigate(PlaylistRoute(item.id))
        "CollectionFolder", "UserView", "Folder", "BoxSet" ->
            if (item.collectionType == "music") navigate(MusicRoute)
            else navigate(LibraryRoute(item.id, item.name, item.collectionType ?: item.type))
        else -> navigate(DetailRoute(item.id))
    }
}
