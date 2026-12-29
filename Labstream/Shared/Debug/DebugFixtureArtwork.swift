#if DEBUG
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

/// Procedural artwork for the DEBUG browse fixture.
///
/// The fixture session points every backend at `https://fixture.invalid`, so without this every
/// poster renders as a placeholder. `ArtworkPipeline` hands fixture-host requests here instead of
/// the network, and this draws original, text-free art (gradients and simple shapes) seeded by the
/// item id and image type. Nothing is bundled and nothing is downloaded, so store screenshots taken
/// from the fixture carry no third-party artwork. Release builds never compile this file.
enum DebugFixtureArtwork {
    static let host = "fixture.invalid"

    /// A 200 JPEG response for a Jellyfin/Emby-shaped fixture image URL
    /// (`/Items/<id>/Images/<type>[/<index>]`), or nil for anything else.
    static func response(for url: URL) -> (Data, URLResponse)? {
        guard url.host == host else { return nil }
        let parts = url.path.split(separator: "/").map(String.init)
        guard let itemIndex = parts.firstIndex(where: { $0.caseInsensitiveCompare("Items") == .orderedSame }),
              parts.indices.contains(itemIndex + 3) else { return nil }
        let itemID = parts[itemIndex + 1]
        let type = parts[itemIndex + 3].lowercased()
        let chapter = parts.indices.contains(itemIndex + 4) ? Int(parts[itemIndex + 4]) ?? 0 : 0

        var requestedWidth: Int?
        var requestedHeight: Int?
        for item in URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? [] {
            let name = item.name.lowercased()
            guard let value = item.value.flatMap(Int.init), value > 0 else { continue }
            if name.contains("width") { requestedWidth = value }
            if name.contains("height") { requestedHeight = value }
        }

        let isPoster = type == "primary" && !itemID.contains("-e") && !itemID.hasPrefix("library-")
        let aspect: Double = isPoster ? 2.0 / 3.0 : 16.0 / 9.0
        var width = requestedWidth ?? (isPoster ? 600 : 1280)
        var height = requestedHeight ?? Int(Double(width) / aspect)
        if requestedWidth == nil, let requestedHeight { width = Int(Double(requestedHeight) * aspect) }
        // Keep the drawn aspect honest even when only one side is requested, and cap the work.
        if requestedWidth == nil || requestedHeight == nil { height = Int(Double(width) / aspect) }
        let scale = min(1, 1600.0 / Double(max(width, height)))
        width = max(64, Int(Double(width) * scale))
        height = max(64, Int(Double(height) * scale))

        guard let data = render(itemID: itemID, variant: type == "chapter" ? "chapter\(chapter)" : type,
                                width: width, height: height),
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1",
                                             headerFields: ["Content-Type": "image/jpeg"]) else {
            return nil
        }
        return (data, response)
    }

    // MARK: - Rendering

    private enum Motif: CaseIterable {
        case planet, waves, aurora, sunset, lighthouse, station, signal, forest, moons, lantern, compass
    }

    private struct Palette {
        let top: (Double, Double, Double)
        let bottom: (Double, Double, Double)
        let accent: (Double, Double, Double)
    }

    /// Item ids are `<backend>-<slug>[...]`; the slug picks the motif so a movie's poster, backdrop,
    /// and episode stills share one look.
    private static func motif(for itemID: String) -> Motif {
        let table: [(String, Motif)] = [
            ("orbit", .planet), ("quiet", .waves), ("tide", .waves), ("north", .aurora),
            ("arctic", .aurora), ("sunrise", .sunset), ("glass", .sunset), ("harbor", .lighthouse),
            ("atlas", .station), ("signal", .signal), ("redwood", .forest), ("moons", .moons),
            ("lantern", .lantern), ("carto", .compass), ("library-movies", .planet),
            ("library-shows", .station), ("library-music", .waves),
        ]
        for (key, motif) in table where itemID.contains(key) { return motif }
        return Motif.allCases[Int(seed(itemID) % UInt64(Motif.allCases.count))]
    }

    private static func palette(for motif: Motif) -> Palette {
        switch motif {
        case .planet: Palette(top: (0.03, 0.04, 0.14), bottom: (0.30, 0.12, 0.42), accent: (0.98, 0.62, 0.32))
        case .waves: Palette(top: (0.55, 0.78, 0.92), bottom: (0.05, 0.22, 0.42), accent: (0.95, 0.97, 1.00))
        case .aurora: Palette(top: (0.02, 0.06, 0.16), bottom: (0.10, 0.24, 0.36), accent: (0.30, 0.95, 0.70))
        case .sunset: Palette(top: (0.98, 0.48, 0.36), bottom: (0.38, 0.10, 0.36), accent: (1.00, 0.86, 0.42))
        case .lighthouse: Palette(top: (0.16, 0.18, 0.38), bottom: (0.92, 0.52, 0.38), accent: (1.00, 0.93, 0.70))
        case .station: Palette(top: (0.02, 0.10, 0.12), bottom: (0.04, 0.30, 0.32), accent: (0.40, 0.95, 0.92))
        case .signal: Palette(top: (0.22, 0.05, 0.30), bottom: (0.85, 0.25, 0.45), accent: (1.00, 0.80, 0.90))
        case .forest: Palette(top: (0.92, 0.70, 0.48), bottom: (0.30, 0.14, 0.10), accent: (0.12, 0.22, 0.14))
        case .moons: Palette(top: (0.10, 0.10, 0.22), bottom: (0.36, 0.30, 0.52), accent: (0.97, 0.93, 0.84))
        case .lantern: Palette(top: (0.06, 0.04, 0.08), bottom: (0.20, 0.10, 0.06), accent: (1.00, 0.70, 0.30))
        case .compass: Palette(top: (0.06, 0.18, 0.20), bottom: (0.14, 0.32, 0.30), accent: (0.96, 0.84, 0.58))
        }
    }

    private static func seed(_ string: String) -> UInt64 {
        // FNV-1a: stable across launches (Swift's Hasher is randomized per process).
        var hash: UInt64 = 0xcbf29ce484222325
        for byte in string.utf8 { hash = (hash ^ UInt64(byte)) &* 0x100000001b3 }
        return hash
    }

    private struct Random {
        var state: UInt64
        mutating func next() -> Double {
            state = state &* 6364136223846793005 &+ 1442695040888963407
            return Double(state >> 11) / Double(1 << 53)
        }
    }

    private static func color(_ c: (Double, Double, Double), _ alpha: Double = 1) -> CGColor {
        CGColor(srgbRed: c.0, green: c.1, blue: c.2, alpha: alpha)
    }

    private static func mix(_ a: (Double, Double, Double), _ b: (Double, Double, Double),
                            _ t: Double) -> (Double, Double, Double) {
        (a.0 + (b.0 - a.0) * t, a.1 + (b.1 - a.1) * t, a.2 + (b.2 - a.2) * t)
    }

    /// The same art as a bitmap, for surfaces that are not fed through `ArtworkPipeline` (the
    /// Cinema room preview projects a fixture backdrop onto its screen).
    static func image(itemID: String, variant: String = "backdrop", width: Int, height: Int) -> CGImage? {
        renderImage(itemID: itemID, variant: variant, width: width, height: height)
    }

    private static func render(itemID: String, variant: String, width: Int, height: Int) -> Data? {
        guard let image = renderImage(itemID: itemID, variant: variant, width: width, height: height)
        else { return nil }
        let data = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(data, UTType.jpeg.identifier as CFString, 1, nil)
        else { return nil }
        CGImageDestinationAddImage(destination, image, [kCGImageDestinationLossyCompressionQuality: 0.9] as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { return nil }
        return data as Data
    }

    private static func renderImage(itemID: String, variant: String, width: Int, height: Int) -> CGImage? {
        guard let space = CGColorSpace(name: CGColorSpace.sRGB),
              let ctx = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8,
                                  bytesPerRow: 0, space: space,
                                  bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
        let w = Double(width), h = Double(height)
        let motif = motif(for: itemID)
        var palette = palette(for: motif)
        var rng = Random(state: seed(itemID + "/" + variant) | 1)
        // Episodes and chapters shift the hue slightly so a season row is not eight identical stills.
        if variant != "primary" || itemID.contains("-e") {
            let t = rng.next() * 0.35
            palette = Palette(top: mix(palette.top, palette.bottom, t * 0.5),
                              bottom: mix(palette.bottom, palette.accent, t * 0.25),
                              accent: palette.accent)
        }

        // Background: vertical gradient (CG's origin is bottom-left).
        if let gradient = CGGradient(colorsSpace: space,
                                     colors: [color(palette.bottom), color(palette.top)] as CFArray,
                                     locations: [0, 1]) {
            ctx.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: 0, y: h), options: [])
        }
        ctx.setShouldAntialias(true)
        let unit = min(w, h)

        func stars(_ count: Int, maxY: Double = 1) {
            for _ in 0..<count {
                let r = unit * (0.002 + rng.next() * 0.004)
                ctx.setFillColor(color((1, 1, 1), 0.35 + rng.next() * 0.6))
                ctx.fillEllipse(in: CGRect(x: rng.next() * w, y: h * (1 - maxY) + rng.next() * h * maxY,
                                           width: r * 2, height: r * 2))
            }
        }

        func radialGlow(at center: CGPoint, radius: Double, _ c: (Double, Double, Double), _ alpha: Double) {
            if let glow = CGGradient(colorsSpace: space,
                                     colors: [color(c, alpha), color(c, 0)] as CFArray,
                                     locations: [0, 1]) {
                ctx.drawRadialGradient(glow, startCenter: center, startRadius: 0,
                                       endCenter: center, endRadius: radius, options: [])
            }
        }

        func wave(baseline: Double, amplitude: Double, length: Double, phase: Double,
                  fill: CGColor) {
            let path = CGMutablePath()
            path.move(to: CGPoint(x: 0, y: 0))
            var x = 0.0
            while x <= w + 4 {
                path.addLine(to: CGPoint(x: x, y: baseline + sin(x / length * .pi * 2 + phase) * amplitude))
                x += 4
            }
            path.addLine(to: CGPoint(x: w, y: 0))
            path.closeSubpath()
            ctx.addPath(path)
            ctx.setFillColor(fill)
            ctx.fillPath()
        }

        func triangle(_ a: CGPoint, _ b: CGPoint, _ c: CGPoint, fill: CGColor) {
            ctx.beginPath()
            ctx.move(to: a); ctx.addLine(to: b); ctx.addLine(to: c); ctx.closePath()
            ctx.setFillColor(fill)
            ctx.fillPath()
        }

        let jitterX = (rng.next() - 0.5) * 0.3
        switch motif {
        case .planet:
            stars(Int(w * h / 900))
            let center = CGPoint(x: w * (0.55 + jitterX), y: h * (0.58 + (rng.next() - 0.5) * 0.15))
            let radius = unit * (0.26 + rng.next() * 0.08)
            radialGlow(at: center, radius: radius * 2.2, palette.accent, 0.35)
            ctx.saveGState()
            ctx.addEllipse(in: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
            ctx.clip()
            if let body = CGGradient(colorsSpace: space,
                                     colors: [color(palette.accent), color(mix(palette.accent, palette.bottom, 0.8))] as CFArray,
                                     locations: [0, 1]) {
                ctx.drawLinearGradient(body, start: CGPoint(x: center.x - radius, y: center.y + radius),
                                       end: CGPoint(x: center.x + radius, y: center.y - radius), options: [])
            }
            ctx.restoreGState()
            ctx.saveGState()
            ctx.translateBy(x: center.x, y: center.y)
            ctx.rotate(by: -0.35)
            ctx.setStrokeColor(color(mix(palette.accent, (1, 1, 1), 0.4), 0.8))
            ctx.setLineWidth(unit * 0.012)
            ctx.strokeEllipse(in: CGRect(x: -radius * 1.75, y: -radius * 0.38, width: radius * 3.5, height: radius * 0.76))
            ctx.restoreGState()
            let moon = unit * 0.035
            ctx.setFillColor(color((0.92, 0.92, 1.0), 0.9))
            ctx.fillEllipse(in: CGRect(x: center.x - radius * 1.9, y: center.y + radius * 1.1, width: moon, height: moon))
        case .waves:
            radialGlow(at: CGPoint(x: w * (0.7 + jitterX), y: h * 0.82), radius: unit * 0.5, palette.accent, 0.55)
            for layer in 0..<6 {
                let t = Double(layer) / 5
                wave(baseline: h * (0.62 - t * 0.5), amplitude: unit * (0.025 + rng.next() * 0.03),
                     length: w * (0.35 + rng.next() * 0.4), phase: rng.next() * 6,
                     fill: color(mix(palette.top, palette.bottom, 0.5 + t * 0.5), 0.55 + t * 0.4))
            }
        case .aurora:
            stars(Int(w * h / 1400), maxY: 0.6)
            ctx.setBlendMode(.screen)
            for band in 0..<4 {
                let tint = band % 2 == 0 ? palette.accent : (0.40, 0.55, 1.0)
                ctx.setStrokeColor(color(tint, 0.22))
                ctx.setLineWidth(unit * (0.06 + rng.next() * 0.08))
                ctx.beginPath()
                let base = h * (0.62 + Double(band) * 0.07)
                let phase = rng.next() * 6
                var x = -10.0
                ctx.move(to: CGPoint(x: x, y: base))
                while x <= w + 10 {
                    ctx.addLine(to: CGPoint(x: x, y: base + sin(x / w * .pi * 2.2 + phase) * h * 0.06))
                    x += 6
                }
                ctx.strokePath()
            }
            ctx.setBlendMode(.normal)
            for layer in 0..<3 {
                let t = Double(layer) / 2
                let peaks = 3 + layer
                let fill = color(mix((0.12, 0.20, 0.30), (0.02, 0.04, 0.08), t))
                for p in 0..<peaks {
                    let cx = w * (Double(p) + rng.next()) / Double(peaks - 1)
                    let peak = h * (0.42 - t * 0.12 + rng.next() * 0.1)
                    let half = w * (0.28 + rng.next() * 0.15)
                    triangle(CGPoint(x: cx - half, y: 0), CGPoint(x: cx, y: peak), CGPoint(x: cx + half, y: 0), fill: fill)
                }
            }
        case .sunset:
            let sun = CGPoint(x: w * (0.5 + jitterX * 0.5), y: h * 0.42)
            let radius = unit * 0.3
            radialGlow(at: sun, radius: radius * 2.4, palette.accent, 0.45)
            ctx.setFillColor(color(palette.accent))
            ctx.fillEllipse(in: CGRect(x: sun.x - radius, y: sun.y - radius, width: radius * 2, height: radius * 2))
            for stripe in 0..<6 {
                let y = sun.y - radius * 0.1 - Double(stripe) * radius * 0.17
                ctx.setFillColor(color(mix(palette.top, palette.bottom, 0.55)))
                ctx.fill(CGRect(x: 0, y: y, width: w, height: radius * (0.03 + Double(stripe) * 0.014)))
            }
            ctx.setFillColor(color(mix(palette.bottom, (0, 0, 0), 0.55)))
            ctx.fill(CGRect(x: 0, y: 0, width: w, height: h * 0.3))
            for line in 0..<8 {
                let y = h * 0.3 * pow(Double(line) / 8, 1.6)
                ctx.setFillColor(color(palette.accent, 0.18))
                ctx.fill(CGRect(x: 0, y: y, width: w, height: max(1, unit * 0.003)))
            }
        case .lighthouse:
            stars(Int(w * h / 3000), maxY: 0.35)
            let horizon = h * 0.34
            ctx.setFillColor(color(mix(palette.top, (0, 0, 0), 0.35)))
            ctx.fill(CGRect(x: 0, y: 0, width: w, height: horizon))
            for line in 0..<10 {
                ctx.setFillColor(color(palette.bottom, 0.25 - Double(line) * 0.02))
                ctx.fill(CGRect(x: w * rng.next() * 0.5, y: horizon * (1 - Double(line) / 10),
                                width: w * (0.2 + rng.next() * 0.5), height: max(1, unit * 0.004)))
            }
            let baseX = w * (0.3 + jitterX * 0.6)
            let towerH = h * 0.42
            let lamp = CGPoint(x: baseX, y: horizon + towerH)
            ctx.setBlendMode(.screen)
            triangle(lamp, CGPoint(x: w * 1.2, y: lamp.y + h * 0.18), CGPoint(x: w * 1.2, y: lamp.y - h * 0.05),
                     fill: color(palette.accent, 0.28))
            triangle(lamp, CGPoint(x: -w * 0.4, y: lamp.y + h * 0.08), CGPoint(x: -w * 0.4, y: lamp.y - h * 0.02),
                     fill: color(palette.accent, 0.14))
            ctx.setBlendMode(.normal)
            radialGlow(at: lamp, radius: unit * 0.18, palette.accent, 0.8)
            ctx.beginPath()
            ctx.move(to: CGPoint(x: baseX - unit * 0.07, y: horizon))
            ctx.addLine(to: CGPoint(x: baseX - unit * 0.035, y: lamp.y - unit * 0.03))
            ctx.addLine(to: CGPoint(x: baseX + unit * 0.035, y: lamp.y - unit * 0.03))
            ctx.addLine(to: CGPoint(x: baseX + unit * 0.07, y: horizon))
            ctx.closePath()
            ctx.setFillColor(color((0.06, 0.06, 0.12)))
            ctx.fillPath()
        case .station:
            stars(Int(w * h / 1100))
            let center = CGPoint(x: w * (0.5 + jitterX), y: h * 0.52)
            radialGlow(at: center, radius: unit * 0.55, palette.accent, 0.25)
            ctx.setStrokeColor(color(palette.accent, 0.75))
            for ring in 1...4 {
                let r = unit * 0.09 * Double(ring)
                ctx.setLineWidth(unit * (ring == 3 ? 0.02 : 0.006))
                ctx.strokeEllipse(in: CGRect(x: center.x - r, y: center.y - r, width: r * 2, height: r * 2))
            }
            ctx.setLineWidth(unit * 0.008)
            let spokes = 6
            for s in 0..<spokes {
                let angle = Double(s) / Double(spokes) * .pi * 2 + rng.next() * 0.2
                ctx.beginPath()
                ctx.move(to: center)
                ctx.addLine(to: CGPoint(x: center.x + cos(angle) * unit * 0.36, y: center.y + sin(angle) * unit * 0.36))
                ctx.strokePath()
                let dot = unit * 0.022
                ctx.setFillColor(color(mix(palette.accent, (1, 1, 1), 0.5)))
                ctx.fillEllipse(in: CGRect(x: center.x + cos(angle) * unit * 0.27 - dot / 2,
                                           y: center.y + sin(angle) * unit * 0.27 - dot / 2, width: dot, height: dot))
            }
        case .signal:
            let source = CGPoint(x: w * (0.5 + jitterX), y: h * 0.36)
            ctx.setLineWidth(unit * 0.012)
            for arc in 1...7 {
                ctx.setStrokeColor(color(palette.accent, 0.7 - Double(arc) * 0.08))
                ctx.beginPath()
                ctx.addArc(center: source, radius: unit * 0.08 * Double(arc), startAngle: .pi * 0.18,
                           endAngle: .pi * 0.82, clockwise: false)
                ctx.strokePath()
            }
            ctx.setFillColor(color((0.08, 0.02, 0.10)))
            let houseW = unit * 0.36
            ctx.fill(CGRect(x: source.x - houseW / 2, y: 0, width: houseW, height: source.y - unit * 0.02))
            triangle(CGPoint(x: source.x - houseW * 0.62, y: source.y - unit * 0.02),
                     CGPoint(x: source.x, y: source.y + unit * 0.12),
                     CGPoint(x: source.x + houseW * 0.62, y: source.y - unit * 0.02), fill: color((0.08, 0.02, 0.10)))
            ctx.setFillColor(color(palette.accent, 0.9))
            ctx.fill(CGRect(x: source.x - unit * 0.03, y: source.y * 0.45, width: unit * 0.06, height: unit * 0.08))
        case .forest:
            let sun = CGPoint(x: w * (0.65 + jitterX * 0.5), y: h * 0.72)
            radialGlow(at: sun, radius: unit * 0.5, (1, 0.9, 0.7), 0.6)
            for layer in 0..<4 {
                let t = Double(layer) / 3
                let fill = color(mix((0.42, 0.28, 0.22), palette.accent, t))
                let count = 7 + layer * 2
                for i in 0..<count {
                    let cx = w * (Double(i) + rng.next() * 0.6) / Double(count - 1)
                    let top = h * (0.62 - t * 0.28 + rng.next() * 0.08)
                    let half = w * (0.05 + t * 0.03)
                    triangle(CGPoint(x: cx - half, y: h * (0.18 - t * 0.18)), CGPoint(x: cx, y: top),
                             CGPoint(x: cx + half, y: h * (0.18 - t * 0.18)), fill: fill)
                }
            }
        case .moons:
            stars(Int(w * h / 1000))
            for i in 0..<3 {
                let r = unit * (0.09 + Double(i) * 0.05)
                let c = CGPoint(x: w * (0.25 + Double(i) * 0.25 + jitterX * 0.3), y: h * (0.35 + Double(i % 2) * 0.25 + rng.next() * 0.1))
                ctx.saveGState()
                ctx.beginPath()
                ctx.addEllipse(in: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2))
                ctx.addEllipse(in: CGRect(x: c.x - r * 0.6, y: c.y - r * 0.85, width: r * 2, height: r * 2))
                ctx.setFillColor(color(palette.accent, 0.95 - Double(i) * 0.15))
                ctx.fillPath(using: .evenOdd)
                ctx.restoreGState()
            }
        case .lantern:
            let lamp = CGPoint(x: w * (0.5 + jitterX), y: h * 0.48)
            radialGlow(at: lamp, radius: unit * 0.7, palette.accent, 0.55)
            radialGlow(at: lamp, radius: unit * 0.16, (1, 0.95, 0.8), 0.95)
            ctx.setStrokeColor(color((0.05, 0.03, 0.02), 0.9))
            ctx.setLineWidth(unit * 0.012)
            ctx.stroke(CGRect(x: lamp.x - unit * 0.08, y: lamp.y - unit * 0.11, width: unit * 0.16, height: unit * 0.22))
            ctx.beginPath()
            ctx.move(to: CGPoint(x: lamp.x, y: lamp.y + unit * 0.11))
            ctx.addLine(to: CGPoint(x: lamp.x, y: h))
            ctx.strokePath()
            for _ in 0..<40 {
                let r = unit * (0.003 + rng.next() * 0.006)
                ctx.setFillColor(color(palette.accent, 0.3 + rng.next() * 0.6))
                ctx.fillEllipse(in: CGRect(x: lamp.x + (rng.next() - 0.5) * unit * 0.9,
                                           y: lamp.y + (rng.next() - 0.3) * unit * 0.9, width: r * 2, height: r * 2))
            }
        case .compass:
            ctx.setStrokeColor(color(palette.accent, 0.12))
            ctx.setLineWidth(max(1, unit * 0.003))
            let step = unit * 0.08
            var x = 0.0
            while x < w { ctx.stroke(CGRect(x: x, y: -1, width: 0, height: h + 2)); x += step }
            var y = 0.0
            while y < h { ctx.stroke(CGRect(x: -1, y: y, width: w + 2, height: 0)); y += step }
            let c = CGPoint(x: w * (0.5 + jitterX), y: h * 0.5)
            let r = unit * 0.3
            ctx.setStrokeColor(color(palette.accent, 0.7))
            ctx.setLineWidth(unit * 0.008)
            ctx.strokeEllipse(in: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2))
            for p in 0..<8 {
                let angle = Double(p) / 8 * .pi * 2
                let length = p % 2 == 0 ? r * 0.95 : r * 0.55
                let side = angle + .pi / 2
                triangle(CGPoint(x: c.x + cos(angle) * length, y: c.y + sin(angle) * length),
                         CGPoint(x: c.x + cos(side) * r * 0.08, y: c.y + sin(side) * r * 0.08),
                         CGPoint(x: c.x - cos(side) * r * 0.08, y: c.y - sin(side) * r * 0.08),
                         fill: color(palette.accent, p % 2 == 0 ? 0.9 : 0.5))
            }
        }

        // Vignette keeps titles and chrome readable over any motif.
        let center = CGPoint(x: w / 2, y: h / 2)
        if let vignette = CGGradient(colorsSpace: space,
                                     colors: [CGColor(gray: 0, alpha: 0), CGColor(gray: 0, alpha: 0.45)] as CFArray,
                                     locations: [0.55, 1]) {
            ctx.drawRadialGradient(vignette, startCenter: center, startRadius: 0, endCenter: center,
                                   endRadius: hypot(w, h) / 2, options: [.drawsAfterEndLocation])
        }

        return ctx.makeImage()
    }
}
#endif
