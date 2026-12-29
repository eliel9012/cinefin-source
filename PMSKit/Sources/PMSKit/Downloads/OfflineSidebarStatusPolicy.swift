import Foundation

/// Compact, trustworthy source-list presentation for active Offline transfers (#251).
public enum OfflineSidebarStatusPolicy {
    public struct Presentation: Sendable, Equatable {
        public let activeCount: Int
        public let aggregatePercent: Int?

        public init(activeCount: Int, aggregatePercent: Int?) {
            self.activeCount = activeCount
            self.aggregatePercent = aggregatePercent
        }

        public var visibleText: String {
            if activeCount == 1, let aggregatePercent { return "\(aggregatePercent)%" }
            let active = String(localized: "\(activeCount) active")
            if let aggregatePercent { return "\(active) · \(aggregatePercent)%" }
            return active
        }

        public var accessibilityValue: String {
            if let aggregatePercent {
                return String(localized: "\(activeCount) active, \(aggregatePercent) percent aggregate progress")
            }
            return String(localized: "\(activeCount) active, total size unknown")
        }
    }

    public static func presentation(_ samples: some Sequence<OfflineActiveTransferPercentage.Sample>)
        -> Presentation? {
        let values = Array(samples)
        let activeCount = values.count { $0.status == .downloading }
        guard activeCount > 0 else { return nil }
        return Presentation(activeCount: activeCount,
                            aggregatePercent: OfflineActiveTransferPercentage.integerPercent(values))
    }
}
