import Foundation

/// Cinelume's personal defaults, kept in one place so they don't drift from the upstream sources.
enum CinefinDefaults {
    /// Prefilled on the Jellyfin sign-in form in development builds only. Release builds start
    /// empty so App Review and other users never see (or connect to) the developer's server.
    #if DEBUG
    static let jellyfinServer = "https://jellyfin.example.com"
    #else
    static let jellyfinServer = ""
    #endif
}

/// Public Cinelume pages. The source lives in a public mirror (the main repository is private); the
/// privacy and support pages live on the website. All must exist before a build reaches someone else.
/// See docs/plans/2026-11-12-cinefin-iphone-ipad-app-store.md, Phase 5.
enum CinefinLinks {
    /// Public mirror with the source of each shipped version (GPL-3.0).
    static let sourceCode = URL(string: "https://github.com/eliel9012/cinefin-source")!
    static let license = URL(string: "https://github.com/eliel9012/cinefin-source/blob/main/LICENSE")!
    static let issues = URL(string: "https://github.com/eliel9012/cinefin-source/issues/new")!
    /// Website pages, built from `appstore/pages/` (see `appstore/SITE-PROMPT.md`).
    static let privacyPolicy = URL(string: "https://meulab.fun/cinelume/privacy")!
    static let support = URL(string: "https://meulab.fun/cinelume/support")!
    /// Upstream project Cinelume is forked from.
    static let upstreamSource = URL(string: "https://github.com/jlipworth/Labstream")!
}
