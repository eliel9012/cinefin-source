import Foundation

enum SubtitleAutoSelectMode: String, CaseIterable, Identifiable {
    case manual
    case foreignAudio
    case always

    var id: String { rawValue }

    var label: String {
        switch self {
        case .manual: return String(localized: "Manually Selected")
        case .foreignAudio: return String(localized: "Shown with Foreign Audio")
        case .always: return String(localized: "Always Enabled")
        }
    }

    var help: String {
        switch self {
        case .manual:
            return String(localized: "Subtitles stay off until selected in the player.")
        case .foreignAudio:
            return String(localized: "Subtitles are selected when the audio language is different from your preferred audio language.")
        case .always:
            return String(localized: "Subtitles are selected whenever your preferred subtitle language is available.")
        }
    }
}

enum SubtitleBurnMode: String, CaseIterable, Identifiable {
    case automatic
    case imageFormatsOnly
    case always

    var id: String { rawValue }

    var label: String {
        switch self {
        case .automatic: return String(localized: "Automatic")
        case .imageFormatsOnly: return String(localized: "Only Image Formats")
        case .always: return String(localized: "Always")
        }
    }

    var help: String {
        switch self {
        case .automatic:
            return "Let Plex decide whether subtitles should stay selectable or be burned in."
        case .imageFormatsOnly:
            return String(localized: "Burn image-based subtitles such as PGS or VobSub when Cinelume can identify them.")
        case .always:
            return String(localized: "Burn the selected subtitle stream into the video when a matching stream is known.")
        }
    }
}

struct PlaybackLanguageOption: Identifiable, Hashable {
    let id: String
    let label: String

    static let none = PlaybackLanguageOption(id: "", label: String(localized: "System Default"))

    static let common: [PlaybackLanguageOption] = [
        .none,
        .init(id: "en", label: String(localized: "English")),
        .init(id: "es", label: String(localized: "Spanish")),
        .init(id: "fr", label: String(localized: "French")),
        .init(id: "de", label: String(localized: "German")),
        .init(id: "it", label: String(localized: "Italian")),
        .init(id: "pt", label: String(localized: "Portuguese")),
        .init(id: "ja", label: String(localized: "Japanese")),
        .init(id: "ko", label: String(localized: "Korean")),
        .init(id: "zh", label: String(localized: "Chinese")),
        .init(id: "nl", label: String(localized: "Dutch")),
        .init(id: "sv", label: String(localized: "Swedish")),
        .init(id: "no", label: String(localized: "Norwegian")),
        .init(id: "da", label: String(localized: "Danish")),
        .init(id: "fi", label: String(localized: "Finnish")),
    ]

    static func label(for code: String?) -> String {
        guard let code, !code.isEmpty else { return none.label }
        return common.first { $0.id == code }?.label
            ?? Locale.current.localizedString(forIdentifier: code)
            ?? code
    }
}
