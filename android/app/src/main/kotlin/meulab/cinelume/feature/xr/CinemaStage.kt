package meulab.cinelume.feature.xr

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.SurfaceView
import android.widget.TextView
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.IntSize2d
import androidx.xr.runtime.math.Pose
import androidx.xr.runtime.math.Quaternion
import androidx.xr.runtime.math.Vector3
import androidx.xr.scenecore.Entity
import androidx.xr.scenecore.GltfModel
import androidx.xr.scenecore.GltfModelEntity
import androidx.xr.scenecore.PanelEntity
import androidx.xr.scenecore.Space
import androidx.xr.scenecore.SpatialEnvironment
import androidx.xr.scenecore.scene
import java.nio.file.Paths
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * The SceneCore side of the cinema: a black void, the room, the film's surface and the subtitles,
 * all under one stage entity. Create and dispose on the main thread.
 */
internal class CinemaStage(private val session: Session, context: Context, onBack: () -> Unit, onScreenTap: () -> Unit) {
    private val environment = session.scene.spatialEnvironment
    private val previousEnvironment = environment.preferredSpatialEnvironment
    private val previousPassthrough = environment.preferredPassthroughOpacity

    // Where the system put the app's panel: in front of the viewer, facing them.
    private val panelPose = session.scene.mainPanelEntity.getPose(Space.ACTIVITY)
    private val yaw = (panelPose.rotation * Vector3(0f, 0f, 1f)).let { Math.toDegrees(atan2(it.x, it.z).toDouble()).toFloat() }
    private val eye = CinemaLayout.viewerEye(panelPose.translation.let { Point3(it.x, it.y, it.z) }, yaw)

    private val stage = Entity.create(session, "CinemaStage", parent = session.scene.activitySpace)
    private var screenSize = CinemaLayout.screenSize(16f / 9f)

    /**
     * The film. An ordinary panel, like the subtitles: a SurfaceEntity stays black on the Android XR
     * emulator (even when painted by hand), while a SurfaceView in a panel shows there.
     */
    val filmView = SurfaceView(context).apply {
        setOnClickListener { onScreenTap() }
        onUnhandledBack(onBack)
    }
    private val screen = PanelEntity.create(session, filmView, FILM_PX, "CinemaScreen", parent = stage)
    private val subtitleView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, SUBTITLE_TEXT_PX)
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(12f, 0f, 0f, Color.BLACK)
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        onUnhandledBack(onBack)
    }
    private val subtitles = PanelEntity.create(
        session, subtitleView, IntSize2d(SUBTITLE_WIDTH_PX, SUBTITLE_HEIGHT_PX), "CinemaSubtitles", parent = stage,
    )
    private var model: GltfModel? = null
    private var room: GltfModelEntity? = null
    private var disposed = false

    init {
        environment.preferredSpatialEnvironment = SpatialEnvironment.SpatialEnvironmentPreference(null, null)
        environment.preferredPassthroughOpacity = 0f
        screen.cornerRadius = 0f
        placeScreen()
        subtitles.setEnabled(false)
        placeSubtitles()
    }

    /** Loads the glTF from assets. Throws when the file or the renderer refuses. */
    suspend fun loadRoom() {
        val loaded = GltfModel.create(session, Paths.get("xr/cinema_room.glb"))
        if (disposed) return loaded.close()
        model = loaded
        room = GltfModelEntity.create(session, loaded, parent = stage)
    }

    fun sit(seat: CinemaSeat) {
        val origin = CinemaLayout.stageOrigin(eye, yaw, seat)
        stage.setPose(Pose(origin.toVector(), Quaternion.fromAxisAngle(Vector3(0f, 1f, 0f), yaw)))
    }

    fun setAspect(aspect: Float) {
        screenSize = CinemaLayout.screenSize(aspect)
        screen.sizeInPixels = IntSize2d(FILM_PX.width, (FILM_PX.width / aspect).roundToInt())
        placeScreen()
        placeSubtitles()
    }

    fun showSubtitle(text: CharSequence) {
        subtitleView.text = SpannableString(text).apply { setSpan(BackgroundColorSpan(SUBTITLE_SHADE), 0, length, 0) }
        subtitles.setEnabled(text.isNotEmpty())
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        // The session may already be gone when the activity is being destroyed.
        runCatching {
            // Detached entities are reclaimed by the library.
            subtitles.parent = null
            screen.parent = null
            room?.parent = null
            stage.parent = null
            model?.close()
            environment.preferredSpatialEnvironment = previousEnvironment
            environment.preferredPassthroughOpacity = previousPassthrough
        }
    }

    private fun placeScreen() {
        screen.setScale(screenSize.width / session.scene.virtualPixelDensity.convertPixelsToMeters(FILM_PX.width.toFloat()))
        screen.setPose(Pose(CinemaLayout.screenCenter.toVector()))
    }

    /** Over the bottom edge of the film, a few centimetres in front of it. */
    private fun placeSubtitles() {
        val density = session.scene.virtualPixelDensity
        val scale = screenSize.width / density.convertPixelsToMeters(SUBTITLE_WIDTH_PX.toFloat())
        subtitles.setScale(scale)
        val height = density.convertPixelsToMeters(SUBTITLE_HEIGHT_PX.toFloat()) * scale
        val center = CinemaLayout.screenCenter
        subtitles.setPose(Pose(Vector3(center.x, center.y - screenSize.height / 2 + height / 2 + 0.05f, center.z + 0.05f)))
    }

    private fun Point3.toVector() = Vector3(x, y, z)

    private companion object {
        val FILM_PX = IntSize2d(1920, 1080)
        const val SUBTITLE_WIDTH_PX = 1280
        const val SUBTITLE_HEIGHT_PX = 240
        const val SUBTITLE_TEXT_PX = 52f
        const val SUBTITLE_SHADE = 0x99000000.toInt()
    }
}
