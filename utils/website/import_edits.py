# SPDX-License-Identifier: GPL-3.0-or-later
"""Copy the photographer's complete Tap and Auto exports, without re-encoding."""
import shutil
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from website.edit_tools import FILES, MEDIA, pair_size, read_taps


def finished_image(path):
    end = b"\xff\xd9" if path.suffix == ".jpg" else b"IEND\xaeB\x60\x82"
    if path.stat().st_size < len(end):
        return False
    with path.open("rb") as image:
        image.seek(-len(end), 2)
        return image.read() == end


def import_edits(source, destination):
    """Preflight every supplied set before replacing any published files."""
    ready = []
    for tool in ("cutout", "auto"):
        files = [source / name for name in FILES[tool]]
        if not any(path.exists() for path in files):
            continue
        size = pair_size(files)
        if not size or not all(finished_image(path) for path in files[:2]):
            raise ValueError(f"Missing, unfinished or mismatched images in {FILES[tool]}")
        if tool == "cutout" and not read_taps(files, *size):
            raise ValueError("Check tap-cut.png size and alpha, and both positions in tap-points.json.")
        ready.extend(files)
    for path in ready:
        shutil.copyfile(path, destination / path.name)
    return [path.name for path in ready]


if __name__ == "__main__":
    try:
        names = import_edits(HERE / "material", MEDIA)
    except ValueError as exc:
        sys.exit(str(exc))
    print("Copied " + ", ".join(names) if names else "No new photo exports in utils/website/material/.")
