#if DEBUG && !os(tvOS)
import AVFoundation
import Foundation
@preconcurrency import MediaToolbox
import os
import PMSKit

/// Exercises the music player against the signed-in Jellyfin server: streams each track, measures
/// the decoded audio, seeks, skips, then downloads the first track's whole album and plays it from
/// disk. Inert unless launched with `--cinefin-probe-music <id,id,...>`. The offline copies are
/// removed afterwards unless `--cinefin-keep-music` is passed. Titles are not logged.
@MainActor
enum DebugCinefinMusicProbe {
    private static let log = Logger(subsystem: "org.labstream.Labstream", category: "CinefinProbe")
    private static let meter = DebugAudioLevelMeter()

    /// `--cinefin-open-music <itemId|first-artist|first-album>` opens the real detail screen.
    static func requestedItem(appModel: AppModel, libraryID: String) async -> MediaItem? {
        let arguments = ProcessInfo.processInfo.arguments
        guard let index = arguments.firstIndex(of: "--cinefin-open-music"),
              arguments.indices.contains(index + 1) else { return nil }
        let provider = appModel.musicProvider
        let item: MediaItem?
        switch arguments[index + 1] {
        case "first-artist":
            item = try? await provider.artists(libraryID: libraryID, sort: .name, start: 0, size: 1).items.first
        case "first-album":
            item = try? await provider.albums(libraryID: libraryID, sort: .recentlyAdded, start: 0, size: 1).items.first
        case let id:
            item = try? await JellyfinBrowseService(appModel: appModel).metadata(itemId: id)
        }
        log.notice("music.open kind=\(item?.type ?? "none", privacy: .public) id=\(item?.ratingKey ?? "none", privacy: .public)")
        return item
    }

    static func runIfRequested(appModel: AppModel, player: MusicPlayerController) async {
        let arguments = ProcessInfo.processInfo.arguments
        if let index = arguments.firstIndex(of: "--cinefin-probe-lyrics"), arguments.indices.contains(index + 1) {
            await probeLyrics(ids: arguments[index + 1].split(separator: ",").map(String.init),
                              appModel: appModel, player: player)
            return
        }
        guard let index = arguments.firstIndex(of: "--cinefin-probe-music"),
              arguments.indices.contains(index + 1) else { return }
        let ids = arguments[index + 1].split(separator: ",").map(String.init)
        do {
            let service = JellyfinBrowseService(appModel: appModel)
            var tracks: [MediaItem] = []
            for id in ids { tracks.append(try await service.metadata(itemId: id)) }

            for position in tracks.indices {
                player.play(tracks: tracks, startingAt: position)
                await measure(player, label: "stream-\(position)", seconds: 8)
                player.seek(to: 60)
                await sample(player, label: "seek-\(position)", seconds: 5)
            }
            player.play(tracks: tracks, startingAt: 0)
            await sample(player, label: "before-next", seconds: 3)
            player.next()
            await sample(player, label: "after-next", seconds: 5)
            player.togglePlayPause()
            await sample(player, label: "paused", seconds: 2)
            player.stop()

            guard let first = tracks.first else { return }
            log.notice("music.ids album=\(first.parentRatingKey ?? "nil", privacy: .public) artist=\(first.grandparentRatingKey ?? "nil", privacy: .public)")
            let albumFlag = arguments.firstIndex(of: "--cinefin-probe-album").map { arguments[$0 + 1] }
            guard let albumID = albumFlag ?? first.parentRatingKey else { return }
            let album = try await appModel.musicProvider.albumTracks(album: service.metadata(itemId: albumID))
            log.notice("music.album tracks=\(album.count, privacy: .public)")

            let store = MusicOfflineStore.shared
            store.remove(trackIDs: album.map(\.ratingKey))
            player.downloadForOffline(album)
            for _ in 0..<1200 where !album.allSatisfy({ store.isDownloaded($0.ratingKey) }) {
                try await Task.sleep(for: .milliseconds(500))
            }
            let files = album.compactMap { store.localFileURL(for: $0, appModel: appModel) }
            let bytes = files.reduce(0) { total, url in
                total + ((try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? Int) ?? 0)
            }
            log.notice("music.offline downloaded=\(album.filter { store.isDownloaded($0.ratingKey) }.count, privacy: .public)/\(album.count, privacy: .public) local=\(files.count, privacy: .public) bytes=\(bytes, privacy: .public)")
            if let track = album.first {
                player.play(tracks: album, startingAt: 0)
                await measure(player, label: "offline-\(track.ratingKey.prefix(6))", seconds: 8)
                player.stop()
            }
            if !arguments.contains("--cinefin-keep-music") { store.remove(trackIDs: album.map(\.ratingKey)) }
            log.notice("music.done")
        } catch {
            log.error("music.fail error=\(DiagnosticRedactor.safeErrorSummary(error), privacy: .public)")
        }
    }

    /// Reports what each track resolves to, then leaves the first one playing for the Now Playing screen.
    private static func probeLyrics(ids: [String], appModel: AppModel, player: MusicPlayerController) async {
        let service = JellyfinBrowseService(appModel: appModel)
        var tracks: [MediaItem] = []
        for id in ids {
            guard let item = try? await service.metadata(itemId: id) else { continue }
            let expanded = item.kind == .album ? (try? await appModel.musicProvider.albumTracks(album: item)) ?? [] : [item]
            tracks += expanded
            for track in expanded {
                let document = await player.lyrics(for: track)
                log.notice("lyrics.result id=\(track.ratingKey.prefix(6), privacy: .public) found=\(document != nil, privacy: .public) source=\(document?.source.rawValue ?? "none", privacy: .public) synced=\(document?.isSynced ?? false, privacy: .public) lines=\(document?.lines.count ?? 0, privacy: .public)")
            }
        }
        guard !tracks.isEmpty else { return }
        player.play(tracks: tracks, startingAt: 0)
        log.notice("lyrics.done")
    }

    /// Taps the current item, plays for `seconds`, and logs whether decoded PCM actually carried signal.
    private static func measure(_ controller: MusicPlayerController, label: String, seconds: Int) async {
        let item = await readyItem(controller)
        if let item {
            await describe(item, player: controller.debugPlayer, label: label)
            await meter.attach(to: item)
        }
        meter.reset()
        await sample(controller, label: label, seconds: seconds)
        let level = meter.snapshot()
        log.notice("music.level label=\(label, privacy: .public) frames=\(level.frames, privacy: .public) peak=\(level.peak, privacy: .public) rms=\(level.rms, privacy: .public)")
        if let event = item?.accessLog()?.events.last {
            log.notice("music.network label=\(label, privacy: .public) bytes=\(event.numberOfBytesTransferred, privacy: .public) stalls=\(event.numberOfStalls, privacy: .public)")
        }
    }

    private static func readyItem(_ controller: MusicPlayerController) async -> AVPlayerItem? {
        for _ in 0..<60 {
            if let item = controller.debugPlayer.currentItem, item.status == .readyToPlay { return item }
            try? await Task.sleep(for: .milliseconds(250))
        }
        return controller.debugPlayer.currentItem
    }

    private static func describe(_ item: AVPlayerItem, player: AVPlayer, label: String) async {
        var format = "none"
        if let track = try? await item.asset.loadTracks(withMediaType: .audio).first,
           let description = try? await track.load(.formatDescriptions).first,
           let basic = CMAudioFormatDescriptionGetStreamBasicDescription(description)?.pointee {
            format = "\(fourCC(basic.mFormatID)) \(Int(basic.mSampleRate))Hz \(basic.mChannelsPerFrame)ch"
        }
        #if os(macOS)
        let route = "macOS"
        #else
        let session = AVAudioSession.sharedInstance()
        let outputs = session.currentRoute.outputs
            .map { "\($0.portType.rawValue):spatial=\($0.isSpatialAudioEnabled)" }
            .joined(separator: ",")
        let route = "category=\(session.category.rawValue) mode=\(session.mode.rawValue) route=\(outputs)"
        #endif
        let unset = AVPlayerItem(asset: item.asset).allowedAudioSpatializationFormats.rawValue
        log.notice("music.audio label=\(label, privacy: .public) format=\(format, privacy: .public) muted=\(player.isMuted, privacy: .public) volume=\(player.volume, privacy: .public) \(route, privacy: .public) spatialFormats=\(item.allowedAudioSpatializationFormats.rawValue, privacy: .public) spatialDefault=\(unset, privacy: .public)")
    }

    private static func fourCC(_ value: AudioFormatID) -> String {
        let bytes = [24, 16, 8, 0].map { UInt8((value >> $0) & 0xFF) }
        return String(decoding: bytes, as: UTF8.self)
    }

    private static func sample(_ player: MusicPlayerController, label: String, seconds: Int) async {
        for _ in 0..<seconds { try? await Task.sleep(for: .seconds(1)) }
        log.notice("music.sample label=\(label, privacy: .public) playing=\(player.isPlaying, privacy: .public) elapsed=\(player.elapsedSeconds, privacy: .public) duration=\(player.durationSeconds, privacy: .public) error=\(player.playbackErrorMessage ?? "none", privacy: .public)")
    }
}

/// Measures the PCM AVPlayer decodes for an item through an audio processing tap. It reads samples
/// and leaves them untouched.
private final class DebugAudioLevelMeter: @unchecked Sendable {
    struct Level { var frames = 0; var peak: Float = 0; var rms: Float = 0 }

    private let lock = NSLock()
    private var frames = 0
    private var peak: Float = 0
    private var sumOfSquares: Double = 0
    private var samples = 0

    func reset() {
        lock.withLock { frames = 0; peak = 0; sumOfSquares = 0; samples = 0 }
    }

    func snapshot() -> Level {
        lock.withLock {
            Level(frames: frames, peak: peak, rms: samples == 0 ? 0 : Float((sumOfSquares / Double(samples)).squareRoot()))
        }
    }

    func add(_ buffers: UnsafeMutableAudioBufferListPointer, frameCount: Int) {
        lock.withLock {
            frames += frameCount
            for buffer in buffers {
                guard let data = buffer.mData else { continue }
                let values = data.assumingMemoryBound(to: Float.self)
                let count = Int(buffer.mDataByteSize) / MemoryLayout<Float>.size
                for index in 0..<count {
                    let value = values[index]
                    peak = max(peak, abs(value))
                    sumOfSquares += Double(value * value)
                }
                samples += count
            }
        }
    }

    @MainActor func attach(to item: AVPlayerItem) async {
        guard let track = try? await item.asset.loadTracks(withMediaType: .audio).first else { return }
        var callbacks = MTAudioProcessingTapCallbacks(
            version: kMTAudioProcessingTapCallbacksVersion_0,
            clientInfo: Unmanaged.passUnretained(self).toOpaque(),
            init: { _, clientInfo, storage in storage.pointee = clientInfo },
            finalize: nil,
            prepare: nil,
            unprepare: nil,
            process: { tap, frames, _, bufferList, framesOut, flagsOut in
                guard MTAudioProcessingTapGetSourceAudio(tap, frames, bufferList, flagsOut, nil, framesOut) == noErr else { return }
                let meter = Unmanaged<DebugAudioLevelMeter>.fromOpaque(MTAudioProcessingTapGetStorage(tap)).takeUnretainedValue()
                meter.add(UnsafeMutableAudioBufferListPointer(bufferList), frameCount: framesOut.pointee)
            })
        var tap: MTAudioProcessingTap?
        guard MTAudioProcessingTapCreate(kCFAllocatorDefault, &callbacks,
                                         kMTAudioProcessingTapCreationFlag_PostEffects, &tap) == noErr else { return }
        let parameters = AVMutableAudioMixInputParameters(track: track)
        parameters.audioTapProcessor = tap
        let mix = AVMutableAudioMix()
        mix.inputParameters = [parameters]
        item.audioMix = mix
    }
}
#endif
