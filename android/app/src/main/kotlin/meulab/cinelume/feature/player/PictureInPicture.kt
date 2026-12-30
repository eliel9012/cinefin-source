package meulab.cinelume.feature.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import meulab.cinelume.R

private const val ACTION_TOGGLE = "meulab.cinelume.player.TOGGLE"

fun supportsPictureInPicture(context: Context) = context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

/** The system accepts ratios between 1:2.39 and 2.39:1. */
internal fun pipRatio(width: Int, height: Int): Pair<Int, Int> = when {
    width <= 0 || height <= 0 -> 16 to 9
    width.toFloat() / height > 2.39f -> 239 to 100
    height.toFloat() / width > 2.39f -> 100 to 239
    else -> width to height
}

private fun params(context: Context, playing: Boolean, width: Int, height: Int, label: String): PictureInPictureParams {
    val (w, h) = pipRatio(width, height)
    val toggle = PendingIntent.getBroadcast(
        context, 0, Intent(ACTION_TOGGLE).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE,
    )
    val icon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
    return PictureInPictureParams.Builder()
        .setAspectRatio(Rational(w, h))
        .setActions(listOf(RemoteAction(Icon.createWithResource(context, icon), label, label, toggle)))
        .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(playing) }
        .build()
}

/** Enters picture-in-picture when the person leaves while a video plays. Returns whether it is on. */
@Composable
fun rememberPictureInPicture(activity: ComponentActivity, playing: Boolean, width: Int, height: Int, onToggle: () -> Unit): Boolean {
    var inPip by remember { mutableStateOf(activity.isInPictureInPictureMode) }
    val label = stringResource(if (playing) R.string.player_pause else R.string.common_play)
    val toggle by rememberUpdatedState(onToggle)
    val enter by rememberUpdatedState {
        if (playing && supportsPictureInPicture(activity)) activity.enterPictureInPictureMode(params(activity, playing, width, height, label))
    }

    DisposableEffect(activity) {
        val mode = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        // From Android 12 the system enters by itself (auto-enter).
        val leave = Runnable { if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enter() }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = toggle()
        }
        activity.addOnPictureInPictureModeChangedListener(mode)
        activity.addOnUserLeaveHintListener(leave)
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(ACTION_TOGGLE), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            activity.removeOnPictureInPictureModeChangedListener(mode)
            activity.removeOnUserLeaveHintListener(leave)
            activity.unregisterReceiver(receiver)
            // Other screens must not slide into picture-in-picture.
            if (supportsPictureInPicture(activity) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
            }
        }
    }
    LaunchedEffect(playing, width, height, label) {
        if (supportsPictureInPicture(activity)) activity.setPictureInPictureParams(params(activity, playing, width, height, label))
    }
    return inPip
}

fun ComponentActivity.enterPictureInPicture(width: Int, height: Int) {
    val (w, h) = pipRatio(width, height)
    if (supportsPictureInPicture(this)) enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(w, h)).build())
}
