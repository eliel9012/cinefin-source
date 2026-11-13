import XCTest
@testable import PMSKit

final class StreamingQualityTests: XCTestCase {
    func testMaximaLabels() {
        XCTAssertEqual(StreamingQuality.label(kbps: StreamingQuality.maximumOriginalKbps),
                       "Original (Direct Stream)")
        XCTAssertEqual(StreamingQuality.label(kbps: StreamingQuality.maxTranscodedKbps),
                       "Maximum (Transcode)")
    }

    func testNumericRungLabelsIncludeResolution() {
        XCTAssertEqual(StreamingQuality.label(kbps: 8000), "8 Mbps · 1080p")
        XCTAssertEqual(StreamingQuality.label(kbps: 2000), "2 Mbps · 720p")
        XCTAssertEqual(StreamingQuality.label(kbps: 40000), "40 Mbps · 4K")
        XCTAssertEqual(StreamingQuality.label(kbps: 720), "720 kbps · 480p")
        XCTAssertEqual(StreamingQuality.label(kbps: 1500), "1.5 Mbps · 720p")
    }

    func testUnknownRungFallsBackToBareMbps() {
        // A kbps not on the ladder (and not a maximum) renders just "<N> Mbps".
        XCTAssertEqual(StreamingQuality.label(kbps: 7000), "7 Mbps")
    }

    func testEveryNumericRungResolves() {
        for option in StreamingQuality.ladder where option.kbps != StreamingQuality.maximumOriginalKbps
            && option.kbps != StreamingQuality.maxTranscodedKbps {
            XCTAssertTrue(StreamingQuality.label(kbps: option.kbps).hasSuffix(" · \(option.resolution)"))
        }
    }

    func testLadderCoversJellyfinWebSteps() {
        let kbps = Set(StreamingQuality.ladder.map(\.kbps))
        for step in [420, 720, 1500, 3000, 4000, 6000, 8000, 10000, 15000, 20000, 40000, 60000, 80000, 120000] {
            XCTAssertTrue(kbps.contains(step), "missing \(step) kbps")
        }
    }

    func testAdaptationStaysInsideItsRange() {
        XCTAssertFalse(StreamingQuality.adaptiveRange.contains(420))
        XCTAssertFalse(StreamingQuality.adaptiveRange.contains(120000))
        XCTAssertTrue(StreamingQuality.adaptiveRange.contains(8000))
    }
}
