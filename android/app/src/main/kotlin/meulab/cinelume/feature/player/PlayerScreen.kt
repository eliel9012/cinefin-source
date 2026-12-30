package meulab.cinelume.feature.player

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.media.AudioManager
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.CaptioningManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.navigation.NavController
import kotlinx.coroutines.delay
import meulab.cinelume.feature.xr.CinemaButton
import meulab.cinelume.feature.xr.CinemaSpace
import meulab.cinelume.LocalApp
import meulab.cinelume.R
import meulab.cinelume.ui.components.errorText
import meulab.cinelume.ui.shell.PlayerRoute
import kotlin.math.abs
import kotlin.math.roundToInt

private const val HIDE_AFTER_MS = 4_000L

internal enum class Sheet { Options, Chapters }

/** What a vertical drag is changing, shown in the middle of the screen. */
private data class Level(val brightness: Boolean, val percent: Int)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(nav: NavController, route: PlayerRoute) {
    val app = LocalApp.current
    val activity = LocalActivity.current as ComponentActivity
    val model = viewModel { PlayerViewModel(app, route) }
    val state by model.controller.state.collectAsStateWithLifecycle()
    val ticker by model.ticker.collectAsStateWithLifecycle()
    val overlay by model.overlay.collectAsStateWithLifecycle()
    val finished by model.finished.collectAsStateWithLifecycle()

    var controls by rememberSaveable { mutableStateOf(true) }
    var fill by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var interaction by remember { mutableLongStateOf(0) }
    var seekHint by remember { mutableStateOf<Int?>(null) }
    var level by remember { mutableStateOf<Level?>(null) }
    // Android XR: the same player moves to the cinema screen and back (feature/xr).
    var cinema by rememberSaveable { mutableStateOf(false) }
    val talkBack = rememberTouchExploration()
    val focus = remember { FocusRequester() }

    val inPip = rememberPictureInPicture(activity, ticker.playRequested && state.error == null, ticker.videoWidth, ticker.videoHeight, model::toggle)
    FullWindow(activity)
    PauseInBackground(activity, model)
    LaunchedEffect(finished) { if (finished) nav.popBackStack() }
    LaunchedEffect(inPip) { if (inPip) sheet = null }
    LaunchedEffect(controls, ticker.playing, interaction, talkBack, dragging, sheet) {
        if (controls && ticker.playing && !talkBack && !dragging && sheet == null) {
            delay(HIDE_AFTER_MS)
            controls = false
        }
    }
    LaunchedEffect(seekHint) { if (seekHint != null) { delay(800); seekHint = null } }
    LaunchedEffect(level) { if (level != null) { delay(800); level = null } }
    LaunchedEffect(controls, sheet) { if (!controls && sheet == null) runCatching { focus.requestFocus() } }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    // Composed instead of the 2D player: two video surfaces must not fight over one player.
    if (cinema && state.error == null) {
        CinemaSpace(model.controller.player) { cinema = false; controls = true }
        return
    }

    val show = { controls = true; interaction++ }
    val visible = !inPip && (controls || talkBack || state.ended)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Spacebar, Key.K, Key.MediaPlayPause -> { model.toggle(); show() }
                    Key.MediaPlay -> model.controller.player.play()
                    Key.MediaPause -> model.controller.player.pause()
                    Key.J, Key.MediaRewind -> { model.seekBy(-10_000); show() }
                    Key.L, Key.MediaFastForward -> { model.seekBy(10_000); show() }
                    Key.DirectionLeft -> if (controls) return@onKeyEvent false else { model.seekBy(-10_000); seekHint = -10 }
                    Key.DirectionRight -> if (controls) return@onKeyEvent false else { model.seekBy(10_000); seekHint = 10 }
                    Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter, Key.Enter -> if (controls) return@onKeyEvent false else show()
                    Key.F -> fill = !fill
                    Key.C -> sheet = Sheet.Options
                    Key.Escape -> nav.popBackStack()
                    else -> return@onKeyEvent false
                }
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        Video(model, state, ticker.playRequested, fill)

        if (!inPip) {
            val showLabel = stringResource(R.string.player_show_controls)
            Gestures(
                Modifier
                    .fillMaxSize()
                    .semantics { onClick(showLabel) { show(); true } },
                activity = activity,
                onTap = { if (controls) controls = false else show() },
                onDoubleTapMiddle = { model.toggle(); show() },
                onSeek = { total, delta -> model.seekBy(delta * 1_000L); seekHint = total },
                onZoom = { fill = it },
                onLevel = { brightness, percent -> level = Level(brightness, percent) },
            )
        }

        if (state.error == null && ticker.buffering) CircularProgressIndicator(Modifier.align(Alignment.Center))

        AnimatedVisibility(visible && state.error == null, enter = fadeIn(), exit = fadeOut()) {
            Controls(
                state = state,
                ticker = ticker,
                fill = fill,
                onBack = { nav.popBackStack() },
                onToggle = { model.toggle(); show() },
                onSeekBy = { model.seekBy(it); show() },
                onSeekTo = { model.seekTo(it); show() },
                onScrubbing = { dragging = it },
                onFill = { fill = !fill; show() },
                onPip = if (supportsPictureInPicture(activity)) {
                    { activity.enterPictureInPicture(ticker.videoWidth, ticker.videoHeight) }
                } else null,
                onSheet = { sheet = it },
            )
        }

        if (visible && state.error == null) {
            CinemaButton(
                onClick = { cinema = true },
                modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 72.dp, end = 16.dp),
            )
        }

        seekHint?.let { seconds ->
            Badge(
                stringResource(if (seconds < 0) R.string.player_seek_back else R.string.player_seek_forward, abs(seconds)),
                Modifier.align(if (seconds < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(48.dp),
            )
        }
        level?.let {
            Badge(
                stringResource(if (it.brightness) R.string.player_brightness else R.string.player_volume, it.percent),
                Modifier.align(Alignment.TopCenter).padding(top = 80.dp),
            )
        }

        if (!inPip && state.error == null) {
            UpNext(overlay, visible, onSkip = model::skip, onPlayNext = model::playNext, onDismiss = model::dismissNext)
        }

        state.error?.let { error ->
            ErrorPanel(error, onRetry = model.controller::retry, onBack = { nav.popBackStack() })
        }
    }

    sheet?.let { which ->
        PlayerSheet(
            which, state, ticker.positionMs,
            onDismiss = { sheet = null; show() },
            onAudio = model.controller::selectAudio,
            onSubtitle = model.controller::selectSubtitle,
            onQuality = model.controller::setQuality,
            onSpeed = model.controller::setSpeed,
            onSeek = { model.seekTo(it); sheet = null },
        )
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) = Text(
    text,
    modifier.background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
    color = Color.White,
    style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun ErrorPanel(error: Throwable, onRetry: () -> Unit, onBack: () -> Unit) = Box(
    Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing),
) {
    Column(
        Modifier.align(Alignment.Center).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.player_cant_play), style = MaterialTheme.typography.headlineSmall)
        Text(errorText(error), textAlign = TextAlign.Center)
        Button(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
    }
    BackButton(onBack, Modifier.align(Alignment.TopStart).padding(8.dp))
}

@OptIn(UnstableApi::class)
@Composable
private fun Video(model: PlayerViewModel, state: PlaybackState, playRequested: Boolean, fill: Boolean) {
    val context = LocalContext.current
    AndroidView(
        factory = {
            PlayerView(it).apply {
                useController = false
                // Keeps the last picture while a new stream is opened.
                setKeepContentOnPlayerReset(true)
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                player = model.controller.player
                val captioning = context.getSystemService(Context.CAPTIONING_SERVICE) as? CaptioningManager
                if (captioning?.isEnabled == true) {
                    subtitleView?.setUserDefaultStyle()
                } else {
                    subtitleView?.setStyle(
                        CaptionStyleCompat(
                            AndroidColor.WHITE, AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE, AndroidColor.BLACK, null,
                        ),
                    )
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { view ->
            view.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            view.keepScreenOn = playRequested
            view.subtitleView?.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * state.settings.subtitleScale)
        },
        onRelease = { it.player = null },
    )
}

/** Hides the system bars and, on phones, turns to landscape for as long as the player is open. */
@Composable
private fun FullWindow(activity: ComponentActivity) {
    val view = LocalView.current
    val phone = LocalConfiguration.current.smallestScreenWidthDp < 600
    DisposableEffect(activity) {
        val bars = WindowCompat.getInsetsController(activity.window, view)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        val orientation = activity.requestedOrientation
        if (phone) activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = orientation
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = -1f }
        }
    }
}

/** Stops only happen outside picture-in-picture, which keeps the activity started. */
@Composable
private fun PauseInBackground(activity: ComponentActivity, model: PlayerViewModel) {
    val current by rememberUpdatedState(model)
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !activity.isChangingConfigurations) current.controller.player.pause()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun rememberTouchExploration(): Boolean {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    var on by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

/** Tap, double tap, vertical drags for brightness and volume, and pinch to fill. */
@Composable
private fun Gestures(
    modifier: Modifier,
    activity: ComponentActivity,
    onTap: () -> Unit,
    onDoubleTapMiddle: () -> Unit,
    /** Accumulated seconds for the label, and the seconds to move now. */
    onSeek: (Int, Int) -> Unit,
    onZoom: (Boolean) -> Unit,
    onLevel: (brightness: Boolean, percent: Int) -> Unit,
) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val seeks = remember { SeekAccumulator() }
    val tap by rememberUpdatedState(onTap)
    val middle by rememberUpdatedState(onDoubleTapMiddle)
    val seek by rememberUpdatedState(onSeek)
    val zoomed by rememberUpdatedState(onZoom)
    val levelled by rememberUpdatedState(onLevel)

    Box(
        modifier
            .pointerInput(Unit) {
                fun side(x: Float) = if (x < size.width * 0.35f) -1 else if (x > size.width * 0.65f) 1 else 0
                fun add(dir: Int) = seek(seeks.add(dir, System.currentTimeMillis()), 10 * dir)
                detectTapGestures(
                    onTap = { at ->
                        val dir = side(at.x)
                        if (dir != 0 && seeks.active(dir, System.currentTimeMillis())) add(dir) else tap()
                    },
                    onDoubleTap = { at -> side(at.x).let { if (it == 0) middle() else add(it) } },
                )
            }
            .pointerInput(Unit) {
                // The top and bottom edges belong to the system gestures.
                val edge = 48.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val left = down.position.x < size.width / 2
                    val allowed = down.position.y > edge && down.position.y < size.height - edge
                    var moved = androidx.compose.ui.geometry.Offset.Zero
                    var zoom = 1f
                    var vertical = false
                    var pinched = false
                    var start = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size > 1) {
                            pinched = true
                            zoom *= event.calculateZoom()
                            if (zoom > 1.15f) zoomed(true) else if (zoom < 0.87f) zoomed(false)
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        if (pinched || !allowed) continue
                        val change = pressed.first()
                        moved += change.positionChange()
                        if (!vertical && abs(moved.y) > viewConfiguration.touchSlop && abs(moved.y) > abs(moved.x) * 1.5f) {
                            vertical = true
                            moved = androidx.compose.ui.geometry.Offset.Zero
                            start = if (left) brightness(activity) else volume(audio)
                        }
                        if (vertical) {
                            change.consume()
                            val value = (start - moved.y / (size.height * 0.8f)).coerceIn(0f, 1f)
                            if (left) {
                                activity.window.attributes = activity.window.attributes.apply { screenBrightness = value.coerceAtLeast(0.01f) }
                            } else {
                                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (value * max).roundToInt(), 0)
                            }
                            levelled(left, (value * 100).roundToInt())
                        }
                    }
                }
            },
    )
}

private fun brightness(activity: ComponentActivity): Float {
    val own = activity.window.attributes.screenBrightness
    if (own >= 0) return own
    val system = android.provider.Settings.System.getInt(activity.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128)
    return (system / 255f).coerceIn(0f, 1f)
}

private fun volume(audio: AudioManager): Float =
    audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
