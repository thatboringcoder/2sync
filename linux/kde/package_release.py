"""Build a flat zip with an explicit list of runtime files."""
from pathlib import Path
import sys
import zipfile
from update import ASSET, PACKAGE

if __name__=="__main__":
    version=int(sys.argv[1])
    if version<=0:
        raise SystemExit("A positive build number is required.")
    with zipfile.ZipFile(ASSET,"w",compression=zipfile.ZIP_DEFLATED) as archive:
        for name in PACKAGE:
            if name=="BUILD":
                archive.writestr(name,f"{version}\n")
            else:
                archive.write(Path(name),name)
