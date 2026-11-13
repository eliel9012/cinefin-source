#if DEBUG
import RealityKit
import SwiftUI
import UIKit

/// Opens a Cinema room without a server or a player, so it can be inspected on the simulator:
/// launch with `--cinefin-room-preview theater`, plus optional `--cinefin-room-seat <seat>`,
/// `--cinefin-room-level <0...1>` for the house lights, and `--cinefin-room-yaw <degrees>` and `--cinefin-room-pitch <degrees>` to look around.
struct CinemaRoomPreview: View {
    static let immersiveSpaceID = "cinema-room-preview"

    static func argument(_ name: String) -> String? {
        let arguments = ProcessInfo.processInfo.arguments
        guard let index = arguments.firstIndex(of: name), arguments.indices.contains(index + 1) else { return nil }
        return arguments[index + 1]
    }

    @State private var scene = CinemaRoomScene()

    var body: some View {
        RealityView { content in
            let style = Self.argument("--cinefin-room-preview").flatMap(CinemaRoomStyle.init(rawValue:)) ?? .theater
            let seat = Self.argument("--cinefin-room-seat").flatMap(CinemaSeat.init(rawValue:)) ?? .back
            let level = Self.argument("--cinefin-room-level").flatMap(Float.init) ?? CinemaLighting.houseLightsUp.houseLevel
            let yaw = (Self.argument("--cinefin-room-yaw").flatMap(Float.init) ?? 0) * .pi / 180

            let presentation = CinemaRoomLayout.presentation(style: style,
                                                             seat: seat,
                                                             aspectRatio: 16.0 / 9.0,
                                                             adjustment: .default,
                                                             darkGeometry: .default)
            scene.stage.position = presentation.stagePosition

            let screen = ModelEntity(
                mesh: .generatePlane(width: presentation.screenWidthMeters,
                                     height: presentation.screenWidthMeters * 9 / 16),
                materials: [UnlitMaterial(color: UIColor(red: 0.16, green: 0.3, blue: 0.5, alpha: 1))])
            screen.position = presentation.screenPosition
            scene.stage.addChild(screen)

            let turntable = Entity()
            let pitch = (Self.argument("--cinefin-room-pitch").flatMap(Float.init) ?? 0) * .pi / 180
            // Pivots on the eyes, so looking around doesn't also move the viewer.
            let eye = SIMD3<Float>(0, CinemaRoomLayout.eyeHeight, 0)
            let look = simd_quatf(angle: pitch, axis: SIMD3<Float>(1, 0, 0)) * simd_quatf(angle: yaw, axis: SIMD3<Float>(0, 1, 0))
            turntable.orientation = look
            turntable.position = eye - look.act(eye)
            turntable.addChild(scene.stage)
            content.add(turntable)

            await scene.configure(style: style)
            scene.apply(CinemaLighting(houseLevel: level, screenColor: SIMD3<Float>(0.16, 0.3, 0.5)))
            // Bypasses the player's sampler, so the room can also be seen with no light from a film.
            if Self.argument("--cinefin-room-film") == "off" {
                scene.apply(CinemaLighting(houseLevel: level, screenColor: .zero))
            }
        }
    }
}

struct CinemaRoomPreviewLauncher: ViewModifier {
    @Environment(\.openImmersiveSpace) private var openImmersiveSpace

    func body(content: Content) -> some View {
        let isPreviewing = CinemaRoomPreview.argument("--cinefin-room-preview") != nil
        content
            .opacity(isPreviewing ? 0 : 1)
            .task {
                guard isPreviewing else { return }
                _ = await openImmersiveSpace(id: CinemaRoomPreview.immersiveSpaceID)
            }
    }
}
#endif
