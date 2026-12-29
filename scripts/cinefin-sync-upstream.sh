#!/usr/bin/env bash
# Brings Labstream's new commits into a branch for review. It never touches main and never pushes;
# conflicts stop the merge so they can be resolved by hand.
set -euo pipefail

cd "$(git rev-parse --show-toplevel)"

if [[ -n "$(git status --porcelain)" ]]; then
    echo "Commit or stash your changes first." >&2
    exit 1
fi

git fetch upstream

base=$(git merge-base main upstream/main)
count=$(git rev-list --count "$base..upstream/main")
if [[ "$count" == "0" ]]; then
    echo "Already up to date with upstream."
    exit 0
fi

branch="sync/upstream-$(date +%Y-%m-%d)"
git switch -c "$branch" main

echo "Merging $count upstream commits into $branch."
echo "Files Cinelume changes in the upstream tree, most likely to conflict:"
git diff --name-only "$base" main -- Labstream LabstreamTests PMSKit Labstream.xcodeproj

git merge --no-edit upstream/main

cat <<'EOF'

Merged. Before merging this branch into main:
  1. Build:  xcodebuild build -project Labstream.xcodeproj -scheme Labstream \
                 -destination 'generic/platform=visionOS Simulator' \
                 -derivedDataPath build/DerivedData-visionos CODE_SIGNING_ALLOWED=NO
  2. Test:   swift test --package-path PMSKit --no-parallel --skip 'Live.*ProbeTests'
  3. Check the bundle ID and display name are still fun.meulab.cinefin and Cinelume.
EOF
