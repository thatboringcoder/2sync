"""One-way folder copies. Never register folders with the sync daemon."""
import http.client
import os
from pathlib import Path
import stat

import drive


def scan(root, hidden):
    """Snapshot names and sizes before making any changes on Drive."""
    files = {}
    dirs = []
    skipped = 0

    def fail(error):
        raise error

    for directory, children, names, fd in os.fwalk(root, onerror=fail, follow_symlinks=False):
        rel = Path(directory).relative_to(root)
        dirs.append(rel)
        for child in children.copy():
            if ((not hidden and child.startswith(".")) or
                    not stat.S_ISDIR(os.stat(child, dir_fd=fd, follow_symlinks=False).st_mode)):
                children.remove(child)
                skipped += 1
        children.sort()
        for name in sorted(names):
            info = os.stat(name, dir_fd=fd, follow_symlinks=False)
            if (not stat.S_ISREG(info.st_mode) or name.endswith(".2sync") or
                    (not hidden and name.startswith("."))):
                skipped += 1
                continue
            files[rel/name] = info
    if not dirs:
        raise ValueError("Select a folder, not a symbolic link.")
    return dirs, files, skipped


def open_file(root_fd, rel, expected):
    # Reopen each component relative to the chosen folder. If the source changes
    # after the scan, never follow a replacement link to a different location.
    fd = os.dup(root_fd)
    try:
        for part in rel.parts[:-1]:
            nxt = os.open(part, os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=fd)
            os.close(fd)
            fd = nxt
        f = os.open(rel.name, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK, dir_fd=fd)
    finally:
        os.close(fd)
    info = os.fstat(f)
    if (not stat.S_ISREG(info.st_mode) or not os.path.samestat(expected, info)
            or expected.st_size != info.st_size or expected.st_mtime_ns != info.st_mtime_ns):
        os.close(f)
        raise ValueError("File changed since the upload started.")
    return os.fdopen(f, "rb")


def upload(client, root, hidden, report):
    if root.is_symlink() or not root.is_dir() or not root.name:
        raise ValueError("Choose an existing local folder.")
    root = root.resolve(strict=True)
    config = drive.CONFIG.resolve()
    if root.is_relative_to(config) or config.is_relative_to(root):
        raise ValueError("Select a folder that does not contain Miralier account settings.")
    dirs, files, skipped = scan(root, hidden)
    if not files and len(dirs)==1 and skipped:
        raise ValueError("This folder only contains excluded items.")
    total = sum(s.st_size for s in files.values())
    inbox = client.inbox()
    existing = {item["name"] for item in client.items(inbox)}
    name = root.name
    index = 2
    while name in existing:
        name = f"{root.name} ({index})"
        index += 1
    root_fd = os.open(root, os.O_DIRECTORY | os.O_NOFOLLOW)
    copied = done = 0
    parents = {}
    rel = Path(".")
    try:
        for rel in dirs:
            parent = parents[rel.parent] if rel.parts else inbox
            parents[rel] = client.create(rel.name if rel.parts else name, parent)["id"]
        for rel, info in files.items():
            def progress(n, size):
                report(done=done+n, total=total, index=copied+1, count=len(files), file=str(rel))
            progress(0, info.st_size)
            with open_file(root_fd, rel, info) as stream:
                client.upload(stream, rel.name, info.st_size, None, progress, parent=parents[rel.parent])
            done += info.st_size
            copied += 1
    except (OSError, ValueError, KeyError, http.client.HTTPException) as exc:
        raise ValueError(f"Stopped at {rel}. {copied} of {len(files)} files uploaded. "
                         f"Check 2sync Downloads / {name} before retrying. {exc}") from exc
    finally:
        os.close(root_fd)
    return dict(id=parents[Path(".")], inbox=inbox, name=name, files=copied, skipped=skipped,
                folders=len(dirs)-1, size=total)
