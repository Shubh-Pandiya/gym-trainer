# Gym Trainer

An Android training journal for adults who want a repeatable routine. Choose a goal, equipment, experience, and 2–5 training days or an optional goal-based preset. Today highlights the schedule, water and a quick no-equipment session, Train shows working sets, a guided follow-along mode with warm-up and cool-down, and progression, Library ranks movements by muscle and gear, Fuel includes meal examples and a calculator, and Progress surfaces a weekly summary, streak, training calendar, personal records, body-log charts, workouts and recovery check-ins. Technique screens include looping form demos (original CC0 artwork in `app/src/main/assets/demos/`). Optional reminders run on-device. No account, analytics, backend or cloud backup. App data is stored on the phone and is lost on uninstall or erase; updating with the same signing key preserves it.

## Build and install locally

Use JDK 21 and Android SDK platform 36/build-tools 36.0.0. Set `ANDROID_HOME` if necessary. Open this directory in Android Studio or run:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Minimum Android 16 (API 36). The supplied preview APK uses a **local debug signer and a separate app ID**. It can be installed alongside production but its journal does not migrate. Start recording data you want to keep only after installing the first production APK.

To build, run tests and lint, then exercise the app and capture screenshots on a disposable English-language API 36 emulator:

```sh
python3 tools/verify_preview.py emulator-5554 /path/to/screenshots
```

The smoke test clears the preview journal on that emulator and creates sample entries. Use a disposable emulator with gesture navigation enabled; the test exercises system back, rotation, notification denial and approval, and large text. If the emulator cannot dispatch edge gestures, pass `--back-key` to verify system back via a key event instead.

Pass `--reboot` to also restart the emulator and confirm reminder alarms are restored. Pass `--upgrade-from /path/to/older-debug.apk` to verify that a journal entry survives an in-place upgrade from an older preview build signed with the same local debug key.

Run the Android journal persistence tests on a disposable API 36 emulator with `ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest`. These tests store fixture data in separate preferences, not in the app journal.

## Personal GitHub releases

Stable APKs are published at [Shubh-Pandiya/gym-trainer Releases](https://github.com/Shubh-Pandiya/gym-trainer/releases/latest). Install the production APK on Android 16 or later. Android may ask you to permit installs from your browser.

**Settings → App updates** checks the public GitHub release without an account or token. The app compares build codes and verifies the download's digest, size, package, version, and signer. Tap to download, then confirm installation in Android. The app does not poll in the background or install silently. An in-place update with the same production signing key keeps your journal.

### Publishing a release

1. Keep the existing production signing key outside the repository, with the key and passwords backed up securely. Never commit signing material or put a GitHub token in the app. Losing the production key prevents in-place updates.
2. Update `RELEASE_NOTES.md` and build a production APK with `./gradlew :app:testDebugUnitTest :app:assembleRelease -PgymVersionName=<version> -PgymVersionCode=<code> -PgymUpdateRepo=Shubh-Pandiya/gym-trainer` (replace the placeholders with the new values). Increase the numeric build code with each release. Sign locally with the production key and verify the APK with `apksigner verify --print-certs`.
3. Push `v<version>-build.<code>` using the personal GitHub account. Attach the signed APK as `gym-trainer-<code>.apk` to a stable GitHub release and mark it latest. For example, release `v1.1.1-build.4` contains `gym-trainer-4.apk`. Do not replace previously shipped artifacts.

The tag-triggered release workflow is disabled while releases are signed locally. If switching to the workflow, it expects the repository variable `GYM_UPDATE_REPO` and signing secrets `GYM_KEYSTORE_BASE64`, `GYM_STORE_PASSWORD`, `GYM_KEY_ALIAS`, and `GYM_KEY_PASSWORD`. Leave the feed unset only for a private build that uses the browser shortcut instead.

## Training and data notes

- Start with easy loads and leave reps in reserve. Use the rest timer as a guide rather than a deadline. The app suggests progression only after logged results support it; it does not promise faster results or replace a coach or clinician.
- Guided mode works out the next set from the saved draft, so pausing, rotating or reopening the app never repeats a logged set. Spoken cues use the device's own text-to-speech engine and are off by default.
- Reminders use exact alarms only if you allow them in system settings. Otherwise Android delivers them within a short window.
- Tap **Notify** next to the active rest timer if you want to see its countdown and progress in the Android notification shade. The in-app countdown works without notification permission.
- Use the equipment filter and alternatives when a movement does not fit. The app is a text technique guide, not motion analysis or medical advice.
- Food totals are based only on entries with values supplied. The optional education-only calculator doesn't save inputs, set calorie limits, or recommend restricting intake to ineligible users.
- Unfinished sets are saved to the scheduled workout draft. The current week and previous week’s drafts are resumable from Train with the same training settings. Completed history survives plan edits.
- The offline JSON pack in `app/src/main/assets/training/` is versioned as a unit. Preserve exercise IDs and units when editing the pack, so logged workouts and drafts continue to resolve.
