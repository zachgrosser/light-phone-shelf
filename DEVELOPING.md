# Developing

Written for a Mac with Apple silicon. Windows and Linux should work too, but the emulator script hasn't been tried there.

## Setup

1. Install [Android Studio](https://developer.android.com/studio) and run the setup wizard with the defaults.
2. Clone the repo (Android Studio's welcome screen has **Clone Repository**) and wait for Gradle sync to finish.
3. Light's build needs exactly **Java 17**. In Android Studio go to Settings → Build, Execution, Deployment → Build Tools → Gradle, and under **Gradle JDK** choose Download JDK → 17.

If Android Studio offers to upgrade AGP or Gradle, say no. Light picks those versions.

## Emulator

Light's emulator runs inside a normal Android virtual phone.

Create the virtual phone once in Device Manager: **Medium Phone**, **API 34**, **Android Open Source** (not Google Play), **ARM 64**. Name it `LightPhone` and don't start it yourself. Then:

```bash
scripts/emulator.sh setup LightPhone   # once, takes 15-30 minutes
```

After that, day to day:

```bash
scripts/emulator.sh start      # start the virtual phone
scripts/emulator.sh install    # build Shelf and install it
```

In the emulator, set Settings → Allowed Tools → All Tools so Shelf shows up and can use the camera. Our test builds aren't signed by Light.

To see the Light Flip's smaller screen, run `scripts/emulator.sh screen flip` (and `screen lp3` to go back). For a quicker look, open `ShelfPreviews.kt` in Android Studio and click Split to see every screen at both sizes.

The emulator's camera shows a made-up room, so scanning a real barcode needs a phone. Everything else (search, typing a barcode or ISBN, the other screens) works on the emulator.

MusicBrainz allows one request a second per address and is often busy anyway, so music lookups can take a few seconds. Avoid hammering it with scripts from the same network while testing. UPCitemdb's free plan (film barcodes, and music ones MusicBrainz lacks) allows 100 lookups a day per address, which testing can use up.

Without Light's keyboard app installed, `editText()` falls back to the SDK's own editor, which reports the text a moment before it closes. Shelf waits for it to close (`afterEdit` in `ShelfUi.kt`) before opening the next screen; otherwise the new screen closes along with the editor.

To try the Tool Manager folders without a browser, use `adb` with a debug build:

```bash
adb shell run-as com.zachgrosser.shelf cat files/shared/library/books.csv
```

To import, push a CSV to `/data/local/tmp/`, copy it into `files/shared/import/` with `run-as`, then reopen Shelf.

## Tests

```bash
./gradlew :tool:testDebugUnitTest -DlightSdk.toolOnly=true
```

`-DlightSdk.toolOnly=true` skips Light's example tools, which saves a few minutes.

## Checks on GitHub

Every pull request runs two checks: **Tool** (ours: tests, builds and downloadable APKs) and **PR Check** (Light's, about 12 minutes).

## Putting it on a real phone

Each Tool run on GitHub has debug and release APKs under Artifacts. They're signed with the SDK's development key, so the phone needs Settings → Developer → Allowed tools set to All tools.

There's no official way to install your own APK on LightOS yet. People use the File Manager's Tool Inbox ([unofficial installer](https://github.com/yarosz/lightphone-wifi-install)) or `adb install` over USB. Only install APKs you trust.

## Light's rules

Light's build server only takes `tool/build.gradle.kts`, `tool/lighttool.toml` and `tool/src/main/`. A few things to know:

- Don't write an `AndroidManifest.xml` or set the app id or version in `build.gradle.kts`. Light's plugin makes those from `lighttool.toml`.
- Some Android APIs are blocked, like `Context`, `Intent`, `LocalContext` and reflection. The build will tell you. Use the SDK's versions instead.
- Libraries have to be on Light's allow-list (`plugin/src/main/resources/com/thelightphone/plugin/allowed-dependencies.txt`).
- In `lighttool.toml`, the `id` can never change once submitted, and `serverPackage` must be `com.lightos` when committed.

- For text entry, use `editText()` rather than building your own keyboard screen. It opens Light's system keyboard when the phone has it. Light asked for this in December 2026.

Light's build server has used an older SDK than this repo before (v0.2.0 in October 2026), so a newer SDK feature could break their build. In December 2026 they asked everyone to build on 0.2.14 or newer, which should have closed that gap. If a build fails on their side but not here, check against their version (swap in the tag they name):

```bash
git fetch upstream --tags
git worktree add ../shelf-sdk-check v0.2.15
rm -rf ../shelf-sdk-check/tool && cp -R tool ../shelf-sdk-check/tool
cp local.properties ../shelf-sdk-check/
(cd ../shelf-sdk-check && ./gradlew :tool:assembleRelease -DlightSdk.toolOnly=true -DlightSdk.abiFilters=arm64-v8a)
git worktree remove --force ../shelf-sdk-check
```

## Updating Light's SDK

```bash
git remote add upstream https://github.com/lightphone/light-sdk.git   # once
git checkout main && git pull
git checkout -b sdk-update
git fetch upstream && git merge upstream/main
git push -u origin sdk-update
```

Merge that pull request with **Create a merge commit**, not squash. Otherwise every later SDK update will conflict.
