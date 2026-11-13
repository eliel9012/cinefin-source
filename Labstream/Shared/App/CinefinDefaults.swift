import Foundation

/// Cinefin's personal defaults, kept in one place so they don't drift from the upstream sources.
enum CinefinDefaults {
    /// Prefilled on the Jellyfin sign-in form in development builds only. Release builds start
    /// empty so App Review and other users never see (or connect to) the developer's server.
    #if DEBUG
    static let jellyfinServer = "https://jellyfin.example.com"
    #else
    static let jellyfinServer = ""
    #endif
}

/// Public Cinefin pages. All of them live in the public source mirror (the main repository is
/// private), so they must exist before any build reaches someone else.
/// See docs/plans/2026-11-12-cinefin-iphone-ipad-app-store.md, Phase 5.
enum CinefinLinks {
    /// Public mirror with the source of each shipped version (GPL-3.0).
    static let sourceCode = URL(string: "https://github.com/eliel9012/cinefin-source")!
    static let license = URL(string: "https://github.com/eliel9012/cinefin-source/blob/main/LICENSE")!
    static let issues = URL(string: "https://github.com/eliel9012/cinefin-source/issues/new")!
    /// GitHub Pages of the mirror (`site/` in the mirror snapshot).
    static let privacyPolicy = URL(string: "https://eliel9012.github.io/cinefin-source/privacy/")!
    static let support = URL(string: "https://eliel9012.github.io/cinefin-source/support/")!
    /// Upstream project Cinefin is forked from.
    static let upstreamSource = URL(string: "https://github.com/jlipworth/Labstream")!
}
