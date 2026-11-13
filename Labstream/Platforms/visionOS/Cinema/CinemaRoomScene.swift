import Foundation
import RealityKit
import UIKit
import os

/// Owns the entities of the Cinema room. `stage` parents both the room and the screen, so posture
/// changes move them together. The room's light is baked into its textures by
/// `scripts/cinefin-build-room.py`, so it draws unlit and needs no real-time lights; `apply` only
/// changes a tint, which makes it cheap enough to run on the ambience loop.
@MainActor
final class CinemaRoomScene {
    let stage = Entity()

    private static let log = Logger(subsystem: "fun.meulab.cinefin", category: "CinemaRoom")

    private let room = Entity()
    private var parts: [(entity: ModelEntity, texture: TextureResource)] = []
    private var isTheaterLoaded = false
    private var isTheaterShown = false
    private var appliedTint: SIMD3<Float>?

    init() {
        stage.addChild(room)
    }

    func configure(style: CinemaRoomStyle) async {
        isTheaterShown = style == .theater
        room.isEnabled = isTheaterShown
        guard isTheaterShown, !isTheaterLoaded else { return }
        isTheaterLoaded = true
        do {
            try await loadTheater()
        } catch {
            isTheaterLoaded = false
            Self.log.error("Cinema room failed to load: \(error.localizedDescription, privacy: .public)")
        }
    }

    func apply(_ lighting: CinemaLighting) {
        guard isTheaterShown, !parts.isEmpty else { return }
        let tint = lighting.roomTint
        if let appliedTint, simd_distance(appliedTint, tint) < 0.004 { return }
        appliedTint = tint
        for part in parts {
            part.entity.model?.materials = [Self.material(texture: part.texture, tint: tint)]
        }
    }

    private func loadTheater() async throws {
        guard let url = Bundle.main.url(forResource: "cinema_room", withExtension: "usdc") else {
            throw CocoaError(.fileNoSuchFile)
        }
        let model = try await Entity(contentsOf: url)
        var loaded: [(entity: ModelEntity, texture: TextureResource)] = []
        for (name, textureName) in [("near", "cinema_room_near"), ("far", "cinema_room_far")] {
            guard let entity = Self.firstModel(named: name, in: model),
                  let textureURL = Bundle.main.url(forResource: textureName, withExtension: "png") else {
                throw CocoaError(.fileNoSuchFile)
            }
            let texture = try await TextureResource(contentsOf: textureURL, options: .init(semantic: .color))
            loaded.append((entity, texture))
        }
        parts = loaded
        appliedTint = nil
        apply(.houseLightsUp)
        room.addChild(model)
    }

    /// Blender exports each mesh inside a transform of the same name, so the name can match twice.
    private static func firstModel(named name: String, in entity: Entity) -> ModelEntity? {
        if entity.name == name, let model = entity as? ModelEntity { return model }
        for child in entity.children {
            if let found = firstModel(named: name, in: child) { return found }
        }
        return nil
    }

    private static func material(texture: TextureResource, tint: SIMD3<Float>) -> UnlitMaterial {
        var material = UnlitMaterial()
        material.color = .init(tint: UIColor(red: CGFloat(tint.x), green: CGFloat(tint.y), blue: CGFloat(tint.z), alpha: 1),
                               texture: .init(texture))
        // The source model's faces don't all wind the same way, and any culled one would be a hole.
        material.faceCulling = .none
        return material
    }
}
