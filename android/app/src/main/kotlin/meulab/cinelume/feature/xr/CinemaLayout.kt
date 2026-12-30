package meulab.cinelume.feature.xr

import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Rows forward from the last row, which is where the room is modeled from. */
enum class CinemaSeat(val rowsForward: Int) { Back(0), Middle(2), Front(4) }

data class Point3(val x: Float, val y: Float, val z: Float)

/** Screen size in metres. */
data class ScreenSize(val width: Float, val height: Float)

/**
 * The numbers of the Vision Pro room (CinemaRoomLayout.swift, scripts/cinefin-build-room.py), in
 * stage space: metres, Y up, -Z toward the screen, the last-row viewer's floor at the origin.
 */
object CinemaLayout {
    private const val EYE_HEIGHT = 1.2f
    private const val ROW_SPACING = 1.0625f
    private const val RISER_HEIGHT = 0.375f
    private const val MAX_WIDTH = 6.4f
    private const val MAX_HEIGHT = 3.0f
    val screenCenter = Point3(-0.1875f, 1.425f, -9.65f)

    /** How far in front of the viewer the system places the app's panel in full space. */
    private const val PANEL_DISTANCE = 1.75f

    fun aspect(videoWidth: Int, videoHeight: Int, pixelRatio: Float): Float {
        val value = videoWidth * pixelRatio / videoHeight
        return if (value.isFinite() && value > 0f) value else 16f / 9f
    }

    fun screenSize(aspect: Float): ScreenSize {
        val safe = if (aspect.isFinite() && aspect > 0f) aspect else 16f / 9f
        val width = min(MAX_WIDTH, MAX_HEIGHT * safe)
        return ScreenSize(width, width / safe)
    }

    /**
     * The viewer's eyes, worked out from the app panel the system put in front of them.
     * [yawDegrees] is the direction the panel faces (0 is +Z, toward a viewer looking down -Z).
     */
    fun viewerEye(panel: Point3, yawDegrees: Float): Point3 {
        val away = turned(Point3(0f, 0f, PANEL_DISTANCE), yawDegrees)
        return Point3(panel.x + away.x, panel.y, panel.z + away.z)
    }

    /** Where the room's origin goes so that the chosen seat lands on [eye]. Changing seats moves the room. */
    fun stageOrigin(eye: Point3, yawDegrees: Float, seat: CinemaSeat): Point3 {
        val rows = seat.rowsForward
        val offset = turned(Point3(0f, rows * RISER_HEIGHT - EYE_HEIGHT, rows * ROW_SPACING), yawDegrees)
        return Point3(eye.x + offset.x, eye.y + offset.y, eye.z + offset.z)
    }

    /** Rotation about the vertical axis. */
    private fun turned(point: Point3, yawDegrees: Float): Point3 {
        val radians = Math.toRadians(yawDegrees.toDouble())
        val s = sin(radians).toFloat()
        val c = cos(radians).toFloat()
        return Point3(point.x * c + point.z * s, point.y, point.z * c - point.x * s)
    }
}

/** `h:mm:ss` or `m:ss`; negative and unknown times read as zero. */
fun clockTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    fun two(value: Long) = value.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
}

/** A 10 s jump kept inside the film. [duration] below or at zero means unknown. */
fun jumpTarget(position: Long, delta: Long, duration: Long): Long {
    val target = (position + delta).coerceAtLeast(0)
    return if (duration > 0) target.coerceAtMost(duration) else target
}
