import Foundation

/// One lyric line. `start` is nil on unsynchronized text; empty text marks an instrumental gap.
public struct LyricsLine: Equatable, Sendable, Codable {
    public let start: TimeInterval?
    public let text: String

    public init(start: TimeInterval?, text: String) {
        self.start = start
        self.text = text
    }
}

public struct LyricsDocument: Equatable, Sendable, Codable {
    public enum Source: String, Sendable, Codable {
        case server
        case lrclib
    }

    public let lines: [LyricsLine]
    public let source: Source
    public let isInstrumental: Bool

    public init(lines: [LyricsLine], source: Source, isInstrumental: Bool = false) {
        self.lines = lines
        self.source = source
        self.isInstrumental = isInstrumental
    }

    public var isSynced: Bool { lines.contains { $0.start != nil } }

    /// The line being sung at `time`, or nil before the first timestamp and on unsynchronized text.
    public func activeLineIndex(at time: TimeInterval) -> Int? {
        lines.lastIndex { line in
            guard let start = line.start else { return false }
            return start <= time
        }
    }

    /// Timestamps win because a wrong highlight is the only way the choice can look broken; between
    /// two documents of the same kind the server's is the one the library owner picked.
    public static func preferred(server: LyricsDocument?, online: LyricsDocument?) -> LyricsDocument? {
        if let server, server.isSynced { return server }
        if let online, online.isSynced { return online }
        return server ?? online
    }
}

/// Parses LRC text: repeated line timestamps, the `offset` tag and word-level `<mm:ss.xx>` tags.
public enum LRCParser {
    public static func parse(_ text: String) -> [LyricsLine] {
        let timestamp = /\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]/
        let wordTimestamp = /<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>/
        let offsetTag = /^\[offset:\s*([+-]?\d+)\s*\]/
        var offset: TimeInterval = 0
        var lines: [LyricsLine] = []
        for rawLine in text.split(whereSeparator: \.isNewline) {
            let line = rawLine.trimmingCharacters(in: .whitespaces)
            if let match = line.prefixMatch(of: offsetTag), let value = Double(match.1) {
                offset = value / 1000
                continue
            }
            var rest = Substring(line)
            var starts: [TimeInterval] = []
            while let match = rest.prefixMatch(of: timestamp) {
                starts.append(seconds(minutes: match.1, seconds: match.2, fraction: match.3))
                rest = rest[match.range.upperBound...]
            }
            guard !starts.isEmpty else { continue }
            let lyric = rest.replacing(wordTimestamp, with: "").trimmingCharacters(in: .whitespaces)
            lines += starts.map { LyricsLine(start: $0, text: lyric) }
        }
        // A positive LRC offset shows the words earlier.
        return lines
            .map { LyricsLine(start: max(0, ($0.start ?? 0) - offset), text: $0.text) }
            .enumerated()
            .sorted { ($0.element.start ?? 0, $0.offset) < ($1.element.start ?? 0, $1.offset) }
            .map(\.element)
    }

    public static func plainLines(_ text: String) -> [LyricsLine] {
        trimBlankEdges(text.components(separatedBy: .newlines).map {
            LyricsLine(start: nil, text: $0.trimmingCharacters(in: .whitespaces))
        })
    }

    static func trimBlankEdges(_ lines: [LyricsLine]) -> [LyricsLine] {
        var slice = lines[...]
        while slice.first?.text.isEmpty == true { slice = slice.dropFirst() }
        while slice.last?.text.isEmpty == true { slice = slice.dropLast() }
        return Array(slice)
    }

    private static func seconds(minutes: Substring, seconds: Substring, fraction: Substring?) -> TimeInterval {
        var value = (Double(minutes) ?? 0) * 60 + (Double(seconds) ?? 0)
        if let fraction { value += Double("0.\(fraction)") ?? 0 }
        return value
    }
}

/// `GET /Audio/{id}/Lyrics`. `Start` is in 100-ns ticks and absent on unsynchronized text.
public enum JellyfinLyrics {
    private struct Payload: Decodable {
        struct Line: Decodable {
            let Text: String?
            let Start: Int64?
        }
        let Lyrics: [Line]?
    }

    public static func document(from data: Data) throws -> LyricsDocument? {
        let lines = try JSONDecoder().decode(Payload.self, from: data).Lyrics ?? []
        // Some providers stamp every line with the same value, which is not synchronization.
        let isSynced = Set(lines.compactMap(\.Start)).count > 1
        let parsed = LRCParser.trimBlankEdges(lines.map { line in
            LyricsLine(start: isSynced ? line.Start.map { TimeInterval($0) / 10_000_000 } : nil,
                       text: (line.Text ?? "").trimmingCharacters(in: .whitespaces))
        })
        return parsed.isEmpty ? nil : LyricsDocument(lines: parsed, source: .server)
    }
}

/// The public LRCLIB catalog (lrclib.net): no key, synced and plain lyrics.
public enum LRCLib {
    public struct Record: Decodable, Equatable, Sendable {
        public let trackName: String?
        public let duration: Double?
        public let instrumental: Bool?
        public let plainLyrics: String?
        public let syncedLyrics: String?

        public init(trackName: String? = nil, duration: Double?, instrumental: Bool? = false,
                    plainLyrics: String?, syncedLyrics: String?) {
            self.trackName = trackName
            self.duration = duration
            self.instrumental = instrumental
            self.plainLyrics = plainLyrics
            self.syncedLyrics = syncedLyrics
        }

        var hasSynced: Bool { syncedLyrics?.isEmpty == false }
        var hasPlain: Bool { plainLyrics?.isEmpty == false }
    }

    /// A different cut drifts out of sync quickly, so timestamps need a close runtime.
    static let syncedDurationTolerance: Double = 3
    static let plainDurationTolerance: Double = 15

    public static func searchURL(track: String, artist: String?) -> URL? {
        var components = URLComponents(string: "https://lrclib.net/api/search")
        components?.queryItems = [URLQueryItem(name: "track_name", value: track)]
            + (artist.map { [URLQueryItem(name: "artist_name", value: $0)] } ?? [])
        return components?.url
    }

    /// Compilation albums credit "Various Artists", which no catalog lists as the performer.
    public static func usableArtist(_ artist: String?) -> String? {
        guard let artist, !artist.isEmpty, artist.lowercased() != "various artists" else { return nil }
        return artist
    }

    public static func bestMatch(in records: [Record], duration: Double?) -> Record? {
        func distance(_ record: Record) -> Double {
            guard let duration, let candidate = record.duration else { return .infinity }
            return abs(candidate - duration)
        }
        guard duration != nil else {
            return records.first(where: \.hasSynced) ?? records.first(where: \.hasPlain)
        }
        let ranked = records.sorted { distance($0) < distance($1) }
        return ranked.first { $0.hasSynced && distance($0) <= syncedDurationTolerance }
            ?? ranked.first { $0.instrumental == true && distance($0) <= syncedDurationTolerance }
            ?? ranked.first { $0.hasPlain && distance($0) <= plainDurationTolerance }
    }

    public static func document(from record: Record) -> LyricsDocument? {
        if record.instrumental == true {
            return LyricsDocument(lines: [], source: .lrclib, isInstrumental: true)
        }
        if let synced = record.syncedLyrics, record.hasSynced {
            let lines = LRCParser.parse(synced)
            if !lines.isEmpty { return LyricsDocument(lines: lines, source: .lrclib) }
        }
        if let plain = record.plainLyrics, record.hasPlain {
            let lines = LRCParser.plainLines(plain)
            if !lines.isEmpty { return LyricsDocument(lines: lines, source: .lrclib) }
        }
        return nil
    }
}
