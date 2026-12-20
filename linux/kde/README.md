# Miralier for Linux · Desktop integration

A native Qt 6 window and Dolphin actions for the existing Miralier Linux service.
The web dashboard remains available through the original binary. The application
menu opens the native window. Google sign-in uses the default browser and
may finish on the old dashboard. Close that tab once connected.

## Daily use

- **Save link to Drive** takes a direct HTTPS file link. Confirm the filename and extension. The worker streams the file through RAM to **My Drive / 2sync Downloads** in 8 MiB chunks. It uses both download and upload bandwidth. Keep the computer awake and the app open. HTML viewing pages, sign-in pages and streaming sites are unsupported. Retrying after a restart begins a new transfer. Check Drive first to avoid duplicates.
- **Upload file** sends a copy to the same folder. Your original remains on disk. Dolphin also offers this action on a single local file.
- **Upload folder** creates a one-time copy in **My Drive / 2sync Downloads**. Use the toolbar or Dolphin → Miralier → Upload folder to Drive. Nested directories, empty folders and empty files are preserved. Existing names get numbered copies. Turn on **Include hidden files and folders** if needed. Links, special files and Miralier shortcuts are skipped. If interrupted, completed items remain in Drive. Check the partial folder before starting a new copy.
- **My Drive** lists regular files and folders. Double-click audio or video to stream in mpv. Use **Add to Dolphin** for a small shortcut in `~/2sync Drive`. New uploads also get a shortcut. Only saved shortcuts appear here. Google-native documents and shared drives are outside this view.
- In Dolphin, right-click a `.2sync` shortcut and choose **Miralier → Make available offline**. The full read-only file goes into `~/2sync Drive/Offline`. Double-clicking the shortcut prefers that local copy. Offline copies are snapshots. Changes in Drive do not update them automatically.
- **Free up space** on the shortcut or in the app checks both checksums online before removing just the managed copy. If either copy has changed, it keeps the file. Move modified files that you want to preserve elsewhere before making a new snapshot. Keep the managed library outside synced folders.
- To link an existing local folder, right-click it in Dolphin and choose **Miralier → Sync this folder**. Review the first-link confirmation. Subsequent clicks request a sync. **Edits and deletions propagate both ways**. Pause, resume or unlink under **Synced folders**. Unlinking leaves files in both locations.

## Build and installation

Install the upstream Miralier Linux daemon first. Use Plasma 6, Dolphin, Qt 6 Widgets, Python 3.11+, mpv, Make, pkg-config, a C++17 compiler, desktop-file-utils, shared-mime-info and kbuildsycoca6. From this directory run `make check` and `make install` as your desktop user. If you are new to Miralier, follow the [desktop OAuth guide](https://github.com/thatboringcoder/2sync/blob/main/docs/google-cloud-setup.md) and select your Desktop app JSON in the window.

The helper reads the daemon’s existing credential files. Refreshed tokens stay in process memory. An ephemeral loopback HTTP endpoint supports range requests from mpv while playing. No OAuth token goes in the player command. The helper keeps its file records under the 2sync config directory in `kde-library`.

## Updates

**Updates** lets you check now or turn daily automatic installation on or off.
The user timer `2sync-kde-update.timer` runs separately from the background service updater.
It trusts the GitHub repository and its release workflow. Each update verifies the
GitHub SHA-256 digest, expected files and build number, then starts Qt offscreen
before switching to the new build. Reopen the app to use the new version.
Existing windows and transfers stay on their original build. If the public
API rate limit is exhausted, an already signed-in GitHub CLI can fetch public
release metadata. It never sends a GitHub token to the asset downloader.

Pushes to main under `linux/kde/` trigger the KDE workflow. It publishes
`2sync-kde-linux-amd64.zip` in a numbered `kde-N` prerelease. To install a
published build manually, extract the ZIP and run `python3 -B install.py` in that directory.

To restore the saved launcher and remove the add-on, run
`python3 -B ~/.local/lib/2sync-kde/current/install.py --uninstall`.
Your offline files, library, account and daemon remain in place.
