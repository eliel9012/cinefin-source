import Foundation

/// The app follows the system (or per-app) language: English, Spanish, or Brazilian
/// Portuguese. Earlier builds pinned `AppleLanguages` to pt-BR in the app's own defaults;
/// that override would keep winning over the per-app language picker, so drop it once.
/// Runs before any localized string is read.
enum AppLanguage {
    private static let migrationKey = "AppLanguage.removedPortuguesePin"

    static func apply() {
        let defaults = UserDefaults.standard
        guard !defaults.bool(forKey: migrationKey) else { return }
        if defaults.persistentDomain(forName: Bundle.main.bundleIdentifier ?? "")?["AppleLanguages"] as? [String] == ["pt-BR"] {
            defaults.removeObject(forKey: "AppleLanguages")
        }
        defaults.set(true, forKey: migrationKey)
    }
}
