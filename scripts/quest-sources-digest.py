import hashlib
import subprocess
import sys
from pathlib import Path

out = Path(sys.argv[1])
root = Path(subprocess.check_output(["git", "rev-parse", "--show-toplevel"], text=True).strip())
files = [root / "scripts/fetch-proot.sh"]
files += sorted((p for p in (root / "patches/proot").rglob("*") if p.is_file() and not p.name.startswith(".")),
                key=lambda p: p.relative_to(root).as_posix())
digest = hashlib.sha256()
for f in files:
    digest.update(f.read_bytes())
out.write_text(digest.hexdigest(), encoding="utf-8")
print("%s <- %d files" % (out, len(files)))