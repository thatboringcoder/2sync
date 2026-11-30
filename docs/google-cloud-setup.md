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

## Step 5: Create Credentials for Android *(for Phase 4)*

When we get to the Android app, we'll add one more OAuth Client ID in the same project:
1. **Create Credentials → OAuth client ID → Android**.
2. Package name: `com.thatboringcoder.twosync`
3. SHA-1 certificate fingerprint: we'll get this from your debug/release keystore with `keytool` (we'll walk through the exact command when we reach Android!).
