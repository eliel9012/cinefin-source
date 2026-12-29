#if os(visionOS)
import Testing
import simd
@testable import Labstream

@Suite("Cinema viewer calibration")
struct CinemaViewerCalibrationTests {
    private func head(at position: SIMD3<Float>, yaw: Float = 0) -> simd_float4x4 {
        var transform = simd_float4x4(simd_quatf(angle: yaw, axis: SIMD3<Float>(0, 1, 0)))
        transform.columns.3 = SIMD4<Float>(position, 1)
        return transform
    }

    private func modeledEyeInWorld(_ calibration: CinemaViewerCalibration) -> SIMD3<Float> {
        calibration.translation + calibration.rotation.act(SIMD3<Float>(0, CinemaRoomLayout.eyeHeight, 0))
    }

    @Test("A head exactly at the modeled eye leaves the room where it is")
    func modeledEye() throws {
        let calibration = try #require(CinemaViewerCalibration.calibration(
            head: head(at: SIMD3<Float>(0, CinemaRoomLayout.eyeHeight, 0))))
        #expect(simd_length(calibration.translation) < 1e-5)
        #expect(abs(calibration.yawRadians) < 1e-5)
    }

    @Test("A viewer sitting low and off to the side gets the modeled eye moved onto their head")
    func lowAndOffset() throws {
        // A low sofa, half a meter right of and behind where the space opened: the case that left
        // a seatback in front of the viewer's eyes.
        let real = SIMD3<Float>(0.5, 0.8, 0.4)
        let calibration = try #require(CinemaViewerCalibration.calibration(head: head(at: real)))
        #expect(simd_distance(modeledEyeInWorld(calibration), real) < 1e-4)
    }

    @Test("The screen ends up in front of the direction the viewer faces")
    func facingSideways() throws {
        let yaw = Float.pi / 2
        let calibration = try #require(CinemaViewerCalibration.calibration(
            head: head(at: SIMD3<Float>(0, CinemaRoomLayout.eyeHeight, 0), yaw: yaw)))
        let viewerForward = simd_quatf(angle: yaw, axis: SIMD3<Float>(0, 1, 0)).act(SIMD3<Float>(0, 0, -1))
        let screen = calibration.rotation.act(CinemaRoomLayout.theaterScreenCenter)
        #expect(simd_dot(simd_normalize(SIMD2(screen.x, screen.z)),
                         SIMD2(viewerForward.x, viewerForward.z)) > 0.99)
    }

    @Test("Looking straight down keeps the origin's heading")
    func lookingDown() throws {
        var transform = simd_float4x4(simd_quatf(angle: -.pi / 2, axis: SIMD3<Float>(1, 0, 0)))
        transform.columns.3 = SIMD4<Float>(0, 1.1, 0, 1)
        let calibration = try #require(CinemaViewerCalibration.calibration(head: transform))
        #expect(calibration.yawRadians == 0)
    }

    @Test("Bogus readings are rejected or clamped")
    func bogus() {
        #expect(CinemaViewerCalibration.calibration(head: head(at: SIMD3<Float>(.nan, 1, 0))) == nil)
        #expect(CinemaViewerCalibration.calibration(head: head(at: SIMD3<Float>(5, 1, 0))) == nil)
        let floor = CinemaViewerCalibration.calibration(head: head(at: SIMD3<Float>(0, -3, 0)))
        #expect(floor?.translation.y == CinemaViewerCalibration.verticalOffsetRange.lowerBound)
    }
}
#endif
