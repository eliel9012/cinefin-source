import CryptoKit
import Foundation
import PMSKit

/// Finds a track's lyrics on the signed-in server and in LRCLIB, and keeps what it finds on disk so
/// it can still be shown offline. A miss is not remembered: it may only mean there was no network.
@MainActor
final class MusicLyricsStore {
    static let shared = MusicLyricsStore()

    private var loaded: [String: LyricsDocument] = [:]
    private let session: URLSession

    private init(session: URLSession = .shared) {
        self.session = session
    }

    func lyrics(for track: MediaItem, appModel: AppModel) async -> LyricsDocument? {
        let key = Self.cacheKey(backend: appModel.activeBackend,
                                serverKey: appModel.activeStableServerUserKey,
                                ratingKey: track.ratingKey)
        if let document = loaded[key] { return document }
        if let document = readDisk(key: key) {
            loaded[key] = document
            return document
        }
        let server = await serverLyrics(for: track, appModel: appModel)
        let online = server?.isSynced == true ? nil : await onlineLyrics(for: track)
        guard let document = LyricsDocument.preferred(server: server, online: online) else { return nil }
        // A cancelled lookup (the listener skipped the track) may have missed the better
        // result; show what was found but do not keep it, so the next visit looks again.
        guard !Task.isCancelled else { return document }
        loaded[key] = document
        writeDisk(document, key: key)
        return document
    }

    /// Jellyfin item ids are unique across servers, and its lyrics must stay readable with no
    /// connection, so its key is the id alone. The other backends number items per server, so
    /// their key also carries which server the item belongs to.
    static func cacheKey(backend: MediaBackendKind, serverKey: String?, ratingKey: String) -> String {
        guard backend != .jellyfin, let serverKey, !serverKey.isEmpty else {
            return "\(backend.rawValue)-\(ratingKey)"
        }
        let digest = SHA256.hash(data: Data(serverKey.utf8)).prefix(6)
        let server = digest.map { String(format: "%02x", $0) }.joined()
        return "\(backend.rawValue)-\(server)-\(ratingKey)"
    }

    private func serverLyrics(for track: MediaItem, appModel: AppModel) async -> LyricsDocument? {
        guard appModel.activeBackend == .jellyfin,
              let server = appModel.jellyfinServerBaseURL,
              let token = appModel.jellyfinAccessToken,
              let request = try? JellyfinLibrary.lyricsRequest(server: server,
                                                               itemId: track.ratingKey,
                                                               token: token,
                                                               identity: appModel.identity.jellyfin),
              let (data, response) = try? await session.data(for: request),
              (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return try? JellyfinLyrics.document(from: data)
    }

    private func onlineLyrics(for track: MediaItem) async -> LyricsDocument? {
        guard UserDefaults.standard.object(forKey: PlaybackPreferences.Keys.onlineLyricsEnabled) as? Bool ?? false,
              !track.title.isEmpty else { return nil }
        let duration = track.duration.map { Double($0) / 1000 }
        let artist = LRCLib.usableArtist(track.grandparentTitle)
        guard let url = LRCLib.searchURL(track: track.title, artist: artist) else { return nil }
        var request = URLRequest(url: url)
        request.setValue("Cinelume (https://github.com/eliel9012/cinefin)", forHTTPHeaderField: "User-Agent")
        guard let (data, response) = try? await session.data(for: request),
              (response as? HTTPURLResponse)?.statusCode == 200,
              let records = try? JSONDecoder().decode([LRCLib.Record].self, from: data),
              let record = LRCLib.bestMatch(in: records, duration: duration) else { return nil }
        return LRCLib.document(from: record)
    }

    private var directory: URL {
        URL.applicationSupportDirectory.appending(path: "MusicLyrics", directoryHint: .isDirectory)
    }

    private func fileURL(key: String) -> URL {
        let safeKey = key.filter { $0.isLetter || $0.isNumber || $0 == "-" }
        return directory.appending(path: "\(safeKey).json")
    }

    private func readDisk(key: String) -> LyricsDocument? {
        guard let data = try? Data(contentsOf: fileURL(key: key)) else { return nil }
        return try? JSONDecoder().decode(LyricsDocument.self, from: data)
    }

    private func writeDisk(_ document: LyricsDocument, key: String) {
        guard let data = try? JSONEncoder().encode(document) else { return }
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try? data.write(to: fileURL(key: key), options: .atomic)
    }
}
