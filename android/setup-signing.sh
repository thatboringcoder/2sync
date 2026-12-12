#!/usr/bin/env bash
# Run on your own computer. Keep the encrypted keystore outside the checkout.
set -euo pipefail
set +x
umask 077
repo=thatboringcoder/2sync
dir="$HOME/.local/share/2sync-signing"
key="$dir/2sync.p12"
command -v keytool >/dev/null || { echo 'Install a Java JDK first (CachyOS package jdk17-openjdk).'; exit 1; }
mkdir -p "$dir"
if [[ ! -f "$key" ]]; then
    echo 'Choose a unique keystore password and save it in a password manager.'
    read -rs -p 'New password (at least 16 characters): ' PASS
    echo
    read -rs -p 'Repeat password: ' confirm
    echo
    [[ "$PASS" == "$confirm" && ${#PASS} -ge 16 ]] || { echo 'Passwords must match and have at least 16 characters.'; exit 1; }
    unset confirm
    PASS="$PASS" keytool -genkeypair -alias twosync -storetype PKCS12 -keystore "$key" \
        -keyalg RSA -keysize 3072 -validity 15000 -dname "CN=2sync Android" -storepass:env PASS
else
    echo "Using existing keystore at $key"
    read -rs -p 'Keystore password: ' PASS
    echo
fi
cert=$(PASS="$PASS" keytool -J-Duser.language=en -list -v -alias twosync -keystore "$key" -storepass:env PASS)
sha1=$(awk '/SHA1:/{print $2}' <<<"$cert")
sha256=$(awk '/SHA256:/{print $2}' <<<"$cert" | tr -d ':' | tr A-F a-f)
[[ ${#sha1} == 59 && ${#sha256} == 64 ]] || { echo 'Cannot read certificate.'; exit 1; }
echo "Back up $key off this computer. Keep its password separately."
echo 'Create an Android OAuth client in your existing Google Cloud project at https://console.cloud.google.com/apis/credentials'
echo 'Package: com.thatboringcoder.twosync'
echo "SHA-1: $sha1"
echo 'You can stop and run this script again after registering the client.'
read -r -p 'After backup and OAuth setup, configure GitHub signing and publish the APK? [y/N] ' answer
[[ "$answer" == [yY] ]] || exit 0
command -v gh >/dev/null || { echo 'Install github-cli and rerun this script.'; exit 1; }
export GH_HOST=github.com
gh auth status --hostname github.com >/dev/null 2>&1 || gh auth login --hostname github.com --web
ghcmd() { gh "$@" --repo "$repo"; }
# Refuse to rotate an existing deployment accidentally, even after an OS reinstall.
vars=$(ghcmd variable list --json name,value --jq '.[] | select(.name=="ANDROID_SIGNER_SHA256") | .value')
if [[ -n "$vars" && "$vars" != "$sha256" ]]; then
    echo 'Another signing certificate is registered. Restore your original backup.'
    exit 1
fi
ghcmd variable set ANDROID_SIGNER_SHA256 --body "$sha256"
base64 -w0 "$key" | ghcmd secret set ANDROID_KEYSTORE_BASE64
printf '%s' "$PASS" | ghcmd secret set ANDROID_STORE_PASSWORD
unset PASS
ghcmd workflow run android-release.yml --ref main
echo 'Follow the build at https://github.com/thatboringcoder/2sync/actions/workflows/android-release.yml'
