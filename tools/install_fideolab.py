"""Install credited FIDEOLAB recordings in a Minecraft 1.20.1 profile."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import math
import re
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from urllib.request import getproxies
from urllib.parse import quote
import zipfile


TRACKS = json.loads((Path(__file__).resolve().parents[1] / "src/main/resources/rapbattle/tracks.json").read_text("utf-8"))
PACK = "FIDEOLAB-RapBattle.zip"
MAX_BATTLE_BEATS = 4 + 5 * (16 + 16)  # Count-in and five complete rounds in BattleTimeline.


def find_ffmpeg():
    if ffmpeg := shutil.which("ffmpeg"):
        return ffmpeg
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except (ImportError, RuntimeError) as error:
        raise ValueError("Install FFmpeg or specify --ffmpeg with the executable path.") from error


def enable_pack(profile):
    options = profile / "options.txt"
    lines = options.read_text(encoding="utf-8-sig").splitlines() if options.exists() else []
    prefix = "resourcePacks:"
    index = next((i for i, line in enumerate(lines) if line.startswith(prefix)), len(lines))
    packs = json.loads(lines[index][len(prefix):]) if index < len(lines) else ["vanilla"]
    if "file/" + PACK not in packs:
        packs.append("file/" + PACK)
    lines[index:index + 1] = [prefix + json.dumps(packs, ensure_ascii=False)]
    updated = "\n".join(lines) + "\n"
    if not options.exists() or options.read_text(encoding="utf-8-sig") != updated:
        options.write_text(updated, encoding="utf-8")


def prepare_track(cache, ffmpeg, route, track):
    ident, bpm = track["id"], track["bpm"]
    filename = track["path"].removeprefix("/beats/")
    url = "https://fideolab-recordings-api.fidelityclique.workers.dev/library-beats/v1/" + quote(filename, safe="")
    fingerprint = hashlib.sha256(json.dumps(track).encode()).hexdigest()[:12]
    out = cache / f"{ident}-{fingerprint}.ogg"
    if not out.exists():
        source = cache / f"{ident}.mp3"
        if not source.exists():
            pending = source.with_suffix(".part")
            subprocess.run(["curl", *route, "-fsSL", "--retry", "4", "--retry-all-errors",
                            "--max-time", "120", "-o", str(pending), url], check=True)
            pending.replace(source)
        probe = subprocess.run([ffmpeg, "-hide_banner", "-i", str(source)], stderr=subprocess.PIPE)
        match = re.search(rb"Duration: (\d+):(\d+):([\d.]+)", probe.stderr)
        if not match:
            source.replace(source.with_suffix(".invalid"))
            raise ValueError(f"Undecodable recording: {url}")
        hours, minutes, seconds = map(float, match.groups())
        bar = 240 / bpm
        start = track["drop"] - bar
        length = hours * 3600 + minutes * 60 + seconds - start
        filters = ["aresample=44100"]
        if start < 0:
            filters.append(f"adelay={round(-start * 1000)}:all=1")
        required = MAX_BATTLE_BEATS * 60 / bpm + .1
        if length < required:
            # Repeat whole bars after the count-in and leave the outro intact.
            bars = math.floor((length - .1) / bar) - 1
            if bars < 1:
                raise ValueError(f"Recording too short: {url}")
            loops = math.ceil((required - length) / (bars * bar))
            filters.append(f"aloop=loop={loops}:size={round(44100 * bars * bar)}:start={round(44100 * bar)}")
        pending = out.with_suffix(".part.ogg")
        subprocess.run([ffmpeg, "-nostdin", "-y", "-v", "error", "-ss", str(max(0, start)),
                        "-i", str(source), "-vn", "-af", ",".join(filters), "-c:a", "libvorbis",
                        "-q:a", "3", str(pending)], check=True)
        pending.replace(out)
    print(ident, flush=True)
    return out, dict(id=ident, artist=track["artist"], title=track["title"], bpm=bpm, source=url)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("profile", type=Path, help="Game directory of the Rap Battle installation")
    parser.add_argument("--ffmpeg")
    args = parser.parse_args()
    try:
        ffmpeg = args.ffmpeg or find_ffmpeg()
    except ValueError as error:
        parser.error(str(error))
    pack_dir = args.profile / "resourcepacks"
    pack_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=pack_dir) as work:
        temp = Path(work)
        proxy = getproxies().get("https") or getproxies().get("http")
        route = ["--proxy", proxy] if proxy else []
        cache = args.profile / ".fideolab-cache"
        cache.mkdir(exist_ok=True)
        with ThreadPoolExecutor(max_workers=8) as pool:
            tracks = list(pool.map(lambda track: prepare_track(cache, ffmpeg, route, track), TRACKS))
        sounds = {}
        catalog = []
        with zipfile.ZipFile(temp / PACK, "w") as archive:
            archive.writestr("pack.mcmeta", json.dumps({"pack": {"pack_format": 15,
                             "description": f"{len(tracks)} beats by FIDEOLAB artists"}}))
            for out, track in tracks:
                ident = track["id"]
                archive.write(out, "assets/rapbattle/sounds/stage/" + ident + ".ogg")
                sounds["stage." + ident] = {"sounds": [{"name": "rapbattle:stage/" + ident, "stream": True}]}
                catalog.append(track)
            archive.writestr("assets/rapbattle/sounds.json", json.dumps(sounds))
            archive.writestr("assets/rapbattle/fideolab.json", json.dumps({"tracks": catalog}))
        os.replace(temp / PACK, pack_dir / PACK)
    enable_pack(args.profile)


if __name__ == "__main__":
    main()
