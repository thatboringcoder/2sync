"""Update the installed native desktop from numbered Miralier desktop integration releases."""
import fcntl
import hashlib
import io
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import tempfile
import urllib.error
from urllib.parse import urlsplit
from urllib.request import Request, HTTPRedirectHandler, build_opener
import zipfile

REPO = "thatboringcoder/2sync"
ASSET = "2sync-kde-linux-amd64.zip"
API = f"https://api.github.com/repos/{REPO}/releases?per_page=100"
BASE = Path.home()/".local/lib/2sync-kde"
TIMER = "2sync-kde-update.timer"
LIMIT = 16 * 1024 * 1024
RUNTIME = ("2sync-kde", "worker.py", "folders.py", "drive.py", "library.py",
           "player.py", "install.py", "update.py", "BUILD")
PACKAGE = (*RUNTIME, "README.md")


def build(directory):
    f = directory/"BUILD"
    return int(f.read_text().strip()) if f.is_file() else 0


def enabled():
    return subprocess.run(["systemctl", "--user", "is-enabled", "--quiet", TIMER],
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0


def toggle(on):
    subprocess.run(["systemctl", "--user", "enable" if on else "disable", "--now", TIMER], check=True)
    return enabled()


def select(releases, current):
    latest = None
    for release in releases:
        tag = release.get("tag_name", "")
        if not re.fullmatch("kde-[1-9][0-9]{0,11}",tag) or release.get("draft"):
            continue
        version = int(tag[4:])
        if version <= current:
            continue
        url = f"https://github.com/{REPO}/releases/download/{tag}/{ASSET}"
        for asset in release.get("assets", []):
            if asset.get("name") == ASSET and asset.get("browser_download_url") == url:
                latest = (version, url, asset.get("digest") or "")
                current = version
    if latest and not re.fullmatch("sha256:[0-9a-f]{64}",latest[2]):
        raise ValueError("Missing GitHub release checksum. Update refused.")
    return latest


class HTTPSRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        target = urlsplit(newurl)
        if target.scheme != "https" or target.netloc not in {
                "github.com","release-assets.githubusercontent.com","objects.githubusercontent.com"}:
            raise ValueError("Unexpected release download destination.")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(url):
    request = Request(url, headers={"User-Agent":"2sync-KDE-updater"})
    with build_opener(HTTPSRedirect()).open(request,timeout=45) as response:
        data = response.read(LIMIT+1)
        if len(data)>LIMIT:
            raise ValueError("Release response too large.")
        return data


def releases():
    try:
        return json.loads(fetch(API))
    except urllib.error.HTTPError as exc:
        # Never pass credentials to the downloader. Use the signed-in GitHub
        # CLI for public metadata only when anonymous API requests run out.
        if exc.code != 429 and not (exc.code == 403 and exc.headers.get("X-RateLimit-Remaining") == "0"):
            raise
        exc.close()
    try:
        reply = subprocess.run(
            ["/usr/bin/gh", "api", "--hostname", "github.com", f"repos/{REPO}/releases?per_page=100"],
            env=dict(os.environ, GH_PROMPT_DISABLED="1"), stdin=subprocess.DEVNULL,
            stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=60, check=True)
    except (OSError, subprocess.SubprocessError) as exc:
        raise ValueError("GitHub rate limit reached. Try again later. Installed build unchanged.") from exc
    if len(reply.stdout) > LIMIT:
        raise ValueError("Release response too large.")
    return json.loads(reply.stdout)


def unpack(payload, version, digest, target):
    if "sha256:"+hashlib.sha256(payload).hexdigest()!=digest:
        raise ValueError("Release checksum mismatch. Kept installed version.")
    with zipfile.ZipFile(io.BytesIO(payload)) as archive:
        if sorted(archive.namelist()) != sorted(PACKAGE):
            raise ValueError("Unexpected release contents.")
        if sum(z.file_size for z in archive.infolist())>LIMIT:
            raise ValueError("Unpacked release too large.")
        if archive.read("BUILD") != f"{version}\n".encode():
            raise ValueError("Release version mismatch.")
        for name in PACKAGE:
            if stat.S_ISLNK(archive.getinfo(name).external_attr >> 16):
                raise ValueError("Invalid release entry.")
            (target/name).write_bytes(archive.read(name))
        (target/"2sync-kde").chmod(0o755)


def check():
    BASE.mkdir(parents=True,exist_ok=True)
    with (BASE/"update.lock").open("a") as lock:
        try:
            fcntl.flock(lock,fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return "An update check is already running."
        current=build(BASE/"current")
        release=select(releases(), current)
        if not release:
            return f"Desktop integration build {current} is up to date." if current else "No numbered desktop integration release available yet."
        version, url, digest = release
        with tempfile.TemporaryDirectory(dir=BASE) as tmp:
            folder = Path(tmp)
            unpack(fetch(url), version, digest, folder)
            subprocess.run([sys.executable, "-B","-E","-s", str(folder/"install.py"), "--upgrade"],
                           check=True, stdout=subprocess.DEVNULL)
            if build(BASE/"current")!=version:
                raise ValueError("New build did not activate.")
        return f"Installed Desktop integration build {version}. Reopen Miralier to use it."


if __name__=="__main__":
    print(check())
