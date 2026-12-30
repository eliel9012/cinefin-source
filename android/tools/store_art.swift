// Exports the fixture artwork of the Apple app (drawn in code, no third-party art) for store_catalog.py:
//   swiftc -D DEBUG -parse-as-library tools/store_art.swift ../Labstream/Shared/Debug/DebugFixtureArtwork.swift -o /tmp/store_art && /tmp/store_art DIR
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

@main struct StoreArt {
    static func main() {
        let dir = URL(fileURLWithPath: CommandLine.arguments[1])
        func write(_ id: String, _ variant: String, _ w: Int, _ h: Int, _ name: String) {
            guard let image = DebugFixtureArtwork.image(itemID: id, variant: variant, width: w, height: h),
                  let out = CGImageDestinationCreateWithURL(dir.appendingPathComponent(name + ".jpg") as CFURL, UTType.jpeg.identifier as CFString, 1, nil) else { fatalError(name) }
            CGImageDestinationAddImage(out, image, [kCGImageDestinationLossyCompressionQuality: 0.92] as CFDictionary)
            CGImageDestinationFinalize(out)
        }
        for slug in ["orbit", "harbor", "quiet", "north", "glass", "moons", "arctic", "redwood", "lantern", "sunrise", "atlas", "signal", "tide", "carto"] {
            write("jellyfin-\(slug)", "primary", 800, 1200, "\(slug)-poster")
            write("jellyfin-\(slug)", "backdrop", 1600, 900, "\(slug)-wide")
            write("jellyfin-\(slug)", "square", 1000, 1000, "\(slug)-square")
        }
        for e in 1...8 { write("jellyfin-atlas-s1-e\(e)", "primary", 1280, 720, "atlas-e\(e)-wide") }
    }
}
