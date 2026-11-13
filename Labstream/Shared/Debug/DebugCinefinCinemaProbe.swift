#if DEBUG
import Foundation
import os
import PMSKit

/// Drives the real browse-to-Cinema path against the signed-in Jellyfin server: opens an item with
/// autoplay through `SystemEntryRouter`, then the player chrome enters and leaves the room by itself.
/// Inert unless launched with `--cinefin-probe-cinema <itemId>`.
@MainActor
enum DebugCinefinCinemaProbe {
    static let log = Logger(subsystem: "org.labstream.Labstream", category: "CinefinProbe")
    static var didEnter = false
    static var didExit = false

    static var itemID: String? {
        let arguments = ProcessInfo.processInfo.arguments
        guard let index = arguments.firstIndex(of: "--cinefin-probe-cinema"),
              arguments.indices.contains(index + 1) else { return nil }
        return arguments[index + 1]
    }

    static func runIfRequested(appModel: AppModel) async {
        guard let itemID else { return }
        do {
            let item = try await JellyfinBrowseService(appModel: appModel).metadata(itemId: itemID)
            log.notice("cinema.open type=\(item.type, privacy: .public)")
            SystemEntryRouter.shared.open(item: item, autoPlay: true)
        } catch {
            log.error("cinema.fail error=\(DiagnosticRedactor.safeErrorSummary(error), privacy: .public)")
        }
    }
}
#endif
