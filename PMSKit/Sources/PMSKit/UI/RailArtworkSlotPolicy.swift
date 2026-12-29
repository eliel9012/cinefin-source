import Foundation

/// Shared artwork height for a horizontal rail whose cards have different shapes.
///
/// A lazy horizontal stack takes its height from its first card. Poster cards render at the
/// artwork's own ratio, so a 16:9 first card used to leave the portrait posters after it
/// overflowing onto the rail's title and the rail below. Every card reserves this height instead.
public enum RailArtworkSlotPolicy {
    /// Height of the tallest poster card at `width`, or nil when the rail has no poster card.
    /// Pass `isHome` for Home rails, where an episode may stand in with season/show poster art.
    public static func tallestPosterHeight(for items: [MediaItem],
                                           width: Double,
                                           isHome: Bool) -> Double? {
        items.compactMap { posterAspect(for: $0, isHome: isHome) }
            .min()
            .map { width / $0 }
    }

    /// Width/height ratio of the item's poster card, or nil when it uses the 16:9 episode card.
    static func posterAspect(for item: MediaItem, isHome: Bool) -> Double? {
        guard item.kind == .episode else { return item.resolvedPosterAspect() }
        guard isHome else { return nil }
        let presentation = HomeRailArtworkPolicy.selection(for: item).presentation
        return presentation == .poster ? presentation.aspectRatio : nil
    }
}
