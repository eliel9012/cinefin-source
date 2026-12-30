package meulab.cinelume.xr

import meulab.cinelume.feature.xr.CinemaLayout
import meulab.cinelume.feature.xr.CinemaSeat
import meulab.cinelume.feature.xr.Point3
import meulab.cinelume.feature.xr.clockTime
import meulab.cinelume.feature.xr.jumpTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class CinemaLayoutTest {
    @Test
    fun screenKeepsAspectInsideTheWall() {
        val wide = CinemaLayout.screenSize(2.39f)
        assertEquals(6.4f, wide.width, 0.001f)
        assertEquals(6.4f / 2.39f, wide.height, 0.001f)
        val narrow = CinemaLayout.screenSize(4f / 3f)
        assertEquals(4f, narrow.width, 0.001f)
        assertEquals(3f, narrow.height, 0.001f)
        assertEquals(CinemaLayout.screenSize(16f / 9f), CinemaLayout.screenSize(Float.NaN))
    }

    @Test
    fun anamorphicVideoUsesPixelRatio() {
        assertEquals(16f / 9f, CinemaLayout.aspect(1440, 1080, 4f / 3f), 0.001f)
        assertEquals(16f / 9f, CinemaLayout.aspect(0, 0, 1f), 0.001f)
    }

    @Test
    fun seatsMoveTheRoomAsOnVisionPro() {
        val eye = Point3(0f, 0f, 0f)
        assertPoint(Point3(0f, -1.2f, 0f), CinemaLayout.stageOrigin(eye, 0f, CinemaSeat.Back))
        assertPoint(Point3(0f, -0.45f, 2.125f), CinemaLayout.stageOrigin(eye, 0f, CinemaSeat.Middle))
        assertPoint(Point3(0f, 0.3f, 4.25f), CinemaLayout.stageOrigin(eye, 0f, CinemaSeat.Front))
    }

    @Test
    fun roomTurnsWithTheViewer() {
        // A panel to the viewer's left faces +X: the viewer is 1.75 m along +X from it.
        val eye = CinemaLayout.viewerEye(Point3(-1.75f, 0.1f, 0f), 90f)
        assertPoint(Point3(0f, 0.1f, 0f), eye)
        assertPoint(Point3(2.125f, -0.35f, 0f), CinemaLayout.stageOrigin(eye, 90f, CinemaSeat.Middle))
    }

    @Test
    fun timesAndJumps() {
        assertEquals("0:05", clockTime(5_400))
        assertEquals("1:02:03", clockTime(3_723_000))
        assertEquals("0:00", clockTime(-5_000))
        assertEquals(0L, jumpTarget(4_000, -10_000, 60_000))
        assertEquals(60_000L, jumpTarget(55_000, 10_000, 60_000))
        assertEquals(65_000L, jumpTarget(55_000, 10_000, Long.MIN_VALUE + 1))
    }

    private fun assertPoint(expected: Point3, actual: Point3) {
        assertEquals(expected.x, actual.x, 0.001f)
        assertEquals(expected.y, actual.y, 0.001f)
        assertEquals(expected.z, actual.z, 0.001f)
    }
}
