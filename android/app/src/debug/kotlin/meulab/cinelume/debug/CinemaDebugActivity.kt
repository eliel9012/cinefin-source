package meulab.cinelume.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import meulab.cinelume.feature.xr.CinemaButton
import meulab.cinelume.feature.xr.CinemaSpace
import meulab.cinelume.ui.theme.CinelumeTheme

/** Plays the fake server's test pattern. `--es server http://10.0.2.2:8098` picks another server. */
class CinemaDebugActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val server = intent.getStringExtra("server") ?: "http://10.0.2.2:8098"
        val subtitle = android.net.Uri.parse("$server/Videos/m1/m1/Subtitles/4/0/Stream.srt?api_key=mock-token")
        player = ExoPlayer.Builder(this).build().apply {
            setMediaItem(
                MediaItem.Builder()
                    .setUri("$server/Videos/m1/stream?api_key=mock-token")
                    .setSubtitleConfigurations(
                        listOf(
                            MediaItem.SubtitleConfiguration.Builder(subtitle)
                                .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                                .setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT)
                                .build(),
                        ),
                    )
                    .build(),
            )
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
            playWhenReady = true
        }
        val startInCinema = intent.getBooleanExtra("cinema", true)
        setContent {
            CinelumeTheme {
                var cinema by rememberSaveable { mutableStateOf(startInCinema) }
                Surface(Modifier.fillMaxSize()) {
                    if (cinema) {
                        CinemaSpace(player) { cinema = false }
                    } else {
                        Column(
                            Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AndroidView(
                                factory = { PlayerView(it) },
                                update = { it.player = player },
                                modifier = Modifier.fillMaxWidth(0.7f).aspectRatio(16f / 9f),
                            )
                            CinemaButton(onClick = { cinema = true })
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}
