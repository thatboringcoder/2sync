[Miralier](../README.md) / Google sign-in

# Connect your Google Drive

On Linux, Miralier needs a **Desktop app** OAuth client to open Google’s sign-in screen and request access to your Drive. Set it up once. If your existing 2sync connection works, continue using it.

> Keep the downloaded JSON and tokens private. Never attach them to an issue or place them inside a synced folder.

## Create your project

1. Open [Google Cloud Console](https://console.cloud.google.com/), choose **New Project** and name it **Miralier**. Select that project.
2. Open the [Google Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com) and choose **Enable**.
3. In **Google Auth Platform**, open **Branding** or **Get started**. Enter Miralier as the app name and supply support and contact emails.
4. For a personal Gmail account, choose **External** under **Audience**. While the project is in testing, add the account you intend to sync under **Test users**.

## Connect Linux

1. Under **Clients**, select **Create client** and choose **Desktop app**. Give it a name such as Miralier Linux.
2. Download the JSON file and select it in the dashboard. The default credentials location is `~/.config/2sync/credentials.json`.
3. Sign in through your browser, review the permissions and return to the dashboard. When you can link a folder, continue with [your first sync](../README.md#your-first-sync).

## Connect Android

Install the signed Android release and choose **Sign in with Google**. Use the same email as on Linux. Android uses Google Play services and the signing identity of the installed APK. Leave the desktop JSON on your computer.

<a id="step-5-create-credentials-for-android"></a>
### If you sign your own APK

Create an **Android** OAuth client in the same project. Use the package name `com.thatboringcoder.twosync` and the SHA-1 fingerprint of the certificate used to sign your build. The maintainer’s [signing instructions](maintainers.md) explain where to find it. Keep the keystore and password private. Debug and release certificates need separate registrations.

## Sign-in questions

**Google says access is blocked.** Check that the exact email you selected is a test user in the project that issued the desktop JSON. Managed accounts may also need administrator approval.

**I signed in last week. Why am I being asked again?** Google can expire refresh tokens after seven days for external apps in testing that request Drive access. Reconnect using the same account. See [Google’s token expiration rules](https://developers.google.com/identity/protocols/oauth2#expiration).

**My own Android build fails to sign in.** Compare the installed APK’s package and certificate fingerprint with the Android OAuth client. A different signing key changes the identity Google sees.
