#if DEBUG
import Foundation
import os
import PMSKit

/// Opens an item in the real browse UI and reports what its season lists carry, so episode rows can
/// be checked against the signed-in Jellyfin server. Inert unless launched with
/// `--cinefin-open-item <itemId>`. Titles are not logged.
@MainActor
enum DebugCinefinBrowseProbe {
    private static let log = Logger(subsystem: "org.labstream.Labstream", category: "CinefinProbe")

    static func runIfRequested(appModel: AppModel) async {
        let arguments = ProcessInfo.processInfo.arguments
        guard let index = arguments.firstIndex(of: "--cinefin-open-item"),
              arguments.indices.contains(index + 1) else { return }
        let service = JellyfinBrowseService(appModel: appModel)
        do {
            let item = try await service.metadata(itemId: arguments[index + 1])
            log.notice("browse.open type=\(item.type, privacy: .public) summaryLength=\(item.summary?.count ?? 0, privacy: .public)")
            if item.kind == .show {
                for season in try await service.items(parentId: item.ratingKey) {
                    log.notice("browse.season id=\(season.ratingKey, privacy: .public) thumb=\(season.thumb != nil, privacy: .public)")
                    try await describeEpisodes(service.items(parentId: season.ratingKey))
                }
            } else if item.kind == .season {
                try await describeEpisodes(service.items(parentId: item.ratingKey))
            }
            SystemEntryRouter.shared.open(item: item, autoPlay: false)
        } catch {
            log.error("browse.fail error=\(DiagnosticRedactor.safeErrorSummary(error), privacy: .public)")
        }
    }

    private static func describeEpisodes(_ episodes: [MediaItem]) {
        for episode in episodes {
            log.notice("browse.episode id=\(episode.ratingKey, privacy: .public) summaryLength=\(episode.summary?.count ?? 0, privacy: .public) thumb=\(episode.thumb ?? "nil", privacy: .public) parentThumb=\(episode.parentThumb ?? "nil", privacy: .public)")
        }
    }
}
#endif
