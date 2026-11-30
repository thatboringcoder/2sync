# 2sync

Two-way file and folder sync between **Linux** and **Android** using your own **Google Drive** — no third-party servers, plain readable files on Drive, and zero-config defaults.

## How It Works

- **In-place syncing (zero duplicate storage)**: Pick any existing folder on your Linux PC (e.g. `~/Documents`, `~/Notes`, `~/Pictures`) — 2sync watches and syncs it **directly in-place** without copying files into another folder. Only a tiny metadata index (`~/.config/2sync/state.db`) is stored locally.
- **Built-in local Web UI on Linux**: Run `2sync` and open `http://localhost:8384` (Syncthing-style) to upload your OAuth `credentials.json`, sign in with Google, watch live sync status, and click **+ Add Folder** with a visual folder picker — no CLI commands to memorize.
- **Native Android app**: Jetpack Compose UI + `WorkManager` background sync using the exact same 3-way sync protocol.
- **Safe conflict handling**: If a file is edited on both devices at the same time, neither version is lost — the conflicting copy is saved as `<name>.conflict-<device>-<timestamp>.<ext>`.

## Repository Layout

```text
2sync/
├── docs/
│   ├── protocol.md           # Shared 3-way sync specification (Go & Kotlin)
│   └── google-cloud-setup.md # Step-by-step Google Drive OAuth setup guide
├── linux/                    # Go sync engine, daemon & embedded Web UI
└── android/                  # Kotlin + Jetpack Compose Android app
```

## Quick Start (Linux)

1. Follow [docs/google-cloud-setup.md](docs/google-cloud-setup.md) to get your free Google Drive OAuth `credentials.json`.
2. Build and run:
   ```bash
   cd linux
   go build -o 2sync ./cmd/2sync
   ./2sync
   ```
3. Open `http://localhost:8384` in your browser, upload `credentials.json`, click **Sign in with Google**, and click **+ Add Folder** to link any existing folder in-place!

## Quick Start (Android)

1. Follow **Step 5** of [docs/google-cloud-setup.md](docs/google-cloud-setup.md) to register your Android OAuth Client ID (`com.thatboringcoder.twosync` + your debug keystore's `SHA-1` fingerprint).
2. Build and install the APK (or open `android/` in Android Studio):
   ```bash
   cd android
   gradle assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
3. Open **2sync** on your phone → tap **Sign in with Google** → tap **+ Link Folder** to pick any folder on your phone and pair it with your Linux folder under `My Drive/2sync/`.
