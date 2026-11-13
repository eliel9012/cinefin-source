import AVFoundation
import CoreVideo
import simd

/// Reads the average color of the picture the shared `AVPlayer` is showing, so the room can be lit
/// by the film. It taps the current item through a small video output, which leaves the
/// `PlayerLayerView` surface, its HDR handling, captions, and the player controls untouched.
@MainActor
final class CinemaAmbienceSampler {
    private static let sampleWidth = 64
    private static let sampleHeight = 36

    private var output: AVPlayerItemVideoOutput?
    private weak var attachedItem: AVPlayerItem?
    private var latest = SIMD3<Float>.zero

    /// The latest average color in linear light, or zero when there's no picture yet.
    func sample(player: AVPlayer?) -> SIMD3<Float> {
        guard let player, let item = player.currentItem else {
            detach()
            return .zero
        }
        if item !== attachedItem {
            attach(to: item)
        }
        guard let output else { return latest }
        let time = output.itemTime(forHostTime: CACurrentMediaTime())
        guard output.hasNewPixelBuffer(forItemTime: time),
              let buffer = output.copyPixelBuffer(forItemTime: time, itemTimeForDisplay: nil) else {
            return latest
        }
        latest = Self.averageLinearColor(of: buffer) ?? latest
        return latest
    }

    func detach() {
        if let output, let attachedItem {
            attachedItem.remove(output)
        }
        output = nil
        attachedItem = nil
        latest = .zero
    }

    private func attach(to item: AVPlayerItem) {
        detach()
        let next = AVPlayerItemVideoOutput(pixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: Self.sampleWidth,
            kCVPixelBufferHeightKey as String: Self.sampleHeight,
        ])
        item.add(next)
        output = next
        attachedItem = item
    }

    /// Averages a BGRA buffer in linear light, so a bright highlight weighs what it does on screen.
    nonisolated static func averageLinearColor(of buffer: CVPixelBuffer) -> SIMD3<Float>? {
        guard CVPixelBufferGetPixelFormatType(buffer) == kCVPixelFormatType_32BGRA else { return nil }
        CVPixelBufferLockBaseAddress(buffer, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(buffer, .readOnly) }
        guard let base = CVPixelBufferGetBaseAddress(buffer) else { return nil }

        let width = CVPixelBufferGetWidth(buffer)
        let height = CVPixelBufferGetHeight(buffer)
        guard width > 0, height > 0 else { return nil }
        let stride = CVPixelBufferGetBytesPerRow(buffer)
        var sum = SIMD3<Float>.zero
        for y in 0..<height {
            let row = base.advanced(by: y * stride).assumingMemoryBound(to: UInt8.self)
            for x in 0..<width {
                let pixel = row.advanced(by: x * 4)
                let blue = Float(pixel[0]) / 255
                let green = Float(pixel[1]) / 255
                let red = Float(pixel[2]) / 255
                sum += SIMD3<Float>(red * red, green * green, blue * blue)
            }
        }
        return sum / Float(width * height)
    }
}
