#if !os(tvOS)
import Foundation
import Observation
import PMSKit
import os

/// Offline music for Jellyfin: track files on disk, plus a small JSON index of what they are.
///
/// Video downloads run through `DownloadManager`, whose background transfers, remux checkpoints,
/// and subtitle handling all exist for large video files. A track is a small static file, so music
/// keeps its own simple queue. Transfers run while the app is active; one interrupted by suspension
/// shows up as failed and can be retried.
@Observable
@MainActor
final class MusicOfflineStore {
    static let shared = MusicOfflineStore()

    struct Track: Codable, Identifiable, Equatable, Sendable {
        let id: String
        let title: String
        let artist: String?
        let albumID: String?
        let albumTitle: String?
        let albumArtist: String?
        let discNumber: Int?
        let trackNumber: Int?
        let durationMs: Int?
        let fileName: String
        let coverFileName: String?
        let byteCount: Int64
        let serverURL: String
    }

    enum Transfer: Equatable {
        case queued
        case downloading
        case failed(String)
    }

    /// An album's worth of downloaded tracks, in play order.
    struct Album: Identifiable {
        let id: String
        let title: String
        let artist: String?
        let coverURL: URL?
        let tracks: [Track]
    }

    private static let log = Logger(subsystem: "fun.meulab.cinefin", category: "MusicOffline")

    private(set) var tracks: [String: Track] = [:]
    private(set) var transfers: [String: Transfer] = [:]

    @ObservationIgnored private var queue: [MediaItem] = []
    @ObservationIgnored private var worker: Task<Void, Never>?
    @ObservationIgnored private let directory: URL
    @ObservationIgnored private let session: URLSession

    init(directory: URL? = nil, session: URLSession? = nil) {
        self.directory = directory ?? Self.defaultDirectory
        self.session = session ?? Self.makeSession()
        tracks = Self.loadIndex(from: indexURL)
        removeRowsWithMissingFiles()
        removeUnindexedAudio()
    }

    private static func makeSession() -> URLSession {
        let configuration = URLSessionConfiguration.default
        configuration.timeoutIntervalForRequest = 60
        // A large conversion can take the server a while to finish.
        configuration.timeoutIntervalForResource = 60 * 60
        return URLSession(configuration: configuration)
    }

    /// Offline music is Jellyfin-only. The other backends keep streaming.
    static func supportsDownloads(appModel: AppModel) -> Bool {
        appModel.activeBackend == .jellyfin && appModel.jellyfinAccessToken != nil
    }

    // MARK: - Reading

    func isDownloaded(_ trackID: String) -> Bool { tracks[trackID] != nil }

    var totalBytes: Int64 { tracks.values.reduce(0) { $0 + $1.byteCount } }

    var activeTransferCount: Int {
        transfers.values.filter { $0 == .queued || $0 == .downloading }.count
    }

    var failedTransferCount: Int {
        transfers.values.filter { if case .failed = $0 { true } else { false } }.count
    }

    var albums: [Album] {
        Self.groupIntoAlbums(Array(tracks.values)).map { group in
            Album(id: group.id,
                  title: group.title,
                  artist: group.artist,
                  coverURL: group.tracks.lazy.compactMap(\.coverFileName).first.map(fileURL(named:)),
                  tracks: group.tracks)
        }
    }

    /// The local copy to play instead of streaming, when this track has one from this server.
    func localFileURL(for track: MediaItem, appModel: AppModel) -> URL? {
        guard appModel.activeBackend == .jellyfin, let stored = tracks[track.ratingKey] else { return nil }
        // Without a connection the server is unknown, and the copy is all there is to play.
        if let server = appModel.jellyfinServerBaseURL?.absoluteString, server != stored.serverURL {
            return nil
        }
        let url = fileURL(named: stored.fileName)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    /// The downloaded cover of a track, for the places that have no server art path to load.
    func coverURL(forTrackID trackID: String) -> URL? {
        guard let name = tracks[trackID]?.coverFileName else { return nil }
        let url = fileURL(named: name)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    func mediaItem(for track: Track) -> MediaItem {
        MediaItem(ratingKey: track.id,
                  title: track.title,
                  type: "track",
                  duration: track.durationMs,
                  grandparentTitle: track.artist,
                  parentTitle: track.albumTitle,
                  parentRatingKey: track.albumID,
                  parentIndex: track.discNumber,
                  index: track.trackNumber)
    }

    // MARK: - Downloading

    func download(_ items: [MediaItem], appModel: AppModel) {
        guard Self.supportsDownloads(appModel: appModel) else { return }
        for item in items where item.type == "track" {
            let id = item.ratingKey
            guard tracks[id] == nil else { continue }
            if let transfer = transfers[id], transfer == .queued || transfer == .downloading { continue }
            transfers[id] = .queued
            queue.append(item)
        }
        startWorkerIfNeeded(appModel: appModel)
    }

    func retryFailed(items: [MediaItem], appModel: AppModel) {
        download(items.filter { if case .failed = transfers[$0.ratingKey] { true } else { false } },
                 appModel: appModel)
    }

    func clearFailedTransfers() {
        transfers = transfers.filter { if case .failed = $0.value { false } else { true } }
    }

    func cancelQueuedTransfers() {
        for item in queue { transfers[item.ratingKey] = nil }
        queue.removeAll()
    }

    func remove(trackIDs: [String]) {
        // A removed track that is still waiting to download must not come back.
        let removed = Set(trackIDs)
        for item in queue where removed.contains(item.ratingKey) { transfers[item.ratingKey] = nil }
        queue.removeAll { removed.contains($0.ratingKey) }
        for id in trackIDs {
            guard let track = tracks.removeValue(forKey: id) else { continue }
            try? FileManager.default.removeItem(at: fileURL(named: track.fileName))
        }
        removeUnusedCovers()
        saveIndex()
    }

    func removeAll() {
        // Stop what is queued or in flight first, or those tracks reappear after the wipe.
        cancelQueuedTransfers()
        worker?.cancel()
        worker = nil
        remove(trackIDs: Array(tracks.keys))
    }

    private func startWorkerIfNeeded(appModel: AppModel) {
        guard worker == nil, !queue.isEmpty else { return }
        worker = Task { [weak self] in
            await self?.drainQueue(appModel: appModel)
        }
    }

    private func drainQueue(appModel: AppModel) async {
        while !queue.isEmpty, !Task.isCancelled {
            let item = queue.removeFirst()
            transfers[item.ratingKey] = .downloading
            do {
                try await downloadTrack(item, appModel: appModel)
                transfers[item.ratingKey] = nil
            } catch _ where Task.isCancelled {
                // Cancelled by "remove all": not a failure, and a newer worker may own the queue.
                transfers[item.ratingKey] = nil
                return
            } catch {
                Self.log.error("Track download failed: \(error.localizedDescription, privacy: .public)")
                transfers[item.ratingKey] = .failed(friendlyMessage(error))
            }
        }
        if !Task.isCancelled { worker = nil }
    }

    private func downloadTrack(_ item: MediaItem, appModel: AppModel) async throws {
        guard let server = appModel.jellyfinServerBaseURL,
              let token = appModel.jellyfinAccessToken else {
            throw MusicStreamResolver.ResolveError.notConnected
        }
        let identity = appModel.identity.jellyfin
        let plan = JellyfinOfflineAudioPlan(container: item.media?.first?.container)
        let url = try JellyfinLibrary.offlineAudioURL(server: server, itemId: item.ratingKey, plan: plan)
        var request = JellyfinLibrary.authenticatedRequest(url: url, token: token, identity: identity)
        request.setValue("*/*", forHTTPHeaderField: "Accept")

        let (temporary, response) = try await session.download(for: request)
        defer { try? FileManager.default.removeItem(at: temporary) }
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        let attributes = try FileManager.default.attributesOfItem(atPath: temporary.path)
        let byteCount = (attributes[.size] as? NSNumber)?.int64Value ?? 0
        guard byteCount > 0 else { throw URLError(.zeroByteResource) }

        try ensureDirectory()
        let fileName = "\(UUID().uuidString).\(plan.fileExtension)"
        try FileManager.default.moveItem(at: temporary, to: fileURL(named: fileName))
        // From here the file is ours: if the download was cancelled, do not leave it behind.
        if Task.isCancelled {
            try? FileManager.default.removeItem(at: fileURL(named: fileName))
            throw CancellationError()
        }

        let coverFileName = await coverFile(for: item, server: server, token: token, identity: identity)
        tracks[item.ratingKey] = Track(id: item.ratingKey,
                                       title: item.title,
                                       artist: item.grandparentTitle,
                                       albumID: item.parentRatingKey,
                                       albumTitle: item.parentTitle,
                                       albumArtist: item.grandparentTitle,
                                       discNumber: item.parentIndex,
                                       trackNumber: item.index,
                                       durationMs: item.duration,
                                       fileName: fileName,
                                       coverFileName: coverFileName,
                                       byteCount: byteCount,
                                       serverURL: server.absoluteString)
        if Task.isCancelled {
            tracks[item.ratingKey] = nil
            try? FileManager.default.removeItem(at: fileURL(named: fileName))
            throw CancellationError()
        }
        saveIndex()
        // Lyrics have to be on disk before the connection goes away. Best effort, like the cover.
        _ = await MusicLyricsStore.shared.lyrics(for: item, appModel: appModel)
    }

    /// Covers are shared across an album's tracks. A missing cover never fails the download.
    private func coverFile(for item: MediaItem,
                           server: URL,
                           token: String,
                           identity: JellyfinClientIdentity) async -> String? {
        let imageItemID = item.parentRatingKey ?? item.ratingKey
        if let albumID = item.parentRatingKey,
           let existing = tracks.values.first(where: { $0.albumID == albumID && $0.coverFileName != nil }) {
            return existing.coverFileName
        }
        do {
            let url = try JellyfinLibrary.imageURL(server: server,
                                                   itemId: imageItemID,
                                                   imageType: .primary,
                                                   tag: nil,
                                                   width: 600,
                                                   height: 600)
            var request = JellyfinLibrary.authenticatedRequest(url: url, token: token, identity: identity)
            request.setValue("image/*", forHTTPHeaderField: "Accept")
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode), !data.isEmpty else {
                return nil
            }
            let fileName = "cover-\(UUID().uuidString).jpg"
            try data.write(to: fileURL(named: fileName), options: .atomic)
            return fileName
        } catch {
            return nil
        }
    }

    // MARK: - Grouping

    struct AlbumGroup: Equatable {
        let id: String
        let title: String
        let artist: String?
        let tracks: [Track]
    }

    /// Albums sorted by title, tracks by disc then track number. A track without an album is its
    /// own group, so nothing downloaded can go missing from the list.
    nonisolated static func groupIntoAlbums(_ tracks: [Track]) -> [AlbumGroup] {
        Dictionary(grouping: tracks) { $0.albumID ?? "track-\($0.id)" }
            .map { key, members in
                let ordered = members.sorted { lhs, rhs in
                    if (lhs.discNumber ?? 1) != (rhs.discNumber ?? 1) {
                        return (lhs.discNumber ?? 1) < (rhs.discNumber ?? 1)
                    }
                    if (lhs.trackNumber ?? .max) != (rhs.trackNumber ?? .max) {
                        return (lhs.trackNumber ?? .max) < (rhs.trackNumber ?? .max)
                    }
                    return lhs.title < rhs.title
                }
                return AlbumGroup(id: key,
                                  title: ordered.first?.albumTitle ?? ordered.first?.title ?? "",
                                  artist: ordered.first?.albumArtist,
                                  tracks: ordered)
            }
            .sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
    }

    // MARK: - Files

    private static var defaultDirectory: URL {
        URL.applicationSupportDirectory.appending(path: "MusicOffline", directoryHint: .isDirectory)
    }

    private var indexURL: URL { directory.appending(path: "index.json") }

    private func fileURL(named name: String) -> URL { directory.appending(path: name) }

    private func ensureDirectory() throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        // Music can be downloaded again, so it stays out of device backups.
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var excluded = directory
        try? excluded.setResourceValues(values)
    }

    private static func loadIndex(from url: URL) -> [String: Track] {
        guard let data = try? Data(contentsOf: url),
              let rows = try? JSONDecoder().decode([Track].self, from: data) else { return [:] }
        return Dictionary(rows.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
    }

    private func saveIndex() {
        do {
            try ensureDirectory()
            let data = try JSONEncoder().encode(Array(tracks.values))
            try data.write(to: indexURL, options: .atomic)
        } catch {
            Self.log.error("Music index not saved: \(error.localizedDescription, privacy: .public)")
        }
    }

    private func removeRowsWithMissingFiles() {
        let missing = tracks.values.filter {
            !FileManager.default.fileExists(atPath: fileURL(named: $0.fileName).path)
        }
        guard !missing.isEmpty else { return }
        for track in missing { tracks[track.id] = nil }
        saveIndex()
    }

    /// A download that was cut off after its file landed but before the index was saved
    /// leaves audio nothing points to. Nothing is downloading while the store is created.
    private func removeUnindexedAudio() {
        let indexed = Set(tracks.values.map(\.fileName))
        let files = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        for file in files where !file.hasPrefix("cover-") && file != indexURL.lastPathComponent
            && !file.hasPrefix(".") && !indexed.contains(file) {
            try? FileManager.default.removeItem(at: fileURL(named: file))
        }
    }

    private func removeUnusedCovers() {
        let inUse = Set(tracks.values.compactMap(\.coverFileName))
        let files = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        for file in files where file.hasPrefix("cover-") && !inUse.contains(file) {
            try? FileManager.default.removeItem(at: fileURL(named: file))
        }
    }
}
#endif
