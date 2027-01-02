# Moss

One repo for Leonard's own Android apps (GrapheneOS, Kotlin, Compose, minSdk 29) and the base they share.

## Layout
- `build-logic/`: the plugins `moss.app`, `moss.library` and `moss.compose` (library with UI). SDK versions, signing, lint and shared dependencies live only here.
- `core/ui`: Moss & Night theme and tokens. Every app gets it automatically.
- `core/net`: HTTP with caching and downloads.
- `core/link`: `moss://<app>/<action>?…` links between the apps. A link may open a screen or fill a form, never act without a tap.
- `config/baseline/`: startup profile every app gets.
- `apps/<name>`: one app. Package and application id are `io.github.leonardroepcke.<name>`.
- `scripts/`: device tests, `python3 scripts/test_<name>.py <serial>`.

## New app
Create `apps/<name>/build.gradle.kts` with `plugins { id("moss.app") }`, a manifest and `MainActivity`. Gradle finds the folder by itself. `apps/clock` is the example. Then list it in `apps/store/src/main/assets/apps.json` with the SHA-256 of its signing certificate; for apps in this repo set `tagPrefix` to `<name>-v`.

## Rules
- No comments in code. Max 4 nesting levels, functions fit on one screen, no single-character names except `i`.
- `core/` inside an app is pure and has unit tests. Side effects live in other packages.
- Colours, sizes and type come from `Moss`, `Space` and `Radius`, never raw values. Sentence case, no emoji.
- Something used by two apps moves to `core/`.
- Every bug found gets a regression test. Conventional Commits. Never commit keystores or personal data.

## Speed
- Screens read from local storage, never from the network. Sync runs in the background.
- A tap changes the UI at once; saving happens behind it.
- Prepare the likely next screen; calculate when data changes, not when a screen opens. Heavy work only while charging.
- Measure with a release build, never a debug build.

## Commands
`mise exec -- ./gradlew detekt testDebugUnitTest assembleDebug` with `ANDROID_HOME=~/Android/Sdk`. Test on a headless emulator started with `-read-only`.

Several agents may work at once: run every Gradle call through `scripts/slot.sh build <command>` and every emulator session through `scripts/slot.sh device <command>`. One of each runs at a time, in the order of arrival.

## Release
Map regions are built by the workflow `maps-regions` (input: region id from `apps/maps/regions/regions.json`) and published in the release `maps-regions`.

Push the tag `<name>-v<version>`. CI tests, signs and publishes the APK; the store finds it by itself.

Mosscalc is the exception: its source is private (`~/projects/abacus`). Its APK is built there, signed with the Moss key and uploaded by hand as release `mosscalc-v<version>`.
