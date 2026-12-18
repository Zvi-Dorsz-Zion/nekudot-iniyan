"""Prepare the offline database for a build from a clean checkout."""
import hashlib
import json
import os
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import BadZipFile, ZipFile


ROOT = Path(__file__).resolve().parents[1]
DB = ROOT / "app/assets/poi.db"
ARCHIVE = ROOT / "database/poi.db.zip"
REPORT = ROOT / "reports/1.1.2.json"


def verify(path, expected):
    digest = hashlib.sha256()
    with path.open("rb") as src:
        while block := src.read(1024 * 1024):
            digest.update(block)
    if digest.hexdigest() != expected:
        raise SystemExit(f"SHA-256 mismatch for {path}. No existing database was replaced.")


def prepare():
    if os.environ.get("USE_LOCAL_DB") == "1":
        if not DB.is_file() or not DB.stat().st_size:
            raise SystemExit("USE_LOCAL_DB=1 requires an existing app/assets/poi.db")
        print("Using custom app/assets/poi.db without release checksum verification")
        return

    expected = json.loads(REPORT.read_text(encoding="utf-8"))["sha256"]
    size = int(DB.with_name("db_version.txt").read_text(encoding="utf-8").split("|")[1])
    if DB.exists():
        verify(DB, expected)
        if DB.stat().st_size != size:
            raise SystemExit("Database size does not match db_version.txt")
        print("Verified existing app/assets/poi.db")
        return

    # Keep partial files outside assets and publish only a verified database.
    with TemporaryDirectory(dir=ROOT) as folder:
        staged = Path(folder) / "poi.db"
        with ZipFile(ARCHIVE) as archive:
            if archive.namelist() != ["poi.db"] or archive.getinfo("poi.db").file_size != size:
                raise SystemExit("Expected only poi.db matching db_version.txt in database/poi.db.zip")
            with archive.open("poi.db") as src, staged.open("xb") as dst:
                while block := src.read(1024 * 1024):
                    dst.write(block)
        verify(staged, expected)
        # A concurrent build or local edit must never be overwritten.
        if os.name == "nt":
            staged.rename(DB)  # Windows rename fails if the destination exists.
        else:
            DB.hardlink_to(staged)
    print("Extracted and verified app/assets/poi.db")


if __name__ == "__main__":
    try:
        prepare()
    except (BadZipFile, OSError, ValueError, IndexError, KeyError) as error:
        raise SystemExit(f"Cannot prepare poi.db: {error}") from error
