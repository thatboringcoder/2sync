# 2sync

Two-way file and folder sync between **Linux** and **Android** using your own **Google Drive** — no third-party servers, plain readable files on Drive, and zero-config defaults.

## CachyOS desktop · x86-64

1. Close the old terminal instance of 2sync if it is running. Download **2sync-linux-amd64** from the newest **Linux** build in [Releases](https://github.com/thatboringcoder/2sync/releases). Linux builds are labeled pre-release to keep Android updates separate.
2. In Dolphin, open **Properties → Permissions**, allow execution and double-click the download. This installs 2sync for your account and enables login sync and daily updates. You can delete the downloaded installer afterward.
3. Open **2sync** from the application menu whenever you want. It uses an installed Chromium, Chrome or Brave app window when available and falls back to your default browser. Closing the window leaves sync running.
4. Existing settings in `~/.config/2sync` carry over. On a new setup, choose your [Google OAuth desktop JSON](docs/google-cloud-setup.md), sign in, then select **Link folder**. Use the same Google account when reconnecting.

### Where your data goes

Link existing directories such as Documents or Notes. 2sync watches each in place and checks Drive every 30 seconds by default. There is no second local sync tree. Downloads temporarily need room for the changed file. Changes on your phone download into the linked folder. Conflicting edits can produce a separate conflict file. **Deletions propagate both ways.** Unlinking keeps files on both sides. Pause before unmounting removable storage, especially if the mount point stays visible as an empty directory.

The app keeps an index, recent events, settings and OAuth tokens in its configuration directory. The binary lives at `~/.local/bin/2sync`. The installer manages the matching launcher and the 2sync user units, replacing earlier versions of those files. Requires systemd user services and a desktop session.

### Updates and development

Linux changes on main run tests and publish a numbered build through GitHub Actions. The user timer checks GitHub Releases daily, verifies the asset against GitHub's SHA-256 digest and replaces the binary atomically before restarting the service. This trusts the repository and its release workflow. Disable **2sync-update.timer** in your user service manager to opt out. Disable **2sync.service** there to stop login sync.

For development, run `go test ./...` then `go run ./cmd/2sync serve` from `linux/` and open http://127.0.0.1:8384. Development builds do not install themselves automatically.

## Quick Start (Android)

![2sync adaptive and themed launcher icons](docs/android-icon.svg)

Open **Folders** to browse linked files. Tap the menu beside a folder to sync, pause, resume or unlink it. **Activity** groups transfers by date. **Settings** contains your account, network preferences and app updates.

1. Follow **Step 5** of [docs/google-cloud-setup.md](docs/google-cloud-setup.md) to register your Android OAuth Client ID (`com.thatboringcoder.twosync` + your debug keystore's `SHA-1` fingerprint).
2. Build and install the APK (or open `android/` in Android Studio):
   ```bash
   cd android
   ./gradlew assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
3. Open **2sync** on your phone → tap **Sign in with Google** → tap **Link folder** to pick any folder on your phone and pair it with your Linux folder under `My Drive/2sync/`.

## OTA Self-Updates (Android)

The Android app automatically checks **GitHub Releases** on `thatboringcoder/2sync` for newer versions and lets you download & install updates in one tap (**Settings → App Updates (OTA)**):

1. Bump `versionCode` and `versionName` (e.g. `1.2.0`) in `android/app/build.gradle.kts`.
2. Build the APK on the **same machine / keystore** (`./gradlew assembleDebug`) so your SHA-1 OAuth and in-place Android upgrades stay valid.
3. Publish a GitHub Release tagged `v1.2.0` (e.g. via `gh release create v1.2.0 android/app/build/outputs/apk/debug/app-debug.apk --title "2sync v1.2.0" --notes "Changelog..."`).
4. Open **2sync** on your phone — an **Update Available** banner appears automatically!
