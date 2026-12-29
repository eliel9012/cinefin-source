#if DEBUG
import RealityKit
import SwiftUI
import UIKit

/// Opens a Cinema room without a server or a player, so it can be inspected on the simulator:
/// launch with `--cinefin-room-preview theater`, plus optional `--cinefin-room-seat <seat>`,
/// `--cinefin-room-level <0...1>` for the house lights, and `--cinefin-room-yaw <degrees>` and `--cinefin-room-pitch <degrees>` to look around.
/// `--cinefin-room-film-art <slug>` projects a fixture still (`DebugFixtureArtwork`, original
/// art only) onto the screen instead of the flat color, for store screenshots.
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

            var screenMaterial = UnlitMaterial(color: UIColor(red: 0.16, green: 0.3, blue: 0.5, alpha: 1))
            var screenColor = SIMD3<Float>(0.16, 0.3, 0.5)
            if let slug = Self.argument("--cinefin-room-film-art"),
               let still = DebugFixtureArtwork.image(itemID: "jellyfin-\(slug)", width: 1920, height: 1080),
               let texture = try? await TextureResource(image: still, options: .init(semantic: .color)) {
                screenMaterial = UnlitMaterial()
                screenMaterial.color = .init(tint: .white, texture: .init(texture))
                screenColor = Self.averageColor(of: still) ?? screenColor
            }
            let screen = ModelEntity(
                mesh: .generatePlane(width: presentation.screenWidthMeters,
                                     height: presentation.screenWidthMeters * 9 / 16),
                materials: [screenMaterial])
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
            scene.apply(CinemaLighting(houseLevel: level, screenColor: screenColor))
            // Bypasses the player's sampler, so the room can also be seen with no light from a film.
            if Self.argument("--cinefin-room-film") == "off" {
                scene.apply(CinemaLighting(houseLevel: level, screenColor: .zero))
            }
        }
    }
}

extension CinemaRoomPreview {
    /// Mean color of a still, so the room's screen spill matches what is projected.
    static func averageColor(of image: CGImage) -> SIMD3<Float>? {
        var pixel = [UInt8](repeating: 0, count: 4)
        guard let context = CGContext(data: &pixel, width: 1, height: 1, bitsPerComponent: 8,
                                      bytesPerRow: 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                      bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
        context.interpolationQuality = .medium
        context.draw(image, in: CGRect(x: 0, y: 0, width: 1, height: 1))
        return SIMD3<Float>(Float(pixel[0]), Float(pixel[1]), Float(pixel[2])) / 255
    }
}

struct CinemaRoomPreviewLauncher: ViewModifier {
    @Environment(\.openImmersiveSpace) private var openImmersiveSpace
    @Environment(\.dismissWindow) private var dismissWindow

    func body(content: Content) -> some View {
        let isPreviewing = CinemaRoomPreview.argument("--cinefin-room-preview") != nil
        content
            .opacity(isPreviewing ? 0 : 1)
            .task {
                guard isPreviewing else { return }
                let result = await openImmersiveSpace(id: CinemaRoomPreview.immersiveSpaceID)
                // A projected still is a screenshot run: close the (invisible) main window too, so
                // its grabber does not float in front of the screen, as real Cinema does.
                if case .opened = result, CinemaRoomPreview.argument("--cinefin-room-film-art") != nil {
                    dismissWindow(id: CustomCinemaMode.mainWindowID)
                }
            }
    }
}
#endif
