# App Store metadata

Product-page text for the Cinelume App Store platform versions (iOS, visionOS, macOS), one plain-text file per
field. `scripts/asc-metadata.py` validates the files (`check`), compares them with App Store
Connect (`diff`), refreshes them (`pull`), and writes reviewed changes back (`push --yes`). The
layout and the managed fields are described at the top of that script.

- Edit the files here and review them in a pull request, then push after merge.
- Review contact details, demo-account credentials, and the review server's address never belong
  in this directory; enter them only in App Store Connect's Sign-In Information. `check` fails on
  review notes containing a URL, hostname, or IP address.
- `review_notes.txt` is the App Review note. Re-check it on clean installs of the exact release
  candidate before submission (see `docs/plans/2026-09-15-store-demo-capture.md`).
- `whats_new.txt` stays empty for the first public version and describes each later update.
- The name and subtitle must not contain other developers' product names (Jellyfin, Plex, Emby):
  App Review rejected upstream's "Plex, Jellyfin & Emby client" under guideline 4.1(c). Name the
  server in the description, keywords and review notes instead. Both fields are shared by every
  platform and lock while any version is in review, so settle them before submitting.
- `macos/review_notes.txt` must keep the network-server entitlement paragraph: upstream was
  rejected under guideline 2.4.5(i) without it.

## Store images

Screenshots live in `appstore/screenshots/<language>/` and one 1920×1080 banner per language in
`appstore/banners/`, for the six app languages (en, pt-BR, de, es, fr, it). App Store Connect has
no banner field on a normal product page: use the banners for the website, social posts and
featuring nominations.

Screenshot sets per language: `iphone63` (App Store Connect's medium Dynamic Island
size, the one its iPhone slot asks for) with `iphone69` kept for the larger slot and the website,
`ipad13`, `mac` and `visionpro`.

1. Build Debug for each platform, then capture with `scripts/capture-localized-screens.sh
   <iphone|ipad|visionos> <out>` and `scripts/capture-localized-mac.sh <out>`. They use the
   built-in fictional catalog, so no server, account or third-party artwork is involved.
2. `scripts/build-store-images.py screenshots <out> …` checks sizes and writes the JPEGs.
3. `scripts/build-store-images.py banners` composes the banners from those JPEGs and the subtitle.

Vision Pro shots 02 and 05 (Cinema mode) are immersive captures and are kept by hand. Never
publish a sign-in capture from a Debug build: it prefills a development server.

## Website

The product, privacy and support pages are built from `appstore/pages/`; `SITE-PROMPT.md` is the
brief for whoever builds them. They must be online before a version is submitted.

When filling App Store Connect by hand, read the language button after picking a language and
before typing: a click in the long language menu can land on a neighbouring entry.
