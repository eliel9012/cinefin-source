import Foundation
import simd

/// The room Cinema renders around the screen.
enum CinemaRoomStyle: String, CaseIterable, Identifiable, Sendable {
    /// A real auditorium model with its light baked in: full 360 degrees, with parallax.
    case theater
    /// The original Labstream presentation: a screen in the dark.
    case dark

    var id: String { rawValue }

    var label: String {
        switch self {
        case .theater: String(localized: "Theater")
        case .dark: String(localized: "Dark")
        }
    }

    private static let defaultsKey = "cinema.room.style"

    static func load() -> CinemaRoomStyle {
        UserDefaults.standard.string(forKey: defaultsKey).flatMap(Self.init(rawValue:)) ?? .theater
    }

    func persist() {
        UserDefaults.standard.set(rawValue, forKey: Self.defaultsKey)
    }
}

/// Where the viewer sits in the theater. Changing seats moves the room, not the viewer.
enum CinemaSeat: String, CaseIterable, Identifiable, Sendable {
    case back
    case middle
    case front

    var id: String { rawValue }

    var label: String {
        switch self {
        case .back: String(localized: "Last Row")
        case .middle: String(localized: "Middle")
        case .front: String(localized: "Front")
        }
    }

    /// Rows forward from the last row, which is where the room is modeled from.
    var rowsForward: Int {
        switch self {
        case .back: 0
        case .middle: 2
        case .front: 4
        }
    }

    private static let defaultsKey = "cinema.room.seat"

    static func load() -> CinemaSeat {
        UserDefaults.standard.string(forKey: defaultsKey).flatMap(Self.init(rawValue:)) ?? .back
    }

    func persist() {
        UserDefaults.standard.set(rawValue, forKey: Self.defaultsKey)
    }
}

/// Stage and screen transforms for one Cinema presentation. The stage parents both the room and
/// the screen, so posture changes tilt the whole auditorium instead of pulling the screen off its
/// wall. The screen transform is relative to the stage.
struct CinemaRoomPresentation: Equatable, Sendable {
    var stagePosition: SIMD3<Float>
    var stagePitchRadians: Float
    var screenPosition: SIMD3<Float>
    var screenPitchRadians: Float
    var screenWidthMeters: Float
}

enum CinemaRoomLayout {
    /// Assumed seated eye height above the floor. The immersive origin is the viewer's floor.
    static let eyeHeight: Float = 1.2

    // From scripts/cinefin-build-room.py, in stage space with the viewer's seat at the origin.
    static let rowSpacing: Float = 1.0625
    static let riserHeight: Float = 0.375
    /// Just in front of the room's screen wall, so the wall can't cut through the video.
    static let theaterScreenCenter = SIMD3<Float>(-0.1875, 1.425, -9.65)
    static let theaterScreenMaxWidth: Float = 6.4
    static let theaterScreenMaxHeight: Float = 3.0

    static func presentation(style: CinemaRoomStyle,
                             seat: CinemaSeat,
                             aspectRatio: Float,
                             adjustment: CustomCinemaScreenAdjustment,
                             darkGeometry: CustomCinemaGeometry) -> CinemaRoomPresentation {
        switch style {
        case .dark:
            return CinemaRoomPresentation(stagePosition: .zero,
                                          stagePitchRadians: 0,
                                          screenPosition: darkGeometry.screenPosition,
                                          screenPitchRadians: darkGeometry.pitchRadians,
                                          screenWidthMeters: darkGeometry.screenWidthMeters)
        case .theater:
            let rows = Float(seat.rowsForward)
            return roomPresentation(
                seatOffset: SIMD3<Float>(0, rows * riserHeight, rows * rowSpacing),
                screenPosition: theaterScreenCenter,
                screenWidth: fittedWidth(aspectRatio: aspectRatio,
                                         maxWidth: theaterScreenMaxWidth,
                                         maxHeight: theaterScreenMaxHeight),
                adjustment: adjustment)
        }
    }

    static func fittedWidth(aspectRatio: Float, maxWidth: Float, maxHeight: Float) -> Float {
        let aspect = aspectRatio.isFinite && aspectRatio > 0 ? aspectRatio : 16.0 / 9.0
        return min(maxWidth, maxHeight * aspect)
    }

    private static func roomPresentation(seatOffset: SIMD3<Float>,
                                         screenPosition: SIMD3<Float>,
                                         screenWidth: Float,
                                         adjustment: CustomCinemaScreenAdjustment) -> CinemaRoomPresentation {
        let value = adjustment.clamped
        var offset = seatOffset
        offset.z -= value.distanceDeltaMeters
        // The reclined presets pair a tilt with a matching lift for the flat screen. Tilting the
        // room already provides that lift, so the height delta only applies to an untilted room.
        if value.pitchDegrees == 0 {
            offset.y += value.verticalDeltaMeters
        }

        // Pivot on the viewer's eyes so reclining keeps the viewer in place.
        let pitch = value.pitchRadians
        let eye = SIMD3<Float>(0, eyeHeight, 0)
        let rotation = simd_quatf(angle: pitch, axis: SIMD3<Float>(1, 0, 0))
        return CinemaRoomPresentation(stagePosition: rotation.act(offset - eye) + eye,
                                      stagePitchRadians: pitch,
                                      screenPosition: screenPosition,
                                      screenPitchRadians: 0,
                                      screenWidthMeters: screenWidth)
    }
}

/// How bright the room is and what color the film is throwing at it.
struct CinemaLighting: Equatable, Sendable {
    /// House lights, where 1 is fully lit.
    var houseLevel: Float
    /// Linear average color of the current picture. Zero means no light from the screen.
    var screenColor: SIMD3<Float>

    /// What the room's baked light is multiplied by, as sRGB values. It's never fully black, so the seats and walls
    /// stay faintly visible during a dark scene, like a real auditorium with its aisle lights on.
    var roomTint: SIMD3<Float> {
        let tint = SIMD3<Float>(repeating: 0.42 + houseLevel * 0.58) + screenColor * 0.58
        return min(tint, SIMD3<Float>(repeating: 1))
    }

    static let houseLightsUp = CinemaLighting(houseLevel: 0.7, screenColor: .zero)

    /// House level for the current moment of the session.
    static func targetHouseLevel(isPlaying: Bool, isInCredits: Bool) -> Float {
        if !isPlaying { return 0.5 }
        return isInCredits ? 0.35 : 0.03
    }

    /// Eases toward the targets. Lights fade down slowly like a real auditorium and return faster.
    /// The screen color is smoothed so a cut in the film can't strobe the whole room.
    mutating func step(targetHouseLevel: Float, targetScreenColor: SIMD3<Float>, deltaSeconds: Float) {
        let dt = max(deltaSeconds, 0)
        let houseTime: Float = targetHouseLevel < houseLevel ? 4 : 1.5
        houseLevel += (targetHouseLevel - houseLevel) * (1 - exp(-dt / houseTime))
        screenColor += (targetScreenColor - screenColor) * (1 - exp(-dt / 0.6))
    }
}

/// Where to put the Cinema room so its modeled eye lands on the viewer's real head.
///
/// The room is authored with the viewer's eye at `(0, eyeHeight, 0)` facing -Z, but the immersive
/// origin is only the floor below where the space opened. A viewer sitting lower than the modeled
/// eye, leaning, or off to the side of that origin ends up with a seatback between them and the
/// screen. Moving the room's parent to the measured head pose removes that assumption.
struct CinemaViewerCalibration: Equatable, Sendable {
    var translation: SIMD3<Float>
    var yawRadians: Float

    static let identity = CinemaViewerCalibration(translation: .zero, yawRadians: 0)

    /// How far the head may sit from the modeled eye before the reading is treated as bogus.
    static let maxHorizontalOffset: Float = 3
    static let verticalOffsetRange: ClosedRange<Float> = (-1.1)...1.0

    /// - Parameter head: the device anchor's origin-from-anchor transform.
    static func calibration(head: simd_float4x4) -> CinemaViewerCalibration? {
        let position = SIMD3<Float>(head.columns.3.x, head.columns.3.y, head.columns.3.z)
        guard position.x.isFinite, position.y.isFinite, position.z.isFinite else { return nil }
        guard simd_length(SIMD2<Float>(position.x, position.z)) <= maxHorizontalOffset else { return nil }

        let vertical = min(max(position.y - CinemaRoomLayout.eyeHeight, verticalOffsetRange.lowerBound),
                           verticalOffsetRange.upperBound)

        // Face the screen the way the viewer is facing. Looking almost straight up or down leaves
        // no usable heading, so keep the origin's heading then.
        let forward = -SIMD3<Float>(head.columns.2.x, head.columns.2.y, head.columns.2.z)
        let flat = SIMD2<Float>(forward.x, forward.z)
        let yaw: Float = simd_length(flat) > 0.2 ? atan2(-flat.x, -flat.y) : 0

        return CinemaViewerCalibration(translation: SIMD3<Float>(position.x, vertical, position.z),
                                       yawRadians: yaw)
    }

    var rotation: simd_quatf { simd_quatf(angle: yawRadians, axis: SIMD3<Float>(0, 1, 0)) }
}
