import Foundation
import Testing
@testable import PMSKit

@Suite struct MusicLyricsTests {
    @Test func lrcParsesRepeatedTimestampsInTimeOrder() {
        let lines = LRCParser.parse("""
        [ar:Someone]
        [00:20.50]second
        [00:10.00][01:00.25]chorus
        [00:30.00]
        """)
        #expect(lines.map(\.text) == ["chorus", "second", "", "chorus"])
        #expect(lines.map(\.start) == [10, 20.5, 30, 60.25])
    }

    @Test func lrcAppliesOffsetAndStripsWordTimestamps() {
        let lines = LRCParser.parse("""
        [offset:+500]
        [00:10.00]<00:10.00>one <00:10.50>two
        """)
        #expect(lines == [LyricsLine(start: 9.5, text: "one two")])
    }

    @Test func lrcWithoutTimestampsHasNoLines() {
        #expect(LRCParser.parse("just words\nmore words").isEmpty)
    }

    @Test func activeLineFollowsTheClock() {
        let document = LyricsDocument(lines: [LyricsLine(start: 5, text: "a"), LyricsLine(start: 10, text: "b")],
                                      source: .server)
        #expect(document.activeLineIndex(at: 1) == nil)
        #expect(document.activeLineIndex(at: 5) == 0)
        #expect(document.activeLineIndex(at: 99) == 1)
    }

    @Test func jellyfinTicksBecomeSeconds() throws {
        let json = #"{"Metadata":{"IsSynced":true},"Lyrics":[{"Text":"a","Start":15000000},{"Text":"b","Start":30000000}]}"#
        let document = try #require(try JellyfinLyrics.document(from: Data(json.utf8)))
        #expect(document.isSynced)
        #expect(document.source == .server)
        #expect(document.lines.map(\.start) == [1.5, 3])
    }

    @Test func jellyfinPlainTextStaysUnsynced() throws {
        let missing = #"{"Lyrics":[{"Text":"a"},{"Text":"b"}]}"#
        let sameStamp = #"{"Lyrics":[{"Text":"a","Start":0},{"Text":"b","Start":0}]}"#
        for json in [missing, sameStamp] {
            let document = try #require(try JellyfinLyrics.document(from: Data(json.utf8)))
            #expect(!document.isSynced)
            #expect(document.lines.map(\.text) == ["a", "b"])
        }
    }

    @Test func jellyfinEmptyPayloadIsNoLyrics() throws {
        #expect(try JellyfinLyrics.document(from: Data(#"{"Lyrics":[]}"#.utf8)) == nil)
    }

    @Test func serverWinsUnlessOnlyOnlineIsSynced() {
        let plainServer = LyricsDocument(lines: [LyricsLine(start: nil, text: "a")], source: .server)
        let syncedServer = LyricsDocument(lines: [LyricsLine(start: 1, text: "a")], source: .server)
        let plainOnline = LyricsDocument(lines: [LyricsLine(start: nil, text: "b")], source: .lrclib)
        let syncedOnline = LyricsDocument(lines: [LyricsLine(start: 1, text: "b")], source: .lrclib)
        #expect(LyricsDocument.preferred(server: syncedServer, online: syncedOnline) == syncedServer)
        #expect(LyricsDocument.preferred(server: plainServer, online: syncedOnline) == syncedOnline)
        #expect(LyricsDocument.preferred(server: plainServer, online: plainOnline) == plainServer)
        #expect(LyricsDocument.preferred(server: nil, online: plainOnline) == plainOnline)
        #expect(LyricsDocument.preferred(server: nil, online: nil) == nil)
    }

    @Test func lrclibRejectsSyncFromAnotherCut() {
        let otherCut = LRCLib.Record(duration: 300, plainLyrics: nil, syncedLyrics: "[00:01.00]x")
        let close = LRCLib.Record(duration: 201, plainLyrics: nil, syncedLyrics: "[00:02.00]y")
        #expect(LRCLib.bestMatch(in: [otherCut], duration: 200) == nil)
        #expect(LRCLib.bestMatch(in: [otherCut, close], duration: 200) == close)
    }

    @Test func lrclibFallsBackToPlainNearTheRuntime() {
        let plain = LRCLib.Record(duration: 210, plainLyrics: "words", syncedLyrics: nil)
        let farSynced = LRCLib.Record(duration: 240, plainLyrics: "x", syncedLyrics: "[00:01.00]x")
        #expect(LRCLib.bestMatch(in: [farSynced, plain], duration: 200) == plain)
    }

    @Test func lrclibWithoutRuntimePrefersSynced() {
        let plain = LRCLib.Record(duration: 1, plainLyrics: "words", syncedLyrics: nil)
        let synced = LRCLib.Record(duration: 2, plainLyrics: nil, syncedLyrics: "[00:01.00]x")
        #expect(LRCLib.bestMatch(in: [plain, synced], duration: nil) == synced)
    }

    @Test func lrclibInstrumentalIsReported() throws {
        let record = LRCLib.Record(duration: 200, instrumental: true, plainLyrics: nil, syncedLyrics: nil)
        let document = try #require(LRCLib.document(from: record))
        #expect(document.isInstrumental)
        #expect(document.lines.isEmpty)
    }

    @Test func variousArtistsIsNotAPerformer() {
        #expect(LRCLib.usableArtist("Various Artists") == nil)
        #expect(LRCLib.usableArtist("") == nil)
        #expect(LRCLib.usableArtist("Someone") == "Someone")
    }

    @Test func searchURLEncodesNames() throws {
        let url = try #require(LRCLib.searchURL(track: "Água & Vinho", artist: "A/B"))
        #expect(url.host == "lrclib.net")
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems
        #expect(items?.first { $0.name == "track_name" }?.value == "Água & Vinho")
        #expect(items?.first { $0.name == "artist_name" }?.value == "A/B")
    }
}
