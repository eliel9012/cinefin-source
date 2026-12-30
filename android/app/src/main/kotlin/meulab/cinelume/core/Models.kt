package meulab.cinelume.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Wire models for the Jellyfin API. Every field is optional: servers omit what they do not know. */
@Serializable
data class PublicServerInfo(
    @SerialName("Id") val id: String? = null,
    @SerialName("ServerName") val name: String? = null,
    @SerialName("Version") val version: String? = null,
    @SerialName("ProductName") val product: String? = null,
)

@Serializable
data class UserDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("PrimaryImageTag") val imageTag: String? = null,
)

@Serializable
data class AuthResult(
    @SerialName("User") val user: UserDto,
    @SerialName("AccessToken") val token: String,
    @SerialName("ServerId") val serverId: String? = null,
)

@Serializable
data class QuickConnectState(
    @SerialName("Secret") val secret: String,
    @SerialName("Code") val code: String = "",
    @SerialName("Authenticated") val authenticated: Boolean = false,
)

@Serializable
data class ItemsPage(
    @SerialName("Items") val items: List<Item> = emptyList(),
    @SerialName("TotalRecordCount") val total: Int = 0,
    @SerialName("StartIndex") val start: Int = 0,
)

@Serializable
data class UserData(
    @SerialName("PlaybackPositionTicks") val positionTicks: Long = 0,
    @SerialName("PlayedPercentage") val playedPercentage: Double? = null,
    @SerialName("Played") val played: Boolean = false,
    @SerialName("IsFavorite") val favorite: Boolean = false,
    @SerialName("UnplayedItemCount") val unplayed: Int? = null,
)

@Serializable
data class Person(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String = "",
    @SerialName("Role") val role: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("PrimaryImageTag") val imageTag: String? = null,
)

@Serializable
data class NamedRef(@SerialName("Id") val id: String? = null, @SerialName("Name") val name: String = "")

@Serializable
data class Chapter(
    @SerialName("Name") val name: String? = null,
    @SerialName("StartPositionTicks") val startTicks: Long = 0,
    @SerialName("ImageTag") val imageTag: String? = null,
)

@Serializable
data class MediaStream(
    @SerialName("Index") val index: Int = -1,
    /** Video, Audio, Subtitle, EmbeddedImage, Data, Lyric */
    @SerialName("Type") val type: String = "",
    @SerialName("Codec") val codec: String? = null,
    @SerialName("Language") val language: String? = null,
    @SerialName("DisplayTitle") val displayTitle: String? = null,
    @SerialName("Title") val title: String? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("BitRate") val bitrate: Int? = null,
    @SerialName("Channels") val channels: Int? = null,
    @SerialName("VideoRangeType") val videoRangeType: String? = null,
    @SerialName("IsDefault") val isDefault: Boolean = false,
    @SerialName("IsForced") val isForced: Boolean = false,
    @SerialName("IsExternal") val isExternal: Boolean = false,
    @SerialName("IsTextSubtitleStream") val isTextSubtitle: Boolean = false,
    /** Embed, Encode, External, Hls, Drop */
    @SerialName("DeliveryMethod") val deliveryMethod: String? = null,
    @SerialName("DeliveryUrl") val deliveryUrl: String? = null,
)

@Serializable
data class MediaSource(
    @SerialName("Id") val id: String? = null,
    @SerialName("Name") val name: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("Size") val size: Long? = null,
    @SerialName("Bitrate") val bitrate: Int? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("SupportsDirectPlay") val supportsDirectPlay: Boolean = false,
    @SerialName("SupportsDirectStream") val supportsDirectStream: Boolean = false,
    @SerialName("SupportsTranscoding") val supportsTranscoding: Boolean = false,
    @SerialName("TranscodingUrl") val transcodingUrl: String? = null,
    @SerialName("LiveStreamId") val liveStreamId: String? = null,
    @SerialName("DefaultAudioStreamIndex") val defaultAudio: Int? = null,
    @SerialName("DefaultSubtitleStreamIndex") val defaultSubtitle: Int? = null,
    @SerialName("MediaStreams") val streams: List<MediaStream> = emptyList(),
)

@Serializable
data class PlaybackInfo(
    @SerialName("MediaSources") val sources: List<MediaSource> = emptyList(),
    @SerialName("PlaySessionId") val playSessionId: String? = null,
    @SerialName("ErrorCode") val errorCode: String? = null,
)

@Serializable
data class MediaSegment(
    /** Intro, Outro, Recap, Preview, Commercial */
    @SerialName("Type") val type: String = "",
    @SerialName("StartTicks") val startTicks: Long = 0,
    @SerialName("EndTicks") val endTicks: Long = 0,
)

@Serializable
data class MediaSegments(@SerialName("Items") val items: List<MediaSegment> = emptyList())

@Serializable
data class LyricLine(@SerialName("Text") val text: String = "", @SerialName("Start") val startTicks: Long? = null)

@Serializable
data class Lyrics(@SerialName("Lyrics") val lines: List<LyricLine> = emptyList())

@Serializable
data class Item(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    /** Movie, Series, Season, Episode, BoxSet, MusicAlbum, MusicArtist, Audio, Playlist, CollectionFolder, Folder, ... */
    @SerialName("Type") val type: String = "",
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("Taglines") val taglines: List<String> = emptyList(),
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("Studios") val studios: List<NamedRef> = emptyList(),
    @SerialName("People") val people: List<Person> = emptyList(),
    @SerialName("ProductionYear") val year: Int? = null,
    @SerialName("PremiereDate") val premiereDate: String? = null,
    @SerialName("OfficialRating") val officialRating: String? = null,
    @SerialName("CommunityRating") val communityRating: Double? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("ChildCount") val childCount: Int? = null,
    @SerialName("IndexNumber") val index: Int? = null,
    @SerialName("ParentIndexNumber") val parentIndex: Int? = null,
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeasonId") val seasonId: String? = null,
    @SerialName("SeasonName") val seasonName: String? = null,
    @SerialName("Album") val album: String? = null,
    @SerialName("AlbumId") val albumId: String? = null,
    @SerialName("AlbumArtist") val albumArtist: String? = null,
    @SerialName("AlbumArtists") val albumArtists: List<NamedRef> = emptyList(),
    @SerialName("Artists") val artists: List<String> = emptyList(),
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("BackdropImageTags") val backdropTags: List<String> = emptyList(),
    @SerialName("ParentBackdropItemId") val parentBackdropId: String? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropTags: List<String> = emptyList(),
    @SerialName("ParentThumbItemId") val parentThumbId: String? = null,
    @SerialName("ParentThumbImageTag") val parentThumbTag: String? = null,
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryTag: String? = null,
    @SerialName("AlbumPrimaryImageTag") val albumPrimaryTag: String? = null,
    @SerialName("PrimaryImageAspectRatio") val primaryAspect: Double? = null,
    @SerialName("UserData") val userData: UserData = UserData(),
    @SerialName("MediaSources") val mediaSources: List<MediaSource> = emptyList(),
    @SerialName("Chapters") val chapters: List<Chapter> = emptyList(),
    @SerialName("PlaylistItemId") val playlistItemId: String? = null,
) {
    val isVideo get() = type == "Movie" || type == "Episode" || type == "Video" || type == "MusicVideo"
    val runtimeMs get() = (runTimeTicks ?: 0L) / TICKS_PER_MS
    val runtimeMinutes get() = (runtimeMs / 60_000L).toInt()
    val resumeMs get() = userData.positionTicks / TICKS_PER_MS
    /** 0f..1f, or null when nothing was started. */
    val progress: Float?
        get() {
            val total = runTimeTicks ?: return null
            if (total <= 0 || userData.positionTicks <= 0) return null
            return (userData.positionTicks.toFloat() / total).coerceIn(0f, 1f)
        }
}

const val TICKS_PER_MS = 10_000L
