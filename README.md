# 2sync

Two-way file and folder sync between **Linux** and **Android** using your own **Google Drive** — no third-party servers, plain readable files on Drive, and zero-config defaults.

## CachyOS desktop · x86-64

1. Close the old terminal instance of 2sync if it is running. Download **2sync-linux-amd64** from the newest **Linux** build in [Releases](https://github.com/thatboringcoder/2sync/releases). Linux builds are labeled pre-release to keep Android updates separate.
2. In Dolphin, open **Properties → Permissions**, allow execution and double-click the download. This installs 2sync for your account and enables login sync and daily updates. You can delete the downloaded installer afterward.
3. Open **2sync** from the application menu whenever you want. It uses an installed Chromium, Chrome or Brave app window when available and falls back to your default browser. Closing the window leaves sync running.
4. Existing settings in `~/.config/2sync` carry over. On a new setup, choose your [Google OAuth desktop JSON](docs/google-cloud-setup.md), sign in, then select **Link folder**. Use the same Google account when reconnecting.

### Native KDE Plasma 6 app

After installing the Linux service, download **2sync-kde-linux-amd64.zip** from the newest **KDE** build in [Releases](https://github.com/thatboringcoder/2sync/releases). Extract the ZIP and run `python3 -B install.py` from that directory. Open **2sync** from the application menu. Use **Upload folder** to copy a directory once, or **Sync this folder** in Dolphin for two-way sync. The **Updates** panel controls daily KDE updates. See the [KDE guide](linux/kde/README.md) for dependencies and offline files.

### Where your data goes

Link existing directories such as Documents or Notes. 2sync watches each in place and checks Drive every 30 seconds by default. There is no second local sync tree. Downloads temporarily need room for the changed file. Changes on your phone download into the linked folder. Conflicting edits can produce a separate conflict file. **Deletions propagate both ways.** Unlinking keeps files on both sides. Pause before unmounting removable storage, especially if the mount point stays visible as an empty directory.

The app keeps an index, recent events, settings and OAuth tokens in its configuration directory. The binary lives at `~/.local/bin/2sync`. The installer manages the matching launcher and the 2sync user units, replacing earlier versions of those files. Requires systemd user services and a desktop session.

### Updates and development

Linux changes on main run tests and publish a numbered build through GitHub Actions. The user timer checks GitHub Releases daily, verifies the asset against GitHub's SHA-256 digest and replaces the binary atomically before restarting the service. This trusts the repository and its release workflow. Disable **2sync-update.timer** in your user service manager to opt out. Disable **2sync.service** there to stop login sync.

For development, run `go test ./...` then `go run ./cmd/2sync serve` from `linux/` and open http://127.0.0.1:8384. Development builds do not install themselves automatically.

## Quick Start (Android)

![2sync adaptive and themed launcher icons](docs/android-icon.svg)

Open **Folders** to browse linked files. Tap the menu beside a folder to sync, pause, resume or unlink it. **Activity** groups transfers by date. **Settings** contains your account, network preferences and app updates.

Download **2sync.apk** from [Android releases](https://github.com/thatboringcoder/2sync/releases) starting with v1.3.0. Allow Android to install the APK and sign in using the same Google account as on Linux. Pair each phone folder with its existing Drive folder. Verify one folder first.

**Migrating from 1.2.0 or earlier** — the old signing key was lost. Finish pending syncs, back up local files separately and record folder pairings and settings. Wait for the new release before uninstalling. After uninstalling, install the new APK and grant folder access again. Uninstalling clears app data. Future releases signed with the same new key can update in place.

## Android release setup for the maintainer

On CachyOS, install a JDK and GitHub CLI if needed with `sudo pacman -S --needed jdk17-openjdk github-cli`. From a current checkout run `bash android/setup-signing.sh`. You can also download the script separately and run it with Bash.

1. Save the password in a password manager. Back up `~/.local/share/2sync-signing/2sync.p12` on separate storage. Restore this file before rerunning on a new laptop.
2. Register the printed SHA-1 with [Google Cloud](docs/google-cloud-setup.md#step-5-create-credentials-for-android). Leave the desktop credentials alone.
3. Confirm the prompt to store the encrypted keystore and its password in separate GitHub Actions secrets, register the SHA-256 certificate fingerprint and start a public release. Only allow trusted maintainers to change workflows or push to main. A workflow with access to both secrets can use the signing key.
4. For later releases increase both versionCode and versionName in android/app/build.gradle.kts on main. The Android release workflow builds, signs, verifies and publishes new versions. Without a registered fingerprint it only tests signing with a disposable key. Existing versions are left untouched. Android still prompts before installing an update.

Debug builds use a different certificate. Keep them on a separate test device or emulator.
