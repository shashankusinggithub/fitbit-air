# Move Nudge fork

This fork ([shashankusinggithub/fitbit-air](https://github.com/shashankusinggithub/fitbit-air))
builds Air Relay as **Move Nudge** (`com.movenudge.app`): every Air Relay
feature plus a sitting nudge that reads step data from the Google Health API
and buzzes the Air. Decision record and spec live in the `move-nudge` project
(ADR 0001).

## What differs from upstream

- **Application ID and label:** `com.movenudge.app`, "Move Nudge" (the Google
  Health OAuth client is bound to this ID and the debug signing key).
- **Network:** the app has the `INTERNET` permission, a deliberate departure
  from upstream's offline rule. Only Move Nudge's Google Health poll uses it;
  Air Relay's own code still never touches the network. Upstream text left
  unchanged (to keep merges clean) that is therefore untrue in this fork:
  "No internet access" in `example/lib/demo/setup_page.dart` and
  `about_page.dart`, `PRIVACY.md`, `README.md`, `doc/play-store.md`,
  `android/core/README.md`, and the offline rule in `CLAUDE.md`.
- **Play policy:** `USE_EXACT_ALARM` (polls every 3 minutes through Doze) is
  restricted on Play to alarm and calendar apps. This fork is sideloaded only.
- **New code** (no upstream file depends on it):
  - `engine/`: NudgeEngine and HealthSource, plain Kotlin (`:engine`).
  - `example/android/app/src/main/kotlin/com/movenudge/app/`: sign-in,
    poll service, `BandBuzz`, the `move_nudge` channel.
  - `example/lib/move_nudge/`: the Move Nudge page.

## Hooks into upstream files

Small edits to merge carefully when pulling upstream:

| File | Hook |
| --- | --- |
| `example/android/settings.gradle.kts` | `:engine` include; Kotlin JVM and serialization plugins |
| `example/android/app/build.gradle.kts` | application ID; Move Nudge dependencies |
| `example/android/app/src/main/AndroidManifest.xml` | label; permissions; `NudgeService`, `ConnectActivity` |
| `.../fitbit_air_example/MainActivity.kt` | registers the `move_nudge` channel |
| `.../fitbit_air_example/CalendarRelayService.kt` | `nudgeRing()`, modelled on `findRing()` |
| `example/lib/main.dart` | `MoveNudgeButton` in the AppBar; worker `ring` passes `pulses` |

Upstream's relay rule code is untouched. A nudge's own notification is never
relayed because upstream already keeps the app's own package out of relay
rules (`RelayAppSelection`, `RelayRuleStore.update`).

Each hook is one contiguous block, marked "Move Nudge" where the file allows a
comment. Upstream docs and copy are deliberately not edited.

## Stable keys

`nav-move-nudge` (AppBar button), and on the page `move-nudge-status`,
`move-nudge-connect`, `move-nudge-start`, `move-nudge-stop`,
`move-nudge-test`, `move-nudge-background`, `move-nudge-setting-<key>`
(the four sitting settings), `move-nudge-save`; covered by
`example/test/move_nudge_page_test.dart`.

## Build

Use Flutter 3.47.8 (upstream's pin; 3.50 rejects AGP 9.1.0):

```bash
cd example && flutter build apk --debug
cd android && ./gradlew :engine:test :app:testDebugUnitTest :fitbit_air_core:testDebugUnitTest
```

Debug builds only: the OAuth client is bound to the debug SHA-1.

## Upstream merges

```bash
git fetch upstream && git merge upstream/main
```
