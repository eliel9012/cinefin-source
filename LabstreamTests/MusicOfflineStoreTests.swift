#if !os(tvOS)
import Foundation
import PMSKit
import Testing
@testable import Labstream

/// Stands in for a Jellyfin server, so the whole download path runs without one.
private final class FakeJellyfinServer: URLProtocol {
    nonisolated(unsafe) static var audioStatus = 200
    nonisolated(unsafe) static var requests: [URLRequest] = []

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        Self.requests.append(request)
        let isAudio = request.url?.path.contains("/Audio/") == true
        let status = isAudio ? Self.audioStatus : 200
        let response = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(isAudio ? "audio-bytes".utf8 : "cover-bytes".utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

@MainActor
@Suite(.serialized)
struct MusicOfflineStoreTests {
    private func makeStore() -> (MusicOfflineStore, URL) {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [FakeJellyfinServer.self]
        FakeJellyfinServer.audioStatus = 200
        FakeJellyfinServer.requests = []
        return (MusicOfflineStore(directory: directory, session: URLSession(configuration: configuration)), directory)
    }

    private func signedInModel(server: String = "https://jellyfin.example.com") -> AppModel {
        let model = AppModel(identity: PlatformClientIdentity.make(clientIdentifier: "music-offline"),
                             activeBackend: .jellyfin)
        model.applyMediaBrowserSession(backend: .jellyfin,
                                       server: URL(string: server)!,
                                       token: "jellyfin-token",
                                       userID: "user",
                                       serverID: "server")
        return model
    }

    private func item(_ id: String = "track-1") -> MediaItem {
        MediaItem(ratingKey: id, title: "Song", type: "track", duration: 1_000,
                  grandparentTitle: "Artist", parentTitle: "Album", parentRatingKey: "album-1",
                  parentIndex: 1, index: 3)
    }

    private func waitForTransfers(_ store: MusicOfflineStore) async {
        for _ in 0..<200 where store.activeTransferCount > 0 {
            try? await Task.sleep(for: .milliseconds(20))
        }
    }

    @Test func aDownloadedTrackPlaysFromItsLocalFile() async throws {
        let (store, directory) = makeStore()
        defer { try? FileManager.default.removeItem(at: directory) }
        let model = signedInModel()

        store.download([item()], appModel: model)
        await waitForTransfers(store)

        #expect(store.isDownloaded("track-1"))
        let local = try #require(store.localFileURL(for: item(), appModel: model))
        #expect(try Data(contentsOf: local) == Data("audio-bytes".utf8))
        #expect(store.albums.first?.title == "Album")
        #expect(store.albums.first?.coverURL != nil)

        let audioRequest = try #require(FakeJellyfinServer.requests.first { $0.url?.path.contains("/Audio/") == true })
        #expect(audioRequest.url?.path == "/Audio/track-1/stream.mp3")
        #expect(audioRequest.value(forHTTPHeaderField: "Authorization")?.contains("jellyfin-token") == true)
    }

    @Test func downloadsSurviveARelaunch() async {
        let (store, directory) = makeStore()
        defer { try? FileManager.default.removeItem(at: directory) }
        store.download([item()], appModel: signedInModel())
        await waitForTransfers(store)

        #expect(MusicOfflineStore(directory: directory).isDownloaded("track-1"))
    }

    @Test func aDownloadedTrackStillPlaysWithNoServerConnection() async {
        let (store, directory) = makeStore()
        defer { try? FileManager.default.removeItem(at: directory) }
        store.download([item()], appModel: signedInModel())
        await waitForTransfers(store)

        let offline = AppModel(identity: PlatformClientIdentity.make(clientIdentifier: "music-offline"),
                               activeBackend: .jellyfin)
        #expect(store.localFileURL(for: item(), appModel: offline) != nil)
    }

    @Test func anotherServersTrackWithTheSameIDIsNotPlayedFromDisk() async {
        let (store, directory) = makeStore()
        defer { try? FileManager.default.removeItem(at: directory) }
        store.download([item()], appModel: signedInModel())
        await waitForTransfers(store)

        #expect(store.localFileURL(for: item(), appModel: signedInModel(server: "https://other.example.com")) == nil)
    }

    @Test func aServerErrorIsReportedAndCanBeRetried() async {
        let (store, directory) = makeStore()
        defer { try? FileManager.default.removeItem(at: directory) }
        let model = signedInModel()
        FakeJellyfinServer.audioStatus = 500

        store.download([item()], appModel: model)
        await waitForTransfers(store)
        #expect(!store.isDownloaded("track-1"))
        #expect(store.failedTransferCount == 1)

        FakeJellyfinServer.audioStatus = 200
        store.retryFailed(items: [item()], appModel: model)
        await waitForTransfers(store)
        #expect(store.isDownloaded("track-1"))
        #expect(store.failedTransferCount == 0)
    }

    @Test func downloadsAreJellyfinOnly() {
        let (store, directory) = makeStore()
        defer { try? FileManager.default.removeItem(at: directory) }
        let model = AppModel(identity: PlatformClientIdentity.make(clientIdentifier: "music-offline"), activeBackend: .plex)
        store.download([item()], appModel: model)
        #expect(store.transfers.isEmpty)
    }

    private func track(_ id: String,
                       album: String? = "album",
                       albumTitle: String? = "Album",
                       disc: Int? = 1,
                       number: Int? = 1,
                       title: String = "Track") -> MusicOfflineStore.Track {
        MusicOfflineStore.Track(id: id,
                                title: title,
                                artist: "Artist",
                                albumID: album,
                                albumTitle: albumTitle,
                                albumArtist: "Artist",
                                discNumber: disc,
                                trackNumber: number,
                                durationMs: 1_000,
                                fileName: "\(id).mp3",
                                coverFileName: nil,
                                byteCount: 10,
                                serverURL: "https://example.com")
    }

    @Test func tracksPlayInDiscThenTrackOrder() {
        let groups = MusicOfflineStore.groupIntoAlbums([
            track("c", disc: 2, number: 1),
            track("b", disc: 1, number: 2),
            track("a", disc: 1, number: 1),
        ])
        #expect(groups.count == 1)
        #expect(groups[0].tracks.map(\.id) == ["a", "b", "c"])
    }

    @Test func albumsSortByTitle() {
        let groups = MusicOfflineStore.groupIntoAlbums([
            track("1", album: "z", albumTitle: "Zebra"),
            track("2", album: "a", albumTitle: "apple"),
        ])
        #expect(groups.map(\.title) == ["apple", "Zebra"])
    }

    @Test func tracksWithoutAnAlbumStayVisibleAsTheirOwnGroup() {
        let groups = MusicOfflineStore.groupIntoAlbums([
            track("1", album: nil, albumTitle: nil, title: "One"),
            track("2", album: nil, albumTitle: nil, title: "Two"),
        ])
        #expect(groups.count == 2)
        #expect(Set(groups.map(\.title)) == ["One", "Two"])
    }

    @Test func indexRowsWithoutTheirFileAreDropped() throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }

        try Data([1]).write(to: directory.appending(path: "present.mp3"))
        let rows = [track("present"), track("missing")]
        try JSONEncoder().encode(rows).write(to: directory.appending(path: "index.json"))

        let store = MusicOfflineStore(directory: directory)
        #expect(store.isDownloaded("present"))
        #expect(!store.isDownloaded("missing"))
    }

    @Test func removingATrackDeletesItsFile() throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }

        let file = directory.appending(path: "present.mp3")
        try Data([1]).write(to: file)
        try JSONEncoder().encode([track("present")]).write(to: directory.appending(path: "index.json"))

        let store = MusicOfflineStore(directory: directory)
        store.remove(trackIDs: ["present"])
        #expect(!FileManager.default.fileExists(atPath: file.path))
        #expect(MusicOfflineStore(directory: directory).tracks.isEmpty)
    }

    @Test func downloadedItemsRebuildAsPlayableTracks() {
        let store = MusicOfflineStore(directory: FileManager.default.temporaryDirectory.appending(path: UUID().uuidString))
        let item = store.mediaItem(for: track("id", number: 7, title: "Song"))
        #expect(item.type == "track")
        #expect(item.ratingKey == "id")
        #expect(item.title == "Song")
        #expect(item.index == 7)
    }
}
#endif
