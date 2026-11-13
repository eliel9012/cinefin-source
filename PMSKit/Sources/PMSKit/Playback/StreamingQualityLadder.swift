import Foundation

/// The app's single bitrate-cap ladder (#21), shared by the in-player Quality tab and the
/// Settings "Default Quality" pickers so the surfaces can never drift apart — every surface
/// resolves and persists caps through `PlaybackPreferences`, and a value picked in one always
/// resolves a checkmark in the other.
///
/// Persistence is split into three `PlaybackPreferences.Keys` (see `PlayerExperiencePreferences`):
/// a separate Home cap (`homeMaxVideoBitrateKbps`) and Remote cap (`remoteMaxVideoBitrateKbps`),
/// chosen by reachability, plus the pre-split legacy key (`maxVideoBitrateKbps`) retained for
/// back-compat — it's migrated into the Remote key on first launch, and writes to the Remote cap
/// mirror back to it, so an older build still reads a sensible value.
///
/// Aligned to Plex's web quality presets so each cap maps to a sensible resolution. All
/// previously selectable caps (2/4/8/12/20 Mbps + Maximum) are retained — so an older
/// persisted choice still resolves — plus 3/10/40 Mbps for finer steps, and the remaining steps
/// of Jellyfin's own web client, from 420 kbps to 120 Mbps.
///
/// The two top choices express video-copy versus video-encode intent:
/// - **Original (Direct Stream)** (`maximumOriginalKbps`, 0): retain source video;
///   remuxing and audio conversion are allowed. Video encoding requires explicit consent.
/// - **Maximum (Transcode)** (`maxTranscodedKbps`): explicitly request video encoding
///   at the highest ceiling on Plex, Jellyfin and Emby.
/// Numeric rungs impose bitrate ceilings; compatible video may still be copied.
public enum StreamingQuality {

    /// The no-cap "Original (Direct Stream)" sentinel: attempt direct play/direct stream first.
    public static let maximumOriginalKbps = 0

    /// The "Maximum (Transcode)" sentinel requests effectively uncapped production HLS.
    /// It forces video encoding rather than returning to the Original copy lane.
    public static let maxTranscodedKbps = 200_000

    /// One rung of the ladder. `kbps == maximumOriginalKbps` (0) is the video-copy
    /// sentinel; `kbps == maxTranscodedKbps` is the maximum-transcode sentinel;
    /// `resolution` is the rough target PMS encodes to at that ceiling (empty for the maxima).
    public struct Option: Identifiable, Sendable {
        public let kbps: Int
        public let resolution: String
        public var id: Int { kbps }

        public init(kbps: Int, resolution: String) {
            self.kbps = kbps
            self.resolution = resolution
        }
    }

    public static let ladder: [Option] = [
        Option(kbps: 420,   resolution: "360p"),
        Option(kbps: 720,   resolution: "480p"),
        Option(kbps: 1500,  resolution: "720p"),
        Option(kbps: 2000,  resolution: "720p"),
        Option(kbps: 3000,  resolution: "720p"),
        Option(kbps: 4000,  resolution: "720p"),
        Option(kbps: 6000,  resolution: "1080p"),
        Option(kbps: 8000,  resolution: "1080p"),
        Option(kbps: 10000, resolution: "1080p"),
        Option(kbps: 12000, resolution: "1080p"),
        Option(kbps: 15000, resolution: "1080p"),
        Option(kbps: 20000, resolution: "1080p"),
        Option(kbps: 40000, resolution: "4K"),
        Option(kbps: 60000, resolution: "4K"),
        Option(kbps: 80000, resolution: "4K"),
        Option(kbps: 120000, resolution: "4K"),
        Option(kbps: maxTranscodedKbps, resolution: ""),
        Option(kbps: maximumOriginalKbps, resolution: ""),
    ]

    /// The steps automatic adaptation may use. A slow network shouldn't silently drop the picture to
    /// the lowest steps, and the highest ones are only useful when picked on purpose.
    public static let adaptiveRange = 2000...40000

    /// Friendly label: the two maxima get named choices; numeric rungs render
    /// "<N> Mbps · <resolution>", e.g. "8 Mbps · 1080p", or "<N> kbps" below one megabit.
    /// Fractional Mbps render without trailing zeros via `%g`.
    public static func label(kbps: Int) -> String {
        switch kbps {
        case maximumOriginalKbps: return "Original (Direct Stream)"
        case maxTranscodedKbps:   return "Maximum (Transcode)"
        default:
            let rate = rateText(kbps: kbps)
            guard let resolution = ladder.first(where: { $0.kbps == kbps })?.resolution else {
                return rate
            }
            return "\(rate) · \(resolution)"
        }
    }

    private static func rateText(kbps: Int) -> String {
        kbps < 1000 ? "\(kbps) kbps" : String(format: "%g Mbps", Double(kbps) / 1000)
    }
}
