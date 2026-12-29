#!/usr/bin/env bash
# Capture every root screen in every app language on one simulator, from the DEBUG fixture
# catalog (no server, no credentials, original artwork).
#
# Usage: scripts/capture-localized-screens.sh <iphone|ipad|visionos> <output-dir> [languages]
# The Debug product must already exist in the canonical build/DerivedData-* directory.
# Boots exactly one simulator and shuts it down afterwards.
set -euo pipefail
cd "$(dirname "$0")/.."
platform=${1:?platform}; out=${2:?output directory}; languages=${3:-"en de es fr it pt-BR"}
bundle=fun.meulab.cinefin
case $platform in
  iphone|ipad) app=build/DerivedData-ios-iphone/Build/Products/Debug-iphonesimulator/Labstream.app ;;
  visionos) app=build/DerivedData-visionos/Build/Products/Debug-xrsimulator/Labstream.app ;;
  *) echo "unknown platform: $platform" >&2; exit 2 ;;
esac
sim=${SIMID:-$(scripts/worktree-sim.sh --platform "$platform" id)}
[[ -d $app ]] || { echo "missing product: $app" >&2; exit 2; }
mkdir -p "$out"
trap 'xcrun simctl shutdown "$sim" >/dev/null 2>&1 || true' EXIT
xcrun simctl boot "$sim" 2>/dev/null || true
xcrun simctl bootstatus "$sim" -b >/dev/null
xcrun simctl install "$sim" "$app"
# name:arguments. The first four are the store shots.
screens=(
  "01-home:" "02-movie:--ui-testing-open-item orbit" "03-season:--ui-testing-open-item atlas-s1"
  "04-movie2:--ui-testing-open-item sunrise" "libraries:--ui-testing-destination libraries"
  "search:--ui-testing-destination search" "music:--ui-testing-destination music"
  "offline:--ui-testing-destination offline" "settings:--ui-testing-destination settings"
  "login:LOGIN"
)
for language in $languages; do
  for screen in "${screens[@]}"; do
    name=${screen%%:*}; extra=${screen#*:}
    common=(-AppleLanguages "($language)" -AppleLocale "${language/-/_}" --ui-testing
            --ui-testing-backend jellyfin)
    if [[ $extra == LOGIN ]]; then
      arguments=("${common[@]}")
    else
      # shellcheck disable=SC2206 # simple flag/value words
      arguments=("${common[@]}" --ui-testing-fixture browse --ui-testing-hide-status-bar $extra)
    fi
    xcrun simctl launch --terminate-running-process "$sim" "$bundle" "${arguments[@]}" >/dev/null
    sleep "${SETTLE:-4}"
    xcrun simctl io "$sim" screenshot "$out/$platform-$language-$name.png" >/dev/null 2>&1
  done
done
xcrun simctl terminate "$sim" "$bundle" >/dev/null 2>&1 || true
echo "captured $platform into $out"
