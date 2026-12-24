# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

RadioPult is an Android remote control (Kotlin, Jetpack Compose, Material 3, minSdk 26) for Wi-Fi radios with a Frontier Silicon module, as an alternative to the UNDOK app. It talks to the radio directly over the local network. There is one Gradle module, `:app`, package `de.radiopult.app`.

## Commands

Needs JDK 17 and the Android SDK (platform 35), via `JAVA_HOME` and `ANDROID_HOME` or `local.properties`. On Windows use `.\gradlew.bat`.

```
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug           # install on a connected device
./gradlew testDebugUnitTest      # all unit tests
./gradlew testDebugUnitTest --tests "de.radiopult.app.PresetTrackerTest"
./gradlew testDebugUnitTest --tests "de.radiopult.app.ArtworkTest.remoteHostsRequireOptInAndExactMatch"
./gradlew lintDebug              # Android lint (no ktlint or detekt is configured)
adb logcat -s RadioPult          # live radio requests and responses
```

- Debug builds install as a separate app, "RadioPult Test" (`de.radiopult.app.debug`), signed with the checked-in `app/debug.keystore`.
- `assembleRelease` falls back to the debug key unless the `RADIOPULT_KEYSTORE_*` environment variables are set.
- Tests are plain JUnit 4 on the JVM, with no Robolectric, mocking library or instrumented tests. Testable logic is therefore kept in functions and classes free of Android calls (`PresetTracker`, `parseResponses`, `StationName`, `radioImage`). kXML stands in for Android's XML parser.
- CI only runs on release tags and only builds the APK. It does not run tests.

## Architecture

### Talking to the radio (`fsapi/`)

`FsApiClient` is an HTTP/XML client for `http://<host>/fsapi/<OP>/<node>`, built on `HttpURLConnection`. Node names live in `Nodes`. The constraints that shape it:

- The PIN goes with every request. No session is created, because a session would log out other apps on the same radio.
- A mutex serialises requests within one client, as the radios handle parallel requests badly. It covers single requests only, so a multi-step operation can still interleave with others.
- `getAll` batches reads through `GET_MULTIPLE` and falls back to single reads on older radios. Prefer it for several nodes.
- Radios vary widely by model and firmware. A missing node gives `null`, and nullable fields in the UI state usually mean "the radio does not report this". Check for a capability (`has`, `NAV_CAPS`, `PLAY_CAPS`) and hide or explain the control instead of assuming support.
- `FsApiException` carries a string resource, resolved with `describe(context)`. `WrongPinException` is HTTP 403.
- `DebugLog` is what users share in bug reports. It must never contain the PIN, passwords or sign-in form data. A new node with secret values has to match `SECRET_NODES`.

### State and commands

`RadioViewModel` holds nearly all app state as immutable data classes in Compose `mutableStateOf` (`ui`, `browse`, `eq`, `settings`, `bluetooth`), replaced with `copy`. `MultiroomController` is split out but owned by it. The setup wizard has its own `SetupViewModel`.

- While the app is visible, one poller calls `refresh()` about every 2.5 seconds. Commands update `ui` optimistically, send the change, then call `requestRefresh()`. Do not start separate refreshes.
- `CommandGate` rejects reads that overlap a command. There is one each for playback, EQ and settings, all reset with the connection. `refresh()` discards its result if the gate does not accept it or `client` changed while it was reading. Any coroutine that writes state after a suspend call needs the `client === c` check, since the user may have switched radios.
- Use the matching helper for a new action: `command` (playback and general), `presetCommand` (favorites, blocks conflicting actions through `changingPreset`), `browseTask` (lists, cancels the previous one), `eqCommand` or `settingCommand`.
- `connect` changes no state until every read has succeeded, so an attempt can be cancelled. After two failed reads in a row `ui.reconnecting` is set: the values are the last known ones and controls are locked. A missing power state counts as a failed read, not as standby.
- `listFrom` returns long lists in parts (`FsList.next`), and `list` only the first part.
- After a source change or favorites edit the radio may return an old or partial favorites list. `PresetTracker` has it re-read until two reads agree, and can make the radio rebuild it by toggling `NAV_STATE` 0 then 1. That toggle also resets the position in an open station list.
- The radio only lists favorites of its current source. `RememberedFavorites` keeps the last confirmed list per radio and source, so `chooseSource` can show another source (`previewUi`) without switching. The list may be outdated: `playRemembered` switches, reads the real list and only plays a slot with the same name and address.

### Navigation

There is no navigation library. `MainActivity` picks setup, device list or remote from view model state, and `RemoteScreen` switches sub-pages through a private `Page` enum. Sub-pages use the `SubScreen` scaffold, which also shows `vm.notice` as a snackbar.

### Background playback

- `RadioService` is a foreground service for the optional media notification and for keeping phone music playing. It has its own `FsApiClient` and poll loop, separate from the view model, so changes to how playback state is read often belong in both places. Start, refresh and stop it through the companion functions (`attach`, `detach`, `update`).
- `localmusic/LocalPlayer` is a process-wide singleton that owns the queue for phone music. `MusicServer` serves the files over HTTP and `Renderer` tells the radio to fetch them over UPnP. While it is active, play and skip in both the view model and the service go to `LocalPlayer` instead of the radio.

### Artwork and appearance

- `Artwork` separates `Live` (the radio's current image, may change with the song), `Local` (embedded cover of a phone track) and `Logo` (a station's identity). A live image is never saved as a station logo, with one exception: `LearnedLogos` keeps the image of a playing Internet radio favorite if it comes from Frontier's station directory (`isDirectoryLogo`) and `LogoWatch` has seen it settle. It belongs to the external artwork opt-in, and turning that off deletes it.
- `ArtworkStore` is the shared, size-limited loader and cache for Compose and the service. Logos the user picks go in `noBackupFilesDir` and win over learned ones, which are in its `learned-logos` folder. Automatic logos (`AutomaticLogos`, Radio Browser) are only cached, for a week. Album covers (`AlbumArtwork`, MusicBrainz and Cover Art Archive) stay in memory. The player and service share one rate limiter and backoff in `CoverLookup`. MusicBrainz returns 503 both when a device is too fast (then it refuses everything) and when it is overloaded itself. `X-RateLimit-Zone` tells them apart: only `global` and `search` are retried soon. Never send more than one search per second. Do not exclude compilations or live albums in the search query: that drops the studio recording as well, since it is usually on some of them. `musicBrainzGroups` filters releases instead.
- External artwork, automatic logos and automatic album covers are three separate opt-ins, all off by default. The README promises no tracking and direct local control, so any new internet request needs its own opt-in, checked again right before the request.
- A wrong logo is worse than none: ambiguous station matches deliberately fall back to initials.

## Conventions

- Every user-visible string needs an English (`res/values/`) and a German (`res/values-de/`) version. Appearance and artwork strings are in `appearance.xml`, the rest in `strings.xml`.
- Older code comments are in German, newer ones in English. Commit messages are in English.
- The README has parallel English and German sections. Update both, along with the `fastlane/metadata` descriptions in both languages when features change.
- Networking uses platform APIs with no extra libraries. Keep dependencies minimal.
- `docs/evaluation-and-improvements.md` is a review of 1.7.1 with known reliability risks and planned work. Its line links and some findings predate the current code.

## Releases

1. Raise `versionCode` by 1 and set `versionName` in `app/build.gradle.kts`. F-Droid reads the version from there.
2. Optionally add `fastlane/metadata/android/{en-US,de-DE}/changelogs/<versionCode>.txt`, at most 500 characters each.
3. Commit, then push a tag `V<versionName>`. `.github/workflows/release.yml` builds and publishes the APK, and stops if the tag does not match `versionName` or the signing secret is missing.
