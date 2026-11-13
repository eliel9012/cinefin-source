import Foundation
import Testing
@testable import PMSKit

struct JellyfinOfflineAudioTests {
    private let server = URL(string: "https://jellyfin.example.com")!

    @Test func playableContainersKeepTheOriginalFile() {
        #expect(JellyfinOfflineAudioPlan(container: "flac") == .original(fileExtension: "flac"))
        #expect(JellyfinOfflineAudioPlan(container: "MP3") == .original(fileExtension: "mp3"))
    }

    @Test func jellyfinContainerListsResolveToTheirPlayableEntry() {
        #expect(JellyfinOfflineAudioPlan(container: "mov,mp4,m4a,3gp,3g2,mj2") == .original(fileExtension: "m4a"))
    }

    @Test func unplayableOrUnknownContainersConvert() {
        #expect(JellyfinOfflineAudioPlan(container: "ogg") == .convertedToMP3)
        #expect(JellyfinOfflineAudioPlan(container: "wma") == .convertedToMP3)
        #expect(JellyfinOfflineAudioPlan(container: nil) == .convertedToMP3)
        #expect(JellyfinOfflineAudioPlan(container: "") == .convertedToMP3)
    }

    @Test func originalPlanRequestsTheStaticFile() throws {
        let url = try JellyfinLibrary.offlineAudioURL(server: server, itemId: "abc123", plan: .original(fileExtension: "flac"))
        #expect(url.absoluteString == "https://jellyfin.example.com/Audio/abc123/stream?static=true")
    }

    @Test func convertedPlanRequestsMP3() throws {
        let url = try JellyfinLibrary.offlineAudioURL(server: server, itemId: "abc123", plan: .convertedToMP3)
        #expect(url.path == "/Audio/abc123/stream.mp3")
        #expect(url.query?.contains("audioCodec=mp3") == true)
    }

    @Test func serverSubpathIsPreserved() throws {
        let url = try JellyfinLibrary.offlineAudioURL(server: URL(string: "https://example.com/jellyfin")!,
                                                      itemId: "abc",
                                                      plan: .original(fileExtension: "mp3"))
        #expect(url.path == "/jellyfin/Audio/abc/stream")
    }

    @Test func itemIDsCannotEscapeThePath() throws {
        let url = try JellyfinLibrary.offlineAudioURL(server: server, itemId: "../Users", plan: .original(fileExtension: "mp3"))
        #expect(url.absoluteString.contains("/Audio/%2E%2E%2FUsers/stream"))
    }
}
