"""Install credited FIDEOLAB recordings in a Minecraft 1.20.1 profile."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from urllib.request import getproxies
from urllib.parse import quote
import zipfile


TRACKS = [
    ("CYPHER", "Marcell", 90, 8, "CYPHER.mp3"),
    ("LOWKEY", "Marcell", 88, 2, "LOWKEY.mp3"),
    ("CLASH", "Marcell", 92, 8, "CLASH.mp3"),
    ("Lyrics", "HITREVSKY", 81, 8, "Lyrics.mp3"),
    ("Now", "flowtape prod", 93, 8, "Now.mp3"),
    ("Bloodless", "HITREVSKY", 136, 8, "Bloodless.mp3"),
    ("CHAIN", "HITREVSKY", 144, 4, "CHAIN.mp3"),
    ("PEACE", "HITREVSKY", 140, 8, "PEACE.mp3"),
    ("Outbreak", "flowtape prod", 130, 8, "Outbreak.mp3"),
    ("RUNNER", "HITREVSKY", 160, 8, "RUNNER.mp3"),
    ("Anxiety", "HITREVSKY", 162, 8, "Anxiety.mp3"),
    ("Fly", "cekvencia", 170, 8, "Fly.mp3"),
    ("Error", "FancyJprod", 180, 20, "error-180.mp3"),
    ("Last Prayer", "BapLab", 89, 12, "last-prayer-89.mp3"),
    ("Boom Bap 2", "BapLab", 91, 12, "boom-bap-2-91.mp3"),
    ("Reason", "flowtape prod", 100, 4, "Reason.mp3"),
    ("Lighty", "flowtape prod", 101, 4, "Lighty.mp3"),
    ("Crystals", "flowtape prod", 100, 8, "Crystals.mp3"),
    ("Lolikkk", "cekvencia", 90, 4, "Lolikkk.mp3"),
    ("Mavrody", "FRENCO", 93, 8, "Mavrody.mp3"),
    ("Noah", "flowtape prod", 135, 8, "Noah.mp3"),
    ("Membership", "flowtape prod", 145, 8, "Membership.mp3"),
    ("Hope", "devilishchef", 137, 8, "Hope.mp3"),
    ("XOI", "cekvencia", 132, 8, "XOI.mp3"),
    ("Zhoree", "cekvencia", 148, 8, "Zhoree.mp3"),
    ("Buckingham", "FRENCO", 130, 8, "Buckingham.mp3"),
    ("NOTHING", "HITREVSKY", 140, 16, "NOTHING.mp3"),
    ("Roblik", "cekvencia", 167, 4, "Roblik.mp3"),
    ("Sotka", "devilishchef", 157, 4, "Sotka.mp3"),
    ("Nasha Skazka", "FRENCO", 174, 16, "Nasha Skazka.mp3"),
    ("Trill", "tsukuyomi", 175, 16, "Trill.mp3"),
    ("Esquire", "tsukuyomi", 156, 8, "Esquire.mp3"),
]
PACK = "FIDEOLAB-RapBattle.zip"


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


def prepare_track(temp, ffmpeg, route, track):
    title, artist, bpm, intro_bars, filename = track
    ident = title.lower().replace(" ", "_")
    url = "https://fideolab.com/beats/" + quote(filename)
    print(f"{artist} — {title} ({bpm} BPM)", flush=True)
    source = temp / (ident + ".mp3")
    out = temp / (ident + ".ogg")
    subprocess.run(["curl", *route, "--fail", "--location", "--silent", "--show-error",
                    "--retry", "2", "--max-time", "180", "--output", str(source), url], check=True)
    # Keep one bar before the original downbeat for the mod's four-count.
    start = (intro_bars - 1) * 4 * 60 / bpm
    subprocess.run([ffmpeg, "-y", "-v", "error", "-xerror", "-ss", str(start), "-i", str(source), "-vn",
                    "-c:a", "libvorbis", "-q:a", "5", str(out)], check=True)
    return out, dict(id=ident, artist=artist, title=title, bpm=bpm, source=url)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("profile", type=Path, help="Game directory of the Rap Battle installation")
    parser.add_argument("--ffmpeg", default=shutil.which("ffmpeg"))
    args = parser.parse_args()
    ffmpeg = args.ffmpeg
    if not ffmpeg:
        try:
            import imageio_ffmpeg
            ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
        except ImportError:
            parser.error("Install ffmpeg or specify --ffmpeg with the executable path.")
    pack_dir = args.profile / "resourcepacks"
    pack_dir.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=pack_dir) as work:
        temp = Path(work)
        proxy = getproxies().get("https") or getproxies().get("http")
        route = ["--proxy", proxy] if proxy else []
        with ThreadPoolExecutor(max_workers=4) as pool:
            tracks = list(pool.map(lambda track: prepare_track(temp, ffmpeg, route, track), TRACKS))
        sounds = {}
        catalog = []
        with zipfile.ZipFile(temp / PACK, "w") as archive:
            archive.writestr("pack.mcmeta", json.dumps({"pack": {"pack_format": 15,
                             "description": f"{len(tracks)} beats by FIDEOLAB artists"}}))
            for out, track in tracks:
                ident = track["id"]
                archive.write(out, "assets/rapbattle/sounds/beats/" + ident + ".ogg")
                sounds["beat." + ident] = {"sounds": [{"name": "rapbattle:beats/" + ident, "stream": True}]}
                catalog.append(track)
            archive.writestr("assets/rapbattle/sounds.json", json.dumps(sounds))
            archive.writestr("assets/rapbattle/fideolab.json", json.dumps({"tracks": catalog}))
        os.replace(temp / PACK, pack_dir / PACK)
    enable_pack(args.profile)


if __name__ == "__main__":
    main()
