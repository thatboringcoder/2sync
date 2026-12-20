<p align="center"><img src="docs/android-icon.svg" alt="Miralier" width="580"></p>

<h1 align="center">Folder sync for Linux and Android</h1>
<p align="center">Keep selected folders in step through your own Google Drive.</p>

<p align="center"><a href="https://github.com/thatboringcoder/2sync/releases">Downloads</a> · <a href="docs/google-cloud-setup.md">Google sign-in</a> · <a href="#questions">FAQ</a> · <a href="linux/kde/README.md">Linux desktop integration</a></p>

Write a note at your desk, add a line on your phone, and find the edit in the same folder when you get back. Miralier works with the folders you already use. Files travel directly between each device and Google Drive.

> [!IMPORTANT]
> **Changes go both ways, including deletions.** Keep a separate backup. To remove a local copy safely, unlink the folder first and check your files on Drive.

### Your first sync

Start with a folder called **Notes** and one disposable text file. Use the same Google account on both devices.

#### On Linux

1. [Set up Google sign-in](docs/google-cloud-setup.md) and download your Desktop app JSON. If you already have a working connection, keep it.
2. On an x86-64 systemd desktop such as CachyOS, close any old terminal instance. Download **2sync-linux-amd64** from the newest [Linux release](https://github.com/thatboringcoder/2sync/releases). Linux builds appear under pre-releases.
3. In Dolphin, open **Properties → Permissions**, allow execution, then double-click the file. Open Miralier from the application menu. The dashboard uses Chromium, Chrome, Brave or your default browser.
4. Choose the JSON file, sign in and select **Link folder**. Choose **Notes**. Wait for the file to appear in `My Drive/2sync/Notes`.

#### On Android

1. Install **2sync.apk** from the [Android releases](https://github.com/thatboringcoder/2sync/releases). Android may ask you to allow installs from that source. Sign in with the same account.
2. Tap **Add folder** and grant access to an empty local folder. Under **On Google Drive**, select **Notes** and tap **Link and sync**.
3. Open the file, add a line and save. Run **Sync now** on Android, then Linux. Check the new line on your computer before adding more folders.

<details>
<summary><strong>Upgrading from Android 1.2.0 or earlier?</strong></summary>

The old signing key was lost. Finish pending syncs, back up local files separately and record your folder pairs and settings. Confirm a release from 1.3.0 onward is available before uninstalling. Uninstalling clears app data. Install the newer APK and grant folder access again. Later releases signed with that same key can update in place.
</details>

### Search and offline access

In Android **Folders**, tap **Add folder**, choose a folder in phone storage and select **Keep on this device only**. You can browse, search and edit text without signing in. To sync later, sign in and pick **Link to Google Drive** from the folder menu. Changes to linked files sync on the next successful run.

Search from **Folders** to find names across all added folders and subfolders. Inside a folder, tap the magnifying glass to filter that directory. The Linux dashboard searches linked folder names and paths. Press **Ctrl+F** in the Linux desktop integration to search the current view.

### Choose how you use Drive

| I want to… | What to do |
| --- | --- |
| Keep files up to date on both devices | Link the same Drive folder on each device. |
| Save phone storage | Link only the folders you need. Keep large collections in separate top-level folders. |
| Stop syncing temporarily | Open the folder menu and choose **Pause**. Choose **Resume** when ready. |
| Copy a directory once | In [Dolphin](linux/kde/README.md), choose **Upload folder**. The copy goes to `My Drive/2sync Downloads`. |
| Read a Drive file offline in Dolphin | Choose **Make available offline** on a shortcut. The copy is a read-only snapshot. |

## Questions

<details>
<summary><strong>Does my phone download everything?</strong></summary>

Only folders linked on that phone sync. Inside each linked folder, eligible files and subfolders download automatically. Android has no per-subfolder exclusion switch or on-demand mode. For example, put Photos beside Notes and link only Notes. Putting Photos inside Notes would include it.
</details>

<details>
<summary><strong>How do I free space without deleting files from Drive?</strong></summary>

Let transfers finish. On Android, open **Folders → ⋮ → Unlink**. Check the Drive copy before deleting anything locally. Pausing alone is temporary. Changes may propagate when you resume.
</details>

<details>
<summary><strong>Why do I still see 2sync?</strong></summary>

Miralier was previously called 2sync. Existing releases, download filenames, the repository, Linux services and storage paths retain the old name. Keep the Drive folder and configuration directory in place.
</details>

<details>
<summary><strong>My file hasn't appeared. What should I check?</strong></summary>

Confirm the account and Drive folder match. Check both devices are online, the folder is active and Android's Wi-Fi settings allow a transfer. Choose **Sync now** where you made the edit, then on the other device. Check **Activity** for errors. Linux normally checks Drive every 30 seconds. Android background timing depends on your settings and the system scheduler.
</details>

<details>
<summary><strong>What if I edit the same file twice?</strong></summary>

If both devices change a file before syncing, Miralier can save a conflict copy. Compare both versions and keep the changes you need before deleting either.
</details>

<details>
<summary><strong>What stays on my computer?</strong></summary>

Linux uses the linked folders in place. Leave enough space for a temporary copy of a file during download. Settings, OAuth tokens, recent events and the sync index live under `~/.config/2sync` by default. Protect that directory and keep it outside synced folders. Pause sync before unmounting a removable drive.
</details>

<details>
<summary><strong>Can I turn off automatic updates?</strong></summary>

Linux checks GitHub Releases daily. Disable `2sync-update.timer` in the systemd user service manager to opt out. The separate `2sync.service` runs folder sync at login. The desktop integration has an independent **Updates** panel. On Android, use **Settings** to check for updates and confirm installation.
</details>

---

[Build and release](docs/maintainers.md) · [Sync protocol](docs/protocol.md) · [Report a problem](https://github.com/thatboringcoder/2sync/issues)

Miralier’s lettering uses [Allura](https://github.com/googlefonts/allura) by the Allura Project Authors, with a custom gold flourish.
