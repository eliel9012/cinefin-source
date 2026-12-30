# Cinelume for Android

Native Jellyfin client for phones and tablets: Kotlin, Jetpack Compose, Media3. It is a port of the
Apple app in this repository and stays under the same GPL-3.0 licence.

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:assembleDebug :app:testDebugUnitTest
python3 tools/i18n.py check
python3 tools/mock_jellyfin.py 8097   # fake server; from an emulator: http://10.0.2.2:8097, password "demo"
```

## Layout

- `core/`: Jellyfin API, session (token encrypted with the Android Keystore), settings, contracts.
- `ui/`: theme, shared components, routes and the shell (bottom bar under 600 dp, side rail above).
- `feature/<area>/`: one folder per area. Areas talk through `core/Contracts.kt` and `ui/shell/Routes.kt`.

## Rules

- No user-visible text in code. Add it with `tools/i18n.py`, always in the six languages
  (en, pt, es, fr, de, it). Each area owns `strings_<area>.xml`; `common` is shared.
- The public name is always Cinelume.
- Never log or put in a URL the access token when a header will do. Send `api.authorization`.
- On `ApiException.Unauthorized` call `app.sessionExpired(api)`.
- Tests and previews use the fake server and invented titles only, never a real server.
