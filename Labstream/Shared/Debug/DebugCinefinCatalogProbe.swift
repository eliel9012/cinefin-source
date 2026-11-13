#if DEBUG
import Foundation
import os
import PMSKit

/// Lists what the signed-in Jellyfin server offers, so the playback, download and music probes can
/// be pointed at exact items. Inert unless launched with `--cinefin-probe-catalog`. Titles are
/// logged publicly, so keep the output private.
@MainActor
enum DebugCinefinCatalogProbe {
    private static let log = Logger(subsystem: "org.labstream.Labstream", category: "CinefinProbe")

    static func runIfRequested(appModel: AppModel) async {
        guard ProcessInfo.processInfo.arguments.contains("--cinefin-probe-catalog") else { return }
        guard appModel.activeBackend == .jellyfin, appModel.isBrowseReady else {
            log.error("catalog.fail reason=not_ready")
            return
        }
        let service = JellyfinBrowseService(appModel: appModel)
        do {
            for view in try await service.userViews() {
                log.notice("catalog.view name=\(view.name, privacy: .public) type=\(view.collectionType ?? "?", privacy: .public)")
            }
            let series = try await service.items(parentId: nil, recursive: true, limit: 8,
                                                 includeItemTypes: "Series")
            for show in series {
                log.notice("catalog.series id=\(show.ratingKey, privacy: .public) title=\(show.title, privacy: .public)")
                let episodes = try await service.items(parentId: show.ratingKey, recursive: true, limit: 2,
                                                       includeItemTypes: "Episode")
                episodes.forEach { describe($0, kind: "episode") }
            }
            let movies = try await service.items(parentId: nil, recursive: true, limit: 5,
                                                 includeItemTypes: "Movie")
            movies.forEach { describe($0, kind: "movie") }
            let tracks = try await service.items(parentId: nil, recursive: true, limit: 8,
                                                 includeItemTypes: "Audio")
            tracks.forEach { describe($0, kind: "audio") }
            log.notice("catalog.done series=\(series.count, privacy: .public) movies=\(movies.count, privacy: .public) audio=\(tracks.count, privacy: .public)")
        } catch {
            log.error("catalog.fail error=\(DiagnosticRedactor.safeErrorSummary(error), privacy: .public)")
        }
    }

    private static func describe(_ item: MediaItem, kind: String) {
        let media = item.media?.first
        log.notice("catalog.\(kind, privacy: .public) id=\(item.ratingKey, privacy: .public) title=\(item.title, privacy: .public) container=\(media?.container ?? "?", privacy: .public) video=\(media?.videoCodec ?? "?", privacy: .public) audio=\(media?.audioCodec ?? "?", privacy: .public) height=\(media?.height ?? 0, privacy: .public) durationMs=\(item.duration ?? 0, privacy: .public)")
    }
}
#endif
