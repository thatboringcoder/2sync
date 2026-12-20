# Building and releasing Miralier

## Linux updates and development

Linux changes on main run tests and publish a numbered build through GitHub Actions. The user timer checks GitHub Releases daily, verifies the asset against GitHub's SHA-256 digest and replaces the binary atomically before restarting the service. This trusts the repository and its release workflow. Disable **2sync-update.timer** in your user service manager to opt out. Disable **2sync.service** there to stop login sync.

For development, run `go test ./...` then `go run ./cmd/2sync serve` from `linux/` and open http://127.0.0.1:8384. Development builds do not install themselves automatically.

## Android release setup for the maintainer

On CachyOS, install a JDK and GitHub CLI if needed with `sudo pacman -S --needed jdk17-openjdk github-cli`. From a current checkout run `bash android/setup-signing.sh`. You can also download the script separately and run it with Bash.

1. Save the password in a password manager. Back up `~/.local/share/2sync-signing/2sync.p12` on separate storage. Restore this file before rerunning on a new laptop.
2. Register the printed SHA-1 with [Google Cloud](google-cloud-setup.md#step-5-create-credentials-for-android). Leave the desktop credentials alone.
3. Confirm the prompt to store the encrypted keystore and its password in separate GitHub Actions secrets, register the SHA-256 certificate fingerprint and start a public release. Only allow trusted maintainers to change workflows or push to main. A workflow with access to both secrets can use the signing key.
4. For later releases increase both versionCode and versionName in android/app/build.gradle.kts on main. The Android release workflow builds, signs, verifies and publishes new versions. Without a registered fingerprint it only tests signing with a disposable key. Existing versions are left untouched. Android still prompts before installing an update.

Debug builds use a different certificate. Keep them on a separate test device or emulator.
