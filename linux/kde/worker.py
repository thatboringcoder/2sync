"""One JSON request on stdin, progress and final result as newline-delimited JSON."""
import http.client
import json
import mimetypes
import os
from pathlib import Path
import re
import signal
import sys
import time

import drive
import folders
import library
import player
import update
import subprocess
import zipfile


def emit(**values):
    print(json.dumps(values), flush=True)


last = 0
def progress(done, total):
    global last
    if time.monotonic() - last > 0.2 or done == total:
        emit(done=done, total=total)
        last = time.monotonic()


def address():
    cfg = json.loads((drive.CONFIG/"config.json").read_text())
    addr = cfg.get("listen_addr") or "127.0.0.1:8384"
    if not re.fullmatch(r"(localhost|127\.0\.0\.1):\d{1,5}", addr):
        raise ValueError("Use a local Miralier service address.")
    return addr


def daemon(path, data=None, method=None):
    conn = http.client.HTTPConnection(address(), timeout=5)
    try:
        conn.request(method or ("GET" if data is None else "POST"), "/api/"+path,
                     json.dumps(data).encode() if data is not None else None,
                     {"X-2sync-Request":"1","Content-Type":"application/json"})
        with conn.getresponse() as r:
            if not r.getheader("X-2sync"):
                raise ValueError("This port does not belong to Miralier.")
            reply = json.load(r)
            if not 200 <= r.status < 300:
                raise ValueError(reply.get("error","Miralier request failed."))
            return reply
    finally:
        conn.close()


def credentials(path):
    raw = json.loads(Path(path).read_bytes())
    c = raw.get("installed", {})
    if (not c.get("client_id","").endswith(".apps.googleusercontent.com") or
            c.get("auth_uri") not in ("https://accounts.google.com/o/oauth2/auth",
                                     "https://accounts.google.com/o/oauth2/v2/auth") or
            c.get("token_uri") != "https://oauth2.googleapis.com/token" or
            not any(re.match(r"^http://(localhost|127\.0\.0\.1)([:/]|$)", u) for u in c.get("redirect_uris",[]))):
        raise ValueError("Choose the Google Desktop app JSON with a localhost redirect URI. Mobile credentials will not work.")
    return {"installed": c}


def dispatch(req):
    op, arg = req["op"], req.get("arg","")
    if op == "update-info":
        return dict(enabled=update.enabled(), build=update.build(Path(__file__).resolve().parent))
    if op == "toggle-update":
        return update.toggle(arg=="on")
    if op == "update":
        return update.check()
    if op == "status":
        s = daemon("status")
        return dict(auth=s["authenticated"], credentials=s["has_credentials"],
                    folders=s["folders"] or [], authUrl="http://"+address()+"/api/auth/start")
    if op == "credentials":
        raw = credentials(arg)
        if daemon("status")["authenticated"]:
            raise ValueError("Already connected. Replacing this account could affect linked folders.")
        return daemon("credentials", raw)
    if op == "local":
        return list(library.library())
    if op == "resolve":
        return library.describe(library.load(library.from_path(arg)))
    if op == "link":
        path = Path(arg).resolve(strict=True)
        if library.overlaps(path, library.ROOT):
            raise ValueError("Keep offline copies outside two-way sync.")
        if not daemon("status")["authenticated"]:
            raise ValueError("Connect Google Drive in Miralier first.")
        return daemon("folders", {"local_path":str(path)})
    if op in ("pause", "resume", "unlink", "sync"):
        fid = drive.check_id(arg)
        if op == "sync":
            return daemon("sync", {"folder_id":fid})
        if op == "unlink":
            return daemon("folders/"+fid, method="DELETE")
        return daemon("folders/"+fid+"/toggle", {"enabled":op=="resume"})
    if not (drive.CONFIG/"token.json").is_file():
        raise ValueError("Connect your Google account in Miralier first.")
    client = drive.Drive()
    if op == "folder":
        return folders.upload(client, Path(arg), req.get("name")=="hidden", emit)
    if op == "list":
        known = {i["id"]:i for i in library.library()}
        items = []
        for item in client.items(arg):
            saved = known.get(item["id"],{})
            item.update(local=saved.get("local",""), link=saved.get("link",""))
            items.append(item)
        return sorted(items, key=lambda i:(i["mimeType"]!=drive.FOLDER,i["name"].casefold()))
    if op == "pin":
        return library.pin(client, arg, progress)
    if op == "free":
        library.free(client, arg, progress)
        return "Offline copy removed. Drive file kept."
    if op == "play":
        player.play(client, arg)
        return "Playback finished."
    if op == "bookmark":
        meta = client.get(arg)
    elif op == "url":
        with drive.source(arg) as r:
            length = r.getheader("Content-Length")
            meta = client.upload(r, req["name"], int(length) if length else None,
                                 r.headers.get_content_type(), progress)
    elif op == "upload":
        path = Path(arg)
        if not path.is_file() or path.is_symlink() or path.suffix == ".2sync":
            raise ValueError("Select a regular local file.")
        with path.open("rb") as stream:
            meta = client.upload(stream, path.name, os.fstat(stream.fileno()).st_size,
                                 mimetypes.guess_type(path.name)[0], progress)
    else:
        raise ValueError("Unknown action.")
    with library.lock(meta["id"]):
        return library.describe(library.remember(meta))


def main():
    os.umask(0o077)
    def cancel(*_):
        raise SystemExit(1)
    signal.signal(signal.SIGTERM, cancel)
    try:
        emit(result=dispatch(json.loads(sys.stdin.readline())))
    except FileNotFoundError as exc:
        emit(error=f"Missing file or program: {exc.filename}")
    except ConnectionRefusedError:
        emit(error="Cannot connect. Check the Miralier service and your network.")
    except (ValueError, OSError, http.client.HTTPException, KeyError, subprocess.SubprocessError, zipfile.BadZipFile) as exc:
        emit(error=str(exc) or "Transfer failed. Check your connection and sign-in.")


if __name__ == "__main__":
    main()
