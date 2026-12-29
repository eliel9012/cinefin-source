import Foundation
import Testing
@testable import PMSKit

@Suite("Rail artwork slot height")
struct RailArtworkSlotPolicyTests {
    private func movie(_ key: String, aspect: Double? = nil) -> MediaItem {
        MediaItem(ratingKey: key, title: key, type: "movie", primaryImageAspectRatio: aspect)
    }

    @Test("A landscape first card still reserves the portrait height of the cards after it")
    func landscapeFirst() throws {
        let height = try #require(RailArtworkSlotPolicy.tallestPosterHeight(
            for: [movie("wide", aspect: 16.0 / 9.0), movie("tall")], width: 110, isHome: true))
        #expect(abs(height - 165) < 0.001)
    }

    @Test("A rail of only landscape posters keeps their own height")
    func onlyLandscape() throws {
        let height = try #require(RailArtworkSlotPolicy.tallestPosterHeight(
            for: [movie("a", aspect: 16.0 / 9.0)], width: 160, isHome: true))
        #expect(abs(height - 90) < 0.001)
    }

    @Test("Episode stills reserve nothing; Home episodes on season posters count as posters")
    func episodes() throws {
        let still = MediaItem(ratingKey: "e1", title: "E1", type: "episode", thumb: "still")
        let inherited = MediaItem(ratingKey: "e2", title: "E2", type: "episode",
                                  parentThumb: "season-poster")
        #expect(RailArtworkSlotPolicy.tallestPosterHeight(for: [still], width: 110, isHome: true) == nil)
        #expect(RailArtworkSlotPolicy.tallestPosterHeight(for: [inherited], width: 110, isHome: false) == nil)
        let height = try #require(RailArtworkSlotPolicy.tallestPosterHeight(
            for: [still, inherited], width: 110, isHome: true))
        #expect(abs(height - 165) < 0.001)
    }

    @Test("An empty rail reserves nothing")
    func empty() {
        #expect(RailArtworkSlotPolicy.tallestPosterHeight(for: [], width: 110, isHome: true) == nil)
    }
}
