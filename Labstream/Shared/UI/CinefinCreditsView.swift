import SwiftUI

/// Settings ▸ About ▸ Licenses and Credits.
///
/// GPL-3.0 notice with the source link, the upstream project, and the attributions third-party
/// assets require. The CC BY 4.0 theater model must stay credited here (author, title, license,
/// link) on every platform, mirroring `Assets/CREDITOS.md`.
struct CinefinCreditsView: View {
    var body: some View {
        Form {
            Section {
                Text("Cinelume is free software under the GNU General Public License v3.0, with the App Store distribution exception granted by the Labstream author. The source of every released version is public.")
                #if !os(tvOS)
                Link("Source Code", destination: CinefinLinks.sourceCode)
                Link("GNU General Public License v3.0", destination: CinefinLinks.license)
                #endif
            } header: {
                Text("Cinelume")
            }

            Section {
                Text("Cinelume is a fork of Labstream, an open-source media client.")
                #if !os(tvOS)
                Link("Labstream on GitHub", destination: CinefinLinks.upstreamSource)
                #endif
            } header: {
                Text("Based on Labstream")
            }

            Section {
                Text(verbatim: "“cinema/movie theater_[interior]” — Comicaroid (yuuuusukeeee), CC BY 4.0")
                Text("Scaled, simplified, retextured and relit for Cinelume.")
                    .foregroundStyle(.secondary)
                #if !os(tvOS)
                Link(destination: Self.theaterModelURL) {
                    Text(verbatim: "Sketchfab")
                }
                Link(destination: Self.ccByURL) {
                    Text(verbatim: "CC BY 4.0")
                }
                #endif
                Text("Velvet, fabric and carpet textures from Poly Haven (CC0).")
            } header: {
                Text("Theater (Apple Vision Pro)")
            }

            Section {
                Text("Synced lyrics can come from LRCLIB when your server has none. This is off by default; you can turn it on in Settings.")
            } header: {
                Text("Lyrics")
            }

            Section {
                Text("Cinelume is an unofficial, independent third-party app. It is not affiliated with, endorsed by, sponsored by, or officially supported by the Jellyfin project. “Jellyfin” is a trademark of its owner and is used here only to indicate compatibility.")
            }
        }
        .navigationTitle("Licenses and Credits")
    }

    private static let theaterModelURL = URL(
        string: "https://sketchfab.com/3d-models/cinemamovie-theater-interior-dcaf6cdebcad4f03879c24186da257ee")!
    private static let ccByURL = URL(string: "https://creativecommons.org/licenses/by/4.0/")!
}
