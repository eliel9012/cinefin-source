#!/usr/bin/env bash
# Capture the native Mac app in every language from the DEBUG fixture catalog.
# Usage: scripts/capture-localized-mac.sh <output-dir> [languages]
# Windows are 1280x800 points, so a Retina display yields the 2560x1600 App Store size.
set -euo pipefail
cd "$(dirname "$0")/.."
out=${1:?output directory}; languages=${2:-"en de es fr it pt-BR"}
suffix=store-captures
mkdir -p "$out"
scripts/deploy-macos-to-host.sh --bundle-id-suffix "$suffix" >"$out/deploy.log" 2>&1 || { tail -20 "$out/deploy.log" >&2; exit 1; }
app=$(awk -F'app:[[:space:]]+' '/^app:/ {print $2}' "$out/deploy.log" | tail -1)
executable="$app/Contents/MacOS/Cinelume"
windows=$out/.window-id
trap 'pkill -f "^$executable( |$)" 2>/dev/null || true; rm -f "$windows"; scripts/deploy-macos-to-host.sh --bundle-id-suffix "$suffix" --delete >/dev/null 2>&1 || true' EXIT
# Prints the id of the front normal window of a process.
xcrun swiftc -o "$windows" - <<'SWIFT'
import CoreGraphics
import Foundation
let pid = Int32(CommandLine.arguments[1])!
let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as! [[String: Any]]
for entry in list where (entry[kCGWindowOwnerPID as String] as? NSNumber)?.int32Value == pid
    && (entry[kCGWindowLayer as String] as? NSNumber)?.intValue == 0 {
    let bounds = entry[kCGWindowBounds as String] as! [String: Any]
    if ((bounds["Height"] as? NSNumber)?.doubleValue ?? 0) > 300 {
        print((entry[kCGWindowNumber as String] as! NSNumber).intValue)
        break
    }
}
SWIFT
screens=("01-home:--ui-testing-destination home" "02-movie:--ui-testing-destination home --ui-testing-open-item orbit"
  "03-season:--ui-testing-destination home --ui-testing-open-item atlas-s1"
  "04-movie2:--ui-testing-destination home --ui-testing-open-item sunrise"
  "prompt:--ui-testing-destination prompt" "libraries:--ui-testing-destination libraries" "music:--ui-testing-destination music"
  "offline:--ui-testing-destination offline" "settings:--ui-testing-destination settings" "login:LOGIN")
for language in $languages; do
  for screen in "${screens[@]}"; do
    name=${screen%%:*}; extra=${screen#*:}
    pkill -f "^$executable( |$)" 2>/dev/null || true
    sleep 0.5
    arguments=(-AppleLanguages "($language)" -AppleLocale "${language/-/_}" -ApplePersistenceIgnoreState YES
               --ui-testing --ui-testing-backend jellyfin)
    # shellcheck disable=SC2206 # simple flag/value words
    [[ $extra == LOGIN ]] || arguments+=(--ui-testing-fixture browse $extra)
    open -n "$app" --args "${arguments[@]}"
    sleep "${SETTLE:-4}"
    pid=$(pgrep -f "^$executable( |$)" | head -1)
    id=$("$windows" "$pid")
    [[ -n $id ]] || { echo "no window: $language $name" >&2; continue; }
    screencapture -x -o -l"$id" "$out/mac-$language-$name.png"
  done
done
echo "captured mac into $out"
