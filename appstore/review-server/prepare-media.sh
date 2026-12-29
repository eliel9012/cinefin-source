#!/usr/bin/env bash
# Fill ./media with the review catalog. Run only with the owner's go-ahead: it downloads about
# 160 MB from video.blender.org.
#
#   Movies/  Spring (2019), Wing It! (2023): Blender Foundation, CC BY 4.0, byte-for-byte originals
#            verified against the SHA-256 in scripts/app-review-media-provenance.json.
#            Playback Diagnostics: generated here (gradient video, two tone tracks, English
#            subtitles, three chapters).
#   Shows/   Reviewer Fixtures, Season 1, one generated episode with the same tracks.
#   Music/   Cinelume Test Tones, three generated tracks (synthesized chords, project-owned).
# Everything generated is made by ffmpeg from scratch, so it carries no third-party rights.
set -euo pipefail
cd "$(dirname "$0")"
REPO=$(git rev-parse --show-toplevel)
PROVENANCE="$REPO/scripts/app-review-media-provenance.json"
MEDIA="$PWD/media"
command -v ffmpeg >/dev/null || { echo "ffmpeg is required" >&2; exit 1; }

# Open films: download, verify, place.
python3 -I - "$PROVENANCE" "$MEDIA" <<'PY'
import hashlib, json, os, sys, urllib.request
provenance, media = sys.argv[1], sys.argv[2]
for film in json.load(open(provenance))["openFilms"]:
    dest = os.path.join(media, film["playable"]["relativePath"])
    want = film["source"]["sha256"]
    def digest(path):
        h = hashlib.sha256()
        with open(path, "rb") as f:
            for chunk in iter(lambda: f.read(1 << 20), b""):
                h.update(chunk)
        return h.hexdigest()
    if os.path.exists(dest) and digest(dest) == want:
        print(f"ok      {film['title']}")
        continue
    os.makedirs(os.path.dirname(dest), exist_ok=True)
    part = dest + ".part"
    print(f"fetch   {film['title']} ({film['source']['bytes'] // 1_000_000} MB)")
    urllib.request.urlretrieve(film["source"]["downloadUrl"], part)
    got = digest(part)
    if got != want:
        os.remove(part)
        sys.exit(f"sha256 mismatch for {film['title']}: refusing to keep it")
    os.replace(part, dest)
    print(f"ok      {film['title']}")
PY

# Technical fixture: gradient video, two audio tracks, subtitles, chapters.
make_fixture() {
  local out=$1 title=$2
  [ -f "$out" ] && { echo "ok      $title"; return; }
  mkdir -p "$(dirname "$out")"
  local tmp; tmp=$(mktemp -d)
  cat > "$tmp/subs.srt" <<'SRT'
1
00:00:01,000 --> 00:00:09,000
Opening: primary tone.

2
00:00:11,000 --> 00:00:19,000
Passage: switch the audio track to hear the alternate tone.

3
00:00:21,000 --> 00:00:29,000
Return: seek back to the start.
SRT
  cat > "$tmp/chapters.txt" <<'META'
;FFMETADATA1
[CHAPTER]
TIMEBASE=1/1000
START=0
END=10000
title=Opening
[CHAPTER]
TIMEBASE=1/1000
START=10000
END=20000
title=Passage
[CHAPTER]
TIMEBASE=1/1000
START=20000
END=30000
title=Return
META
  ffmpeg -loglevel error -y \
    -f lavfi -i "gradients=s=1920x1080:d=30:speed=0.02:r=24" \
    -f lavfi -i "sine=frequency=440:duration=30" \
    -f lavfi -i "sine=frequency=660:duration=30" \
    -i "$tmp/subs.srt" -i "$tmp/chapters.txt" \
    -map 0:v -map 1:a -map 2:a -map 3:s -map_metadata 4 -map_chapters 4 \
    -c:v libx264 -pix_fmt yuv420p -profile:v high -c:a aac -b:a 128k -c:s mov_text \
    -metadata title="$title" \
    -metadata:s:a:0 title="Primary Tone" -metadata:s:a:0 handler_name="Primary Tone" -metadata:s:a:0 language=eng \
    -metadata:s:a:1 title="Alternate Tone" -metadata:s:a:1 handler_name="Alternate Tone" -metadata:s:a:1 language=eng \
    -metadata:s:s:0 language=eng -metadata:s:s:0 handler_name="English" -disposition:a:0 default -disposition:s:0 0 \
    -movflags +faststart "$out"
  rm -rf "$tmp"
  echo "made    $title"
}
make_fixture "$MEDIA/Movies/Playback Diagnostics (2026)/Playback Diagnostics (2026).mp4" "Playback Diagnostics"
make_fixture "$MEDIA/Shows/Reviewer Fixtures/Season 01/Reviewer Fixtures S01E01.mp4" "Signal Check"

# Music: three short synthesized tracks with album tags.
ALBUM="$MEDIA/Music/Cinelume/Test Tones"
mkdir -p "$ALBUM"
n=0
for spec in "Morning Chord:261.63:329.63:392.00" "Open Fifths:220.00:329.63:440.00" "Low Drift:130.81:196.00:261.63"; do
  n=$((n + 1))
  IFS=: read -r name a b c <<<"$spec"
  out="$ALBUM/0$n $name.m4a"
  [ -f "$out" ] && { echo "ok      $name"; continue; }
  ffmpeg -loglevel error -y \
    -f lavfi -i "sine=frequency=$a:duration=45" -f lavfi -i "sine=frequency=$b:duration=45" \
    -f lavfi -i "sine=frequency=$c:duration=45" \
    -filter_complex "[0][1][2]amix=inputs=3,afade=t=in:d=3,afade=t=out:st=40:d=5,volume=0.6" \
    -c:a aac -b:a 192k \
    -metadata title="$name" -metadata artist="Cinelume" -metadata album_artist="Cinelume" \
    -metadata album="Test Tones" -metadata track="$n/3" -metadata date=2026 -metadata genre="Ambient" \
    "$out"
  echo "made    $name"
done
echo "media ready in $MEDIA"
