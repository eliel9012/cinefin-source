import PMSKit
import SwiftUI

/// Now Playing's lyrics: a card matching Up Next. Synced lines follow the clock and seek on tap.
struct MusicLyricsCard: View {
    /// Overall height, so swapping with the artwork doesn't move the controls below.
    let height: CGFloat

    @Environment(MusicPlayerController.self) private var player

    private enum LoadState: Equatable {
        case loading
        case missing
        case loaded(LyricsDocument)
    }

    @State private var loadState: LoadState = .loading

    var body: some View {
        VStack(alignment: .leading, spacing: DS.Space.md) {
            // Centered: on visionOS the panel's close and stop buttons sit in the top corners.
            HStack(alignment: .firstTextBaseline, spacing: DS.Space.sm) {
                Text("Lyrics")
                    .font(.title3.bold())
                if case .loaded(let document) = loadState, !document.isInstrumental {
                    Text(document.source == .server ? "From your server" : "From LRCLIB")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            .frame(maxWidth: .infinity)
            content
                .background(.regularMaterial,
                            in: RoundedRectangle(cornerRadius: DS.Radius.card, style: .continuous))
        }
        .frame(maxWidth: 520)
        .frame(height: height, alignment: .top)
        .task(id: player.current?.ratingKey) {
            loadState = .loading
            guard let track = player.current else { return }
            let document = await player.lyrics(for: track)
            guard !Task.isCancelled else { return }
            loadState = document.map(LoadState.loaded) ?? .missing
        }
    }

    @ViewBuilder
    private var content: some View {
        switch loadState {
        case .loading:
            ProgressView()
                .frame(maxWidth: .infinity)
                .padding(DS.Space.lg)
        case .missing:
            message("No lyrics found for this track.")
        case .loaded(let document) where document.isInstrumental:
            message("Instrumental")
        case .loaded(let document) where document.isSynced:
            SyncedLyricsLines(document: document)
                .frame(maxHeight: .infinity)
        case .loaded(let document):
            ScrollView {
                VStack(alignment: .leading, spacing: DS.Space.sm) {
                    ForEach(Array(document.lines.enumerated()), id: \.offset) { _, line in
                        Text(line.text.isEmpty ? " " : line.text)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(DS.Space.lg)
            }
            .frame(maxHeight: .infinity)
        }
    }

    private func message(_ text: LocalizedStringKey) -> some View {
        Text(text)
            .foregroundStyle(.secondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(DS.Space.lg)
    }
}

/// Split out so the playback clock only re-renders the lines, not the whole Now Playing screen.
private struct SyncedLyricsLines: View {
    let document: LyricsDocument

    @Environment(MusicPlayerController.self) private var player

    private var activeIndex: Int? { document.activeLineIndex(at: player.elapsedSeconds) }

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: DS.Space.xs) {
                    ForEach(Array(document.lines.enumerated()), id: \.offset) { index, line in
                        Button {
                            if let start = line.start { player.seek(to: start) }
                        } label: {
                            Text(line.text.isEmpty ? "♪" : line.text)
                                .font(index == activeIndex ? .title3.bold() : .title3)
                                .foregroundStyle(index == activeIndex ? .primary : .secondary)
                                .multilineTextAlignment(.leading)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.vertical, DS.Space.xs)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .id(index)
                    }
                }
                .padding(DS.Space.lg)
            }
            .onChange(of: activeIndex, initial: true) { _, index in
                guard let index else { return }
                withAnimation(.easeInOut(duration: 0.4)) {
                    proxy.scrollTo(index, anchor: .center)
                }
            }
        }
    }
}
