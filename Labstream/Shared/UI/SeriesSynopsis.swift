import SwiftUI
import PMSKit

extension AppModel {
    /// The server's synopsis for one item, used when a season or episode has none of its own.
    /// Best effort: a failed read leaves the page as it was. Plex items already carry theirs.
    func synopsis(itemID: String) async -> String? {
        let summary: String?
        switch activeBackend {
        case .plex:
            return nil
        case .jellyfin:
            summary = try? await JellyfinBrowseService(appModel: self).metadata(itemId: itemID).summary
        case .emby:
            summary = try? await EmbyBrowseService(appModel: self).metadata(itemId: itemID).summary
        }
        return summary?.isEmpty == false ? summary : nil
    }
}

/// Series-level synopsis, labeled so it never reads as the text of the season or episode on screen.
struct SeriesSynopsisBlock: View {
    let text: String

    var body: some View {
        VStack(alignment: .leading, spacing: DS.Space.xs) {
            Text("About the Series")
                .font(.headline)
            Text(text)
                .font(.body)
                .foregroundStyle(.primary.opacity(0.9))
                .lineSpacing(4)
                .multilineTextAlignment(.leading)
        }
    }
}
