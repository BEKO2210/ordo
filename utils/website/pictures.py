#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Export responsive screenshots with FFmpeg. Reading and checking need only Python."""
import argparse
import hashlib
import json
from pathlib import Path
import struct
import subprocess
from tempfile import TemporaryDirectory

if __package__:
    from .content import ALT, LANGS
else:
    from content import ALT, LANGS

HERE = Path(__file__).resolve().parent
DOCS = HERE.parents[1] / "docs"
TARGET = DOCS / "media/site/screens"
MANIFEST = HERE / "pictures.json"
# Only portrait captures actually used in the site. Never use new/ai.png.
SHOTS = sorted(set(ALT) - {"analysis", "library-albums"})
FORMATS = ("avif", "webp")


def dimensions(path):
    with path.open("rb") as file:
        header = file.read(24)
    if header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
        raise ValueError(f"Not a PNG: {path}")
    w, h = struct.unpack(">II", header[16:])
    if not w or not h:
        raise ValueError(f"Empty PNG: {path}")
    return w, h


def variants(width, height, thumbnail=False):
    """Stop at source pixels or the widest 3x slot, whichever comes first."""
    cap = min(width, 1080)
    sizes = [288, 432, 576, 768, 900]
    if thumbnail:
        sizes.insert(0, 192)
    return [(w, max(1, round(height * w / width)))
            for w in sizes if w < .9 * cap] + [(cap, max(1, round(height * cap / width)))]


def source(lang, shot):
    return DOCS / "screenshots" / lang / "new" / f"{shot}.png"


def outputs(lang, shot):
    return variants(*dimensions(source(lang, shot)), shot in {"gallery", "player-dark", "home-dark", "editor-curves"})


def candidates(prefix, dims, sizes):
    """Keep the preload, both srcsets and the smallest fallback in sync."""
    sources = {fmt: ", ".join(f"{prefix}{w}.{fmt} {w}w" for w, _ in dims)
               for fmt in FORMATS}
    w, h = dims[0]
    return f"{prefix}{w}", sources, sizes, w, h


def encode(original, out, width, height):
    # 4:4:4 keeps coloured antialiased glyphs intact. WebP is the fallback.
    avif = out.suffix == ".avif"
    codec = (["-c:v", "libaom-av1", "-still-picture", "1", "-cpu-used", "5",
              "-crf", "28", "-pix_fmt", "yuv444p"] if avif else
             ["-c:v", "libwebp", "-quality", "84", "-compression_level", "6",
              "-pix_fmt", "yuv420p"])
    subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-i", str(original),
                    "-vf", f"format=rgb24,scale={width}:{height}:flags=lanczos+accurate_rnd",
                    "-frames:v", "1", *codec, str(out)], check=True)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def export(check=False, force=False):
    cache = json.loads(MANIFEST.read_text()) if MANIFEST.exists() else {}
    result = {}
    if not check:
        TARGET.mkdir(parents=True, exist_ok=True)
    for lang in LANGS:
        for shot in SHOTS:
            name = lang + "-" + shot
            original = source(lang, shot)
            checksum = digest(original)
            old = cache.get(name, {})
            updated = force or checksum != old.get("png")
            files = {}
            for w, h in outputs(lang, shot):
                for fmt in FORMATS:
                    dest = TARGET / f"{name}-{w}.{fmt}"
                    valid = dest.is_file() and old.get("files", {}).get(dest.name) == digest(dest)
                    if updated or not valid:
                        if check:
                            print(f"Stale screenshot: {dest.name}")
                            return 1
                        with TemporaryDirectory(dir=TARGET) as tmp:
                            tmp_path = Path(tmp) / dest.name
                            encode(original, tmp_path, w, h)
                            tmp_path.replace(dest)
                    files[dest.name] = digest(dest)
            result[name] = dict(png=checksum, files=files)
    if not check:
        MANIFEST.write_text(json.dumps(result, indent=2) + "\n")
    print(f"{len(result)} sources, {sum(len(s['files']) for s in result.values())} AVIF/WebP files checked.")
    return int(check and result != cache)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="No writes or FFmpeg required")
    mode.add_argument("--force", action="store_true", help="Re-encode even if PNGs are unchanged")
    raise SystemExit(export(**vars(parser.parse_args())))
