"""Per-user KDE integration. Leaves the Go service, updater and Drive data intact."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import shutil
import update

src = Path(__file__).resolve().parent
data = Path(os.getenv("XDG_DATA_HOME") or Path.home()/".local/share")
base = Path.home()/".local/lib/2sync-kde"
exe = base/"current"/"2sync-kde"
apps = data/"applications"
menu = data/"kio/servicemenus"
mime = data/"mime"
desktop = apps/"2sync.desktop"
backup = base/"original.desktop"
units = Path(os.getenv("XDG_CONFIG_HOME") or Path.home()/".config")/"systemd/user"
kind = "application/x-2sync-drive"
marker = "# 2sync KDE managed file"
quoted = '"' + str(exe).replace("%","%%").replace('"','\\"').replace("$","\\$").replace("`","\\`") + '"'


def service(mimes, actions, exclude=None):
    body = f"""[Desktop Entry]
{marker}
Type=Service
MimeType={mimes};
X-KDE-Protocol=file
X-KDE-MaxNumberOfUrls=1
X-KDE-Priority=TopLevel
X-KDE-Submenu=Miralier
Icon=miralier
Actions={';'.join(a[0] for a in actions)};
"""
    if exclude:
        body += f"ExcludeServiceTypes={exclude}\n"
    for key, label, icon, cmd in actions:
        body += f"""
[Desktop Action {key}]
Name={label}
Icon={icon}
Exec={quoted} {cmd}
"""
    return body


entries = {
    units/"2sync-kde-update.service": f"""[Unit]
{marker}
Description=Update Miralier desktop integration

[Service]
Type=oneshot
ExecStart=/usr/bin/python3 -B -E -s %h/.local/lib/2sync-kde/current/update.py
TimeoutStartSec=5min
UMask=0077
""",
    units/update.TIMER: f"""[Unit]
{marker}
Description=Check for Miralier desktop integration updates daily

[Timer]
OnCalendar=daily
Persistent=true
RandomizedDelaySec=15min

[Install]
WantedBy=timers.target
""",
    desktop: f"""[Desktop Entry]
{marker}
Type=Application
Name=Miralier
GenericName=Google Drive sync
Comment=Stream Drive files, keep offline copies and sync folders
Categories=Utility;FileTools;
Terminal=false
Icon=miralier
Exec={quoted}
Actions=saveLink;library;

[Desktop Action saveLink]
Name=Save link to Drive…
Icon=insert-link
Exec={quoted} --url

[Desktop Action library]
Name=Open Miralier Drive
Icon=folder-remote
Exec=dolphin "{Path.home()}/2sync Drive"
""",
    apps/"2sync-link.desktop": f"""[Desktop Entry]
{marker}
Type=Application
Name=Miralier Drive file
Exec={quoted} --open %f
Icon=folder-remote
NoDisplay=true
Terminal=false
MimeType={kind};
""",
    menu/"2sync-folder.desktop": service("inode/directory",[
        ("uploadFolder","Upload folder to Drive…","folder-upload","--upload-folder %f"),
        ("sync","Sync this folder","folder-sync","--sync %f"),
        ("url","Save link to Drive…","insert-link","--url"),
        ("app","Open Miralier","miralier","")]),
    menu/"2sync-file.desktop": service("application/octet-stream",[
        ("send","Upload a copy to Drive","go-up","--upload %f")],exclude=kind),
    menu/"2sync-drive.desktop": service(kind,[
        ("open","Open or stream","media-playback-start","--open %f"),
        ("pin","Make available offline","go-down","--pin %f"),
        ("free","Free up space…","drive-harddisk","--free %f")]),
    mime/"packages/2sync-drive.xml": f"""<?xml version="1.0" encoding="UTF-8"?>
<!-- {marker} -->
<mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">
  <mime-type type="{kind}">
    <comment>Miralier Drive shortcut</comment>
    <icon name="folder-remote"/>
    <glob pattern="*.2sync"/>
  </mime-type>
</mime-info>
"""
}


def write(path, content, mode=0o644):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as fp:
        fp.write(content)
    os.chmod(fp.name, mode)
    os.replace(fp.name, path)


def managed(path):
    return path.is_file() and marker.encode() in path.read_bytes()


def switch(directory):
    temp = base/("."+directory.name+".next")
    temp.symlink_to(directory, target_is_directory=True)
    os.replace(temp,base/"current")


def install(upgrade=False):
    first = not (units/update.TIMER).exists()
    if not (Path.home()/".local/bin/2sync").is_file():
        raise SystemExit("Install the Miralier Linux daemon first.")
    for path in entries:
        if path != desktop and path.exists() and not managed(path):
            raise SystemExit(f"Another application owns {path}")
    if desktop.exists() and not managed(desktop) and not backup.exists():
        write(backup,desktop.read_bytes())
    versions = base/"versions"
    versions.mkdir(parents=True,exist_ok=True)
    current = (base/"current").resolve() if (base/"current").is_symlink() else None
    number = update.build(src)
    if upgrade and number <= update.build(base/"current"):
        raise SystemExit("Refusing to downgrade the installed app.")
    staged = Path(tempfile.mkdtemp(prefix=f"build-{number}-",dir=versions))
    try:
        for name in update.RUNTIME:
            content = (src/name).read_bytes() if name!="BUILD" else f"{number}\n".encode()
            write(staged/name,content,0o755 if name=="2sync-kde" else 0o644)
        # Fail before switching if Qt or Python cannot load the new package.
        subprocess.run([sys.executable,"-B","-E","-s","-c","import worker, install"],
                       cwd=staged,check=True,timeout=15)
        subprocess.run([str(staged/"2sync-kde"),"--self-test"],check=True,timeout=15,
                       env=dict(os.environ,QT_QPA_PLATFORM="offscreen"))
        for path, text in entries.items():
            write(path,text.encode(),0o755 if path.parent==menu else 0o644)
        switch(staged)
    except BaseException:
        if (base/"current").resolve()!=staged:
            shutil.rmtree(staged)
        raise
    # Keep the previous build for rollback and any build still running.
    active = {current, staged}
    for path in Path("/proc").glob("[0-9]*/exe"):
        try:
            active.add(path.readlink().parent)
        except OSError:
            pass
    for old in versions.glob("build-*-*"):
        if old not in active and not old.is_symlink() and (old/"BUILD").is_file():
            shutil.rmtree(old,ignore_errors=True)
    subprocess.run(["systemctl","--user","daemon-reload"],check=True)
    if first:
        update.toggle(True)
    (Path.home()/"2sync Drive").mkdir(mode=0o700, exist_ok=True)
    subprocess.run(["desktop-file-validate",str(desktop),str(apps/"2sync-link.desktop")],check=True)


def uninstall():
    if (units/update.TIMER).exists():
        update.toggle(False)
    for path in entries:
        if managed(path):
            if path==desktop and backup.exists():
                write(desktop, backup.read_bytes())
                backup.unlink()
            else:
                path.unlink()
    if (base/"current").is_symlink():
        (base/"current").unlink()
    for folder in (base/"versions").glob("build-*-*"):
        if not folder.is_symlink() and (folder/"BUILD").is_file():
            for name in update.RUNTIME:
                (folder/name).unlink(missing_ok=True)
            if not any(folder.iterdir()):
                folder.rmdir()
    for file in update.RUNTIME:
        (base/file).unlink(missing_ok=True)
    subprocess.run(["systemctl","--user","daemon-reload"],check=True)


if __name__ == "__main__":
    if sys.argv[1:] == ["--uninstall"]:
        uninstall()
    elif sys.argv[1:]==["--upgrade"]:
        install(True)
    elif not sys.argv[1:]:
        install()
    else:
        raise SystemExit("Usage: python3 install.py [--uninstall]")
    for cmd in (["update-mime-database",str(mime)],["update-desktop-database",str(apps)],["kbuildsycoca6"]):
        subprocess.run(cmd,check=True)
