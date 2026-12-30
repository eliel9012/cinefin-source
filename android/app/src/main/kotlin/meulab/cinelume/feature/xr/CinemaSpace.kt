package meulab.cinelume.feature.xr

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.xr.compose.platform.LocalSession
import androidx.xr.compose.platform.LocalSpatialCapabilities
import androidx.xr.compose.spatial.Subspace
import androidx.xr.compose.subspace.SpatialPanel
import androidx.xr.compose.subspace.layout.SubspaceModifier
import androidx.xr.compose.subspace.layout.height
import androidx.xr.compose.subspace.layout.offset
import androidx.xr.compose.subspace.layout.rotate
import androidx.xr.compose.subspace.layout.width
import androidx.xr.scenecore.scene
import kotlinx.coroutines.CancellationException

/**
 * The immersive cinema: asks for full space, builds the room around the viewer and plays [player]
 * on its screen. Compose it *instead of* any other video surface for this player: on leaving it
 * only clears its own surface, and the next surface the caller creates takes the picture back.
 * The player keeps its position and play state throughout. [onExit] is called for the exit button,
 * system back, and when the system takes the app out of full space.
 */
@Composable
fun CinemaSpace(player: Player, onExit: () -> Unit) {
    val session = LocalSession.current
    val exit by rememberUpdatedState(onExit)
    if (session == null) {
        LaunchedEffect(Unit) { exit() }
        return
    }
    BackHandler { exit() }

    val context = LocalContext.current
    val view = LocalView.current
    val spatial = LocalSpatialCapabilities.current.isSpatialUiEnabled
    var wasSpatial by remember { mutableStateOf(false) }
    // Taps on the screen or on the panel's area; the controls watch this to come back.
    var taps by remember { mutableIntStateOf(0) }
    var seat by rememberSaveable { mutableStateOf(loadSeat(context)) }
    var roomFailed by remember { mutableStateOf(false) }

    // Leave the app in the space it was found in.
    DisposableEffect(session) {
        val startedInHomeSpace = !spatial
        session.scene.requestFullSpace()
        onDispose { if (startedInHomeSpace) runCatching { session.scene.requestHomeSpace() } }
    }
    LaunchedEffect(spatial) {
        if (spatial) wasSpatial = true else if (wasSpatial) exit()
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    if (!spatial) return

    val stage = remember(session) { CinemaStage(session, context, onBack = { exit() }) { taps++ } }
    DisposableEffect(stage, player) {
        stage.sit(seat)
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    stage.setAspect(CinemaLayout.aspect(videoSize.width, videoSize.height, videoSize.pixelWidthHeightRatio))
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                stage.showSubtitle(cueGroup.cues.mapNotNull { it.text }.joinToString("\n"))
            }
        }
        player.addListener(listener)
        listener.onVideoSizeChanged(player.videoSize)
        if (player.isCommandAvailable(Player.COMMAND_GET_TEXT)) listener.onCues(player.currentCues)
        player.setVideoSurfaceView(stage.filmView)
        onDispose {
            player.removeListener(listener)
            player.clearVideoSurfaceView(stage.filmView)
            stage.dispose()
        }
    }
    LaunchedEffect(stage) {
        try {
            stage.loadRoom()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The film still plays in the dark.
            Log.w("Cinema", "room failed to load", e)
            roomFailed = true
        }
    }

    Subspace {
        SpatialPanel(
            modifier = SubspaceModifier.width(720.dp).height(300.dp)
                // Below the screen and nearer, tilted up toward the viewer.
                .offset(y = (-520).dp, z = 120.dp)
                .rotate(pitch = -18f),
        ) {
            val panel = LocalView.current
            DisposableEffect(panel) {
                val remove = panel.onUnhandledBack { exit() }
                onDispose { remove() }
            }
            CinemaControls(
                player = player,
                seat = seat,
                onSeat = {
                    seat = it
                    stage.sit(it)
                    saveSeat(context, it)
                },
                roomFailed = roomFailed,
                wake = taps,
                onWake = { taps++ },
                onExit = { exit() },
            )
        }
    }
}

/**
 * Each panel in the room is a window of its own, and the key focus sits on one of them: system back
 * goes there and never reaches the activity's BackHandler. Returns the call that stops listening.
 */
internal fun View.onUnhandledBack(onBack: () -> Unit): () -> Unit {
    // Every Android XR system is newer than this; the check is for the compiler.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return {}
    val listener = View.OnUnhandledKeyEventListener { _, event ->
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return@OnUnhandledKeyEventListener false
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBack()
        true
    }
    addOnUnhandledKeyEventListener(listener)
    return { removeOnUnhandledKeyEventListener(listener) }
}

private fun preferences(context: Context) = context.getSharedPreferences("cinema", Context.MODE_PRIVATE)

private fun loadSeat(context: Context): CinemaSeat =
    CinemaSeat.entries.firstOrNull { it.name == preferences(context).getString("seat", null) } ?: CinemaSeat.Back

private fun saveSeat(context: Context, seat: CinemaSeat) {
    preferences(context).edit().putString("seat", seat.name).apply()
}
