import ARKit
import QuartzCore
import RealityKit
import os

/// Parents the Cinema stage and moves it so the room's modeled eye sits on the viewer's head.
///
/// World tracking needs no authorization prompt. It is read once when Cinema opens and again
/// whenever the viewer recenters; the room never follows the head between those moments, because
/// a theater that drifts with every head movement would be worse than one that is slightly off.
@MainActor
final class CinemaViewerAnchor {
    let root = Entity()

    private static let log = Logger(subsystem: "fun.meulab.cinefin", category: "CinemaViewer")

    private let session = ARKitSession()
    private let worldTracking = WorldTrackingProvider()
    private var isRunning = false

    func calibrate() async {
        guard WorldTrackingProvider.isSupported else {
            Self.log.info("World tracking unsupported; Cinema keeps the immersive origin")
            return
        }
        if !isRunning {
            do {
                try await session.run([worldTracking])
                isRunning = true
            } catch {
                Self.log.error("World tracking failed to start: \(error.localizedDescription, privacy: .public)")
                return
            }
        }

        // The first device anchors can arrive a moment after the provider starts running.
        for _ in 0..<40 {
            if Task.isCancelled { return }
            if let anchor = worldTracking.queryDeviceAnchor(atTimestamp: CACurrentMediaTime()),
               anchor.isTracked {
                apply(head: anchor.originFromAnchorTransform)
                return
            }
            try? await Task.sleep(for: .milliseconds(50))
        }
        Self.log.info("No tracked head pose; Cinema keeps the immersive origin")
    }

    func stop() {
        guard isRunning else { return }
        session.stop()
        isRunning = false
    }

    private func apply(head: simd_float4x4) {
        let head3 = head.columns.3
        guard let calibration = CinemaViewerCalibration.calibration(head: head) else {
            Self.log.info("Rejected head pose x=\(head3.x) y=\(head3.y) z=\(head3.z)")
            return
        }
        root.position = calibration.translation
        root.orientation = calibration.rotation
        Self.log.info(
            "Head x=\(head3.x) y=\(head3.y) z=\(head3.z); room offset y=\(calibration.translation.y) yaw=\(calibration.yawRadians)")
    }
}
