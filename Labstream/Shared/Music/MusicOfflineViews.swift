#if !os(tvOS)
import PMSKit
import SwiftUI

/// Album and playlist action: downloads every track, then offers removal once they're all here.
struct MusicOfflineDownloadButton: View {
    let tracks: [MediaItem]
    let player: MusicPlayerController
    /// Glyph-only presentation for the compact header icon row (`MusicHeaderActions`).
    var iconOnly: Bool = false

    private var store: MusicOfflineStore { .shared }
    private var trackIDs: [String] { tracks.map(\.ratingKey) }
    private var isComplete: Bool { !tracks.isEmpty && trackIDs.allSatisfy(store.isDownloaded) }
    private var isTransferring: Bool {
        trackIDs.contains { id in
            store.transfers[id] == .queued || store.transfers[id] == .downloading
        }
    }
    private var downloadedCount: Int { trackIDs.filter(store.isDownloaded).count }

    var body: some View {
        if iconOnly {
            iconBody
        } else {
            labelledBody
        }
    }

    @ViewBuilder
    private var labelledBody: some View {
        if isComplete {
            Button(role: .destructive) {
                store.remove(trackIDs: trackIDs)
            } label: {
                Label("Remove Download", systemImage: "checkmark.circle.fill")
                    .font(.title3)
                    .lineLimit(1)
                    .fixedSize()
            }
            .labstreamGlassButtonStyle()
        } else if isTransferring {
            Label("\(downloadedCount) of \(tracks.count)", systemImage: "arrow.down.circle.dotted")
                .font(.title3.monospacedDigit())
                .foregroundStyle(.secondary)
                .lineLimit(1)
                .fixedSize()
                .accessibilityLabel("Downloading, \(downloadedCount) of \(tracks.count) tracks")
        } else if player.canDownloadForOffline {
            Button {
                player.downloadForOffline(tracks)
            } label: {
                Label("Download", systemImage: "arrow.down.circle")
                    .font(.title3)
                    .lineLimit(1)
                    .fixedSize()
            }
            .labstreamGlassButtonStyle()
        }
    }

    @ViewBuilder
    private var iconBody: some View {
        if isComplete {
            Button(role: .destructive) {
                store.remove(trackIDs: trackIDs)
            } label: {
                Image(systemName: "arrow.down.circle.fill")
                    .font(.title)
                    .foregroundStyle(DS.Brand.amber)
                    .frame(width: 44, height: 44)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Remove Download"))
        } else if isTransferring {
            ZStack {
                ProgressView(value: Double(downloadedCount), total: Double(max(tracks.count, 1)))
                    .progressViewStyle(.circular)
                Image(systemName: "arrow.down")
                    .font(.caption.weight(.bold))
            }
            .frame(width: 44, height: 44)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Downloading, \(downloadedCount) of \(tracks.count) tracks")
        } else if player.canDownloadForOffline {
            Button {
                player.downloadForOffline(tracks)
            } label: {
                Image(systemName: "arrow.down.circle")
                    .font(.title)
                    .foregroundStyle(.secondary)
                    .frame(width: 44, height: 44)
                    .contentShape(Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("Download"))
        }
    }
}

/// Small per-track status beside the duration in a track list.
struct MusicOfflineStatusIcon: View {
    let trackID: String

    var body: some View {
        let store = MusicOfflineStore.shared
        if store.isDownloaded(trackID) {
            Image(systemName: "arrow.down.circle.fill")
                .foregroundStyle(.secondary)
                .accessibilityLabel("Downloaded")
        } else {
            switch store.transfers[trackID] {
            case .queued, .downloading:
                ProgressView()
                    .controlSize(.small)
                    .accessibilityLabel("Downloading")
            case .failed(let message):
                Image(systemName: "exclamationmark.circle")
                    .foregroundStyle(.red)
                    .accessibilityLabel("Download failed: \(message)")
            case nil:
                EmptyView()
            }
        }
    }
}

/// Entry to downloaded music from the Offline tab, shown once there's something to open.
struct MusicOfflineLibraryLink: View {
    var body: some View {
        let store = MusicOfflineStore.shared
        if !store.tracks.isEmpty || !store.transfers.isEmpty {
            NavigationLink {
                MusicOfflineLibraryView()
            } label: {
                HStack(spacing: DS.Space.md) {
                    Image(systemName: "music.note.list")
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Downloaded Music")
                            .font(.headline)
                        Text(summary(store))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: DS.Space.md)
                    Image(systemName: "chevron.forward")
                        .foregroundStyle(.tertiary)
                }
                .padding(DS.Space.lg)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            #if !os(macOS)
            .hoverEffect(.highlight)
            #endif
            .padding(.horizontal, DS.Space.lg)
            .padding(.top, DS.Space.sm)
        }
    }

    private func summary(_ store: MusicOfflineStore) -> String {
        let size = ByteCountFormatter.string(fromByteCount: store.totalBytes, countStyle: .file)
        let active = store.activeTransferCount
        let count = store.tracks.count
        let tracks = count == 1 ? String(localized: "1 track · \(size)") : String(localized: "\(count) tracks · \(size)")
        return active > 0 ? String(localized: "\(tracks) · \(active) downloading") : tracks
    }
}

/// Everything downloaded, by album. It works with no connection at all.
struct MusicOfflineLibraryView: View {
    @Environment(MusicPlayerController.self) private var player
    @State private var isConfirmingRemoveAll = false

    private var store: MusicOfflineStore { .shared }

    var body: some View {
        List {
            if store.activeTransferCount > 0 || store.failedTransferCount > 0 {
                SwiftUI.Section {
                    transferStatus
                }
            }
            ForEach(store.albums) { album in
                SwiftUI.Section {
                    ForEach(album.tracks) { track in
                        trackRow(track, in: album)
                    }
                    .onDelete { offsets in
                        store.remove(trackIDs: offsets.map { album.tracks[$0].id })
                    }
                } header: {
                    albumHeader(album)
                }
            }
        }
        .overlay {
            if store.tracks.isEmpty, store.activeTransferCount == 0 {
                ContentUnavailableView("No Downloaded Music",
                                       systemImage: "music.note",
                                       description: Text("Download an album, playlist, or track to listen offline."))
            }
        }
        .navigationTitle("Downloaded Music")
        .toolbar {
            if !store.tracks.isEmpty {
                ToolbarItem(placement: .primaryAction) {
                    Button("Remove All", systemImage: "trash", role: .destructive) {
                        isConfirmingRemoveAll = true
                    }
                }
            }
        }
        .confirmationDialog("Remove all downloaded music?",
                            isPresented: $isConfirmingRemoveAll,
                            titleVisibility: .visible) {
            Button("Remove All", role: .destructive) { store.removeAll() }
        } message: {
            Text("This frees \(ByteCountFormatter.string(fromByteCount: store.totalBytes, countStyle: .file)). You can download the music again later.")
        }
    }

    @ViewBuilder
    private var transferStatus: some View {
        if store.activeTransferCount > 0 {
            HStack(spacing: DS.Space.md) {
                ProgressView().controlSize(.small)
                Text("Downloading ^[\(store.activeTransferCount) track](inflect: true). Keep the app open until this finishes.")
                    .font(.callout)
                Spacer(minLength: DS.Space.md)
                Button("Cancel") { store.cancelQueuedTransfers() }
            }
        }
        if store.failedTransferCount > 0 {
            HStack(spacing: DS.Space.md) {
                Image(systemName: "exclamationmark.triangle").foregroundStyle(.red)
                Text("\(store.failedTransferCount) couldn’t download. Download them again from the album or playlist.")
                    .font(.callout)
                Spacer(minLength: DS.Space.md)
                Button("Dismiss") { store.clearFailedTransfers() }
            }
        }
    }

    private func albumHeader(_ album: MusicOfflineStore.Album) -> some View {
        HStack(spacing: DS.Space.md) {
            MusicOfflineCover(url: album.coverURL)
            VStack(alignment: .leading, spacing: 2) {
                Text(album.title)
                    .font(.headline)
                    .foregroundStyle(.primary)
                if let artist = album.artist, !artist.isEmpty {
                    Text(artist)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            }
            Spacer(minLength: DS.Space.md)
            Button("Play Album", systemImage: "play.fill") {
                play(album, startingAt: 0)
            }
            .labelStyle(.iconOnly)
        }
        .textCase(nil)
    }

    private func trackRow(_ track: MusicOfflineStore.Track, in album: MusicOfflineStore.Album) -> some View {
        Button {
            play(album, startingAt: album.tracks.firstIndex(of: track) ?? 0)
        } label: {
            HStack(spacing: DS.Space.lg) {
                Text(track.trackNumber.map(String.init) ?? "–")
                    .font(.subheadline.monospacedDigit())
                    .foregroundStyle(.secondary)
                    .frame(width: DS.Space.xxl, alignment: .trailing)
                Text(track.title)
                    .lineLimit(1)
                Spacer(minLength: DS.Space.md)
                if let duration = track.durationMs {
                    Text(formatTrackDuration(milliseconds: duration))
                        .font(.subheadline.monospacedDigit())
                        .foregroundStyle(.secondary)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func play(_ album: MusicOfflineStore.Album, startingAt index: Int) {
        player.play(tracks: album.tracks.map(store.mediaItem(for:)), startingAt: index)
    }
}

struct MusicOfflineCover: View {
    let url: URL?
    var side: CGFloat = 56
    var cornerRadius: CGFloat = DS.Radius.chip
    @State private var image: Image?

    var body: some View {
        Group {
            if let image {
                image.resizable().scaledToFill()
            } else {
                Image(systemName: "music.note")
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(.quaternary)
            }
        }
        .frame(width: side, height: side)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .accessibilityHidden(true)
        .task(id: url) {
            guard let url else { return }
            let data = await Task.detached(priority: .utility) { try? Data(contentsOf: url) }.value
            #if os(macOS)
            if let data, let decoded = NSImage(data: data) { image = Image(nsImage: decoded) }
            #else
            if let data, let decoded = UIImage(data: data) { image = Image(uiImage: decoded) }
            #endif
        }
    }
}
#endif
