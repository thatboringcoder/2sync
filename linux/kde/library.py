"""Dolphin shortcuts are inert IDs. Offline snapshots are never daemon sync roots."""
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import tempfile
from contextlib import contextmanager

from drive import check_id, CONFIG

ROOT = Path.home()/"2sync Drive"
OFFLINE = ROOT/"Offline"
STATE = CONFIG/"kde-library"


def overlaps(a, b):
    a, b = Path(a).resolve(), Path(b).resolve()
    return a.is_relative_to(b) or b.is_relative_to(a)


def prepare():
    for folder in (ROOT, OFFLINE, STATE):
        if folder.is_symlink():
            raise ValueError("The Miralier library cannot be a symbolic link.")
        folder.mkdir(mode=0o700, parents=True, exist_ok=True)
    cfg = json.loads((CONFIG/"config.json").read_text())
    if any(overlaps(f["local_path"], ROOT) for f in cfg.get("folders") or []):
        raise ValueError("Unlink the 2sync Drive library from two-way sync before managing copies.")


@contextmanager
def lock(fid):
    prepare()
    with (STATE/(check_id(fid)+".lock")).open("a") as fp:
        try:
            fcntl.flock(fp, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise ValueError("Another transfer is using this file.")
        yield


def filename(meta):
    name = re.sub(r'[\x00-\x1f/\\\u202a-\u202e\u2066-\u2069]', "_", meta["name"]).lstrip(". ")
    stem, ext = os.path.splitext(name or "File")
    suffix = hashlib.sha256(check_id(meta["id"]).encode()).hexdigest()[:12]
    return stem.encode()[:145].decode(errors="ignore") + f" [{suffix}]" + ext.encode()[:40].decode(errors="ignore")


def paths(meta):
    name = filename(meta)
    return ROOT/(name+".2sync"), OFFLINE/name


def atomic_json(path, doc):
    with tempfile.NamedTemporaryFile("w", dir=path.parent, delete=False) as f:
        try:
            json.dump(doc, f)
            f.flush()
            os.replace(f.name, path)
        finally:
            Path(f.name).unlink(missing_ok=True)


def load(fid):
    path = STATE/(check_id(fid)+".json")
    if path.exists():
        record = json.loads(path.read_text())
        if record["id"] != fid:
            raise ValueError("Invalid shortcut record.")
        return record


def describe(meta):
    link, local = paths(meta)
    ready = local.is_file() and not local.is_symlink() and bool(meta.get("snapshot"))
    return dict(meta, link=str(link), local=str(local) if ready else "")


def library():
    for path in STATE.glob("*.json"):
        meta = load(path.stem)
        if meta:
            yield describe(meta)


def remember(meta):
    fid = check_id(meta["id"])
    old = load(fid)
    # Keep the original display name stable when Drive renames a bookmarked item.
    saved = {k:meta[k] for k in ("name","id","mimeType","size","md5Checksum") if k in meta}
    if old:
        saved["name"] = old["name"]
        if "snapshot" in old:
            saved["snapshot"] = old["snapshot"]
    link, _ = paths(saved)
    if link.is_symlink():
        raise ValueError("Refusing to replace a symbolic link.")
    try:
        with link.open("x") as f:
            json.dump({"id": fid}, f)
    except FileExistsError:
        if not link.is_file() or link.stat().st_size > 1024 or json.loads(link.read_text()) != {"id": fid}:
            raise ValueError("A different file already occupies the shortcut name.")
    atomic_json(STATE/(fid+".json"), saved)
    return saved


def from_path(path):
    p = Path(path)
    if p.is_symlink() or not p.is_file() or p.parent not in (ROOT, OFFLINE):
        raise ValueError("Select a managed Miralier shortcut or offline copy.")
    if p.parent == ROOT and p.stat().st_size < 1024:
        meta = load(json.loads(p.read_text())["id"])
        if meta and paths(meta)[0] == p:
            return meta["id"]
    elif p.parent == OFFLINE:
        for entry in library():
            if entry["local"] == str(p):
                return entry["id"]
    raise ValueError("Unrecognized Miralier item.")


def pin(client, fid, progress):
    with lock(fid):
        meta = remember(client.get(fid))
        _, dst = paths(meta)
        if dst.is_symlink() or dst.exists():
            raise ValueError("An offline file already exists. Open it or free its space first.")
        size = int(meta["size"])
        if not meta.get("md5Checksum"):
            raise ValueError("Drive did not provide a checksum for this file.")
        if shutil.disk_usage(OFFLINE).free < size + 64*1024**2:
            raise ValueError("Insufficient disk space for the offline copy.")
        fp = tempfile.NamedTemporaryFile(dir=OFFLINE, prefix=".partial-", delete=False)
        tmp = Path(fp.name)
        try:
            with fp, client.media(fid) as response:
                if response.status != 200:
                    raise ValueError(f"Download failed (HTTP {response.status}).")
                digest = hashlib.md5()
                while chunk := response.read(1024**2):
                    if fp.tell() + len(chunk) > size:
                        raise ValueError("Drive file changed during the download.")
                    fp.write(chunk)
                    digest.update(chunk)
                    progress(fp.tell(), size)
                if fp.tell() != size or digest.hexdigest() != meta["md5Checksum"]:
                    raise ValueError("Offline copy failed verification. Retry the download.")
                fp.flush()
                os.fsync(fp)
                os.fchmod(fp.fileno(), 0o400)
            meta["snapshot"] = digest.hexdigest()
            atomic_json(STATE/(fid+".json"), meta)
            os.link(tmp, dst)
        finally:
            tmp.unlink(missing_ok=True)
    return str(dst)


def free(client, fid, progress):
    with lock(fid):
        meta = load(fid)
        if not meta or not meta.get("snapshot"):
            raise ValueError("No managed offline copy.")
        remote = client.get(fid)
        if remote.get("md5Checksum") != meta["snapshot"]:
            raise ValueError("The Drive copy changed. Kept your offline version.")
        _, dst = paths(meta)
        if dst.is_symlink() or not dst.is_file():
            raise ValueError("No regular offline file here.")
        before = dst.stat()
        digest = hashlib.md5()
        with dst.open("rb") as fp:
            while chunk := fp.read(1024**2):
                digest.update(chunk)
                progress(fp.tell(), before.st_size)
        after = dst.lstat()
        if (digest.hexdigest() != meta["snapshot"] or not os.path.samestat(before, after)
                or before.st_ctime_ns != after.st_ctime_ns):
            raise ValueError("Local file was modified. Kept your copy.")
        dst.unlink()
        del meta["snapshot"]
        atomic_json(STATE/(fid+".json"), meta)
