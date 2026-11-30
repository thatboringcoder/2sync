# Google Cloud & OAuth Setup Guide

2sync talks **directly** from your Linux PC and Android phone to **your own Google Drive** — there is no central server. Because of that, you need your own free Google Cloud OAuth credentials (takes ~3 minutes, $0 cost).

---

## Step 1: Create a Google Cloud Project

1. Go to [Google Cloud Console](https://console.cloud.google.com/).
2. Click the project dropdown at the top-left → **New Project**.
3. Name it `2sync` and click **Create**.
4. Make sure `2sync` is selected in the top project dropdown.

## Step 2: Enable the Google Drive API

1. In the left menu, go to **APIs & Services → Library**.
2. Search for **Google Drive API**.
3. Click it and press **Enable**.

## Step 3: Configure OAuth Consent Screen

1. Go to **APIs & Services → OAuth consent screen** (or **Google Auth Platform → Overview**).
2. Choose **External** (for personal Gmail accounts) and click **Create** / **Get Started**.
3. Fill in:
   - **App name**: `2sync`
   - **User support email**: your email
   - **Developer contact email**: your email
4. Under **Audience / Test users**, click **Add Users** and add **your own Gmail address**.
   > Keeping the app in "Testing" mode is completely fine for personal use — you never need Google's app verification!

## Step 4: Create Credentials for Linux (Desktop App)

1. Go to **APIs & Services → Credentials** (or **Google Auth Platform → Clients**).
2. Click **Create Credentials → OAuth client ID**.
3. Application type: **Desktop app**.
4. Name: `2sync-linux`.
5. Click **Create**, then click **Download JSON**.
6. Save the downloaded file as:
   ```text
   ~/.config/2sync/credentials.json
   ```
   *(Or you can upload/paste it right in the 2sync Web UI at `http://localhost:8384`!)*

## Step 5: Create Credentials for Android

Android OAuth doesn't even need a `credentials.json` file! Instead, Google verifies your app automatically by matching its **Package Name** and **SHA-1 certificate fingerprint** in your Google Cloud project.

### 1. Get your Debug Keystore SHA-1 Fingerprint

On the computer where you build the Android APK (or right inside Android Studio), run:

```bash
keytool -list -v \
  -keystore ~/.android/debug.keystore \
  -alias androiddebugkey \
  -storepass android \
  -keypass android | grep SHA1
```

*(If `~/.android/debug.keystore` doesn't exist yet, building the Android app once with `gradle assembleDebug` or in Android Studio automatically generates it.)*

Copy the `SHA1:` value (it looks like `AA:BB:CC:11:22:...`).

### 2. Add the Android OAuth Client ID in Google Cloud Console

1. Open [Google Cloud Console → Credentials](https://console.cloud.google.com/apis/credentials) (in the **same `2sync` project** you used for Linux).
2. Click **+ Create Credentials → OAuth client ID**.
3. Application type: **Android**.
4. Name: `2sync-android`.
5. **Package name**:
   ```text
   com.thatboringcoder.twosync
   ```
6. **SHA-1 certificate fingerprint**: paste the `SHA1` value from step 1.
7. Click **Create** (you don't need to download any JSON file — Google Play Services matches the package name + SHA-1 automatically when you tap **Sign in with Google** inside the app!).
