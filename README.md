# Gym Trainer

An Android training journal for adults who want a repeatable routine. Choose a goal, equipment, experience, and 2–5 training days or an optional goal-based preset. Today highlights the schedule, Train shows working sets and progression, Library ranks movements by muscle and gear, Fuel includes meal examples and a calculator, and Progress surfaces workouts and recovery check-ins. No account, analytics, backend or cloud backup. App data is stored on the phone and is lost on uninstall or erase; updating with the same signing key preserves it.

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

Pass `--upgrade-from /path/to/older-debug.apk` to verify that a journal entry survives an in-place upgrade from an older preview build signed with the same local debug key.

Run the Android journal persistence tests on a disposable API 36 emulator with `ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest`. These tests store fixture data in separate preferences, not in the app journal.

## Personal GitHub releases

1. Create a **private** repository using the personal account, suggested `Shubh-Pandiya/gym-trainer`. Import this source (not the preview APK, personal logs, or signing material). Make sure Actions are enabled. No repository, tag, or release is created by the local build.
2. Create **a new dedicated key** outside the source tree. Keep the keystore and its passwords in secure backups under your control; losing the key prevents future APKs from updating existing installations. Never reuse another app’s key, commit a key, or paste passwords into shell history.

   ```sh
   keytool -genkeypair -keystore /secure/path/gym-trainer.jks -storetype JKS \
     -alias gym-trainer -keyalg RSA -keysize 4096 -validity 10000
   ```

3. In that personal repository’s Actions secrets, set `GYM_KEYSTORE_BASE64` (base64 of the keystore file, not encryption), `GYM_STORE_PASSWORD`, `GYM_KEY_ALIAS`, and `GYM_KEY_PASSWORD`. The workflow materializes the keystore only during the build, verifies the signed APK, then uploads it. Restrict tag creation and release workflow edits to trusted contributors.
4. Leave the optional Actions variable `GYM_UPDATE_REPO` unset for private-only distribution. Update `RELEASE_NOTES.md` for each version. Push a tag such as `v1.1.1-build.4`. Each subsequent tag must increase the numeric build code, independent of the human-readable version. The workflow attaches `gym-trainer-4.apk` and publishes the release in the source repository. Do not overwrite previously shipped artifacts.
5. For **private** releases, sign in to personal GitHub in a browser, open the repository’s Releases page, and download the APK. The workflow configures a shortcut to that page in Settings. Android may ask you to permit installs from your browser. Confirm the installation and enter the app normally; Android will preserve logs if the signing key and package match. No GitHub token belongs in the APK. A private GitHub repo by itself does not support anonymous in-app update discovery or APK downloads.

### Optional public APK feed

Only if you explicitly want the APK to be publicly downloadable, create a **separate** public releases repository; private source can remain private. In the private repo, set the Actions variable `GYM_UPDATE_REPO` to that feed’s `owner/repo` before the first opt-in build. For each signed release, manually publish the same stable tag (e.g. `v1.1.1-build.4`) and unchanged signed `gym-trainer-4.apk` in the public feed and make it the latest release. The workflow does not copy anything publicly.

Settings → App updates then checks GitHub’s latest stable release over HTTPS, compares numeric build codes, and verifies GitHub’s asset digest, APK size, package, version and signer before allowing Android to open the installer. The user confirms download and installation; there is no silent update or background polling. GitHub rate limits or missing digests are shown as errors. The private/manual path still works when no public feed is configured.

## Training and data notes

- Start with easy loads and leave reps in reserve. Use the rest timer as a guide rather than a deadline. The app suggests progression only after logged results support it; it does not promise faster results or replace a coach or clinician.
- Tap **Notify** next to the active rest timer if you want to see its countdown and progress in the Android notification shade. The in-app countdown works without notification permission.
- Use the equipment filter and alternatives when a movement does not fit. The app is a text technique guide, not motion analysis or medical advice.
- Food totals are based only on entries with values supplied. The optional education-only calculator doesn't save inputs, set calorie limits, or recommend restricting intake to ineligible users.
- Unfinished sets are saved to the scheduled workout draft. The current week and previous week’s drafts are resumable from Train with the same training settings. Completed history survives plan edits.
- The offline JSON pack in `app/src/main/assets/training/` is versioned as a unit. Preserve exercise IDs and units when editing the pack, so logged workouts and drafts continue to resolve.
