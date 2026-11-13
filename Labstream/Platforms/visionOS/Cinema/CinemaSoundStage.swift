import AVFoundation
import os

/// Tells the system to present film audio on a large sound stage while Cinema is open. `AVPlayer`
/// audio doesn't pass through RealityKit, so `ReverbComponent` can't affect it; the session's
/// spatial experience is what shapes how the film sounds in the room.
enum CinemaSoundStage {
    private static let log = Logger(subsystem: "fun.meulab.cinefin", category: "CinemaRoom")

    static func enterCinema() {
        set(.headTracked(soundStageSize: .large, anchoringStrategy: .automatic))
    }

    static func leaveCinema() {
        set(.headTracked(soundStageSize: .automatic, anchoringStrategy: .automatic))
    }

    private static func set(_ experience: AVAudioSession.HeadTrackedSpatialExperience) {
        do {
            try AVAudioSession.sharedInstance().setIntendedSpatialExperience(experience)
        } catch {
            // The film still plays with the default stage, so this is never worth surfacing.
            log.error("Sound stage not applied: \(error.localizedDescription, privacy: .public)")
        }
    }
}
