"""Copy the playable portion of every Vorbis beat into a new resource pack."""

import argparse
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import subprocess
import tempfile
import zipfile

from install_fideolab import MAX_BATTLE_BEATS, TRACKS, find_ffmpeg


def duration(data, name):
    if len(data) >= 27 and data.startswith(b"OggS"):
        ident = 27 + data[26]
        if data[ident:ident + 7] == b"\x01vorbis":
            rate = int.from_bytes(data[ident + 12:ident + 16], "little")
            page = data.rfind(b"OggS")
            while rate and page > 0:
                # The last page has an EOS flag and ends at the end of the bitstream.
                if page + 27 <= len(data) and data[page + 5] & 4:
                    segments = data[page + 26]
                    end = page + 27 + segments
                    if end + sum(data[page + 27:end]) == len(data):
                        frames = int.from_bytes(data[page + 6:page + 14], "little", signed=True)
                        if frames > 0:
                            return frames / rate
                page = data.rfind(b"OggS", 0, page)
    raise ValueError(f"{name}: expected an Ogg Vorbis recording with an end-of-stream page")


def cut_track(pack, temp, ffmpeg, item):
    name, track = item
    data = pack.read(name)
    min_duration = MAX_BATTLE_BEATS * 60 / track["bpm"]
    cap = min_duration + 2
    length = duration(data, name)
    if length < min_duration:
        raise ValueError(f"{name}: beat ends at {length:.2f} s, needs at least {min_duration:.2f} s")
    if length <= cap:
        return name, None

    source = temp / (track["id"] + "-input.ogg")
    output = temp / (track["id"] + ".ogg")
    source.write_bytes(data)
    subprocess.run([ffmpeg, "-nostdin", "-v", "error", "-i", str(source),
                    "-map", "0:a:0", "-c:a", "copy", "-t", f"{cap:.6f}", str(output)], check=True)
    source.unlink()
    if duration(output.read_bytes(), name) < min_duration:
        raise ValueError(f"{name}: cropped beat is shorter than a full battle")
    return name, output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--ffmpeg")
    args = parser.parse_args()
    if args.source.resolve() == args.output.resolve():
        parser.error("The source and output packs must be different files.")
    try:
        ffmpeg = args.ffmpeg or find_ffmpeg()
    except ValueError as error:
        parser.error(str(error))

    tracks = {f'assets/rapbattle/sounds/stage/{track["id"]}.ogg': track for track in TRACKS}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=args.output.parent) as work, zipfile.ZipFile(args.source) as source:
        temp = Path(work)
        pending = temp / "pack.zip"
        cropped = 0
        with zipfile.ZipFile(pending, "w") as pack, ThreadPoolExecutor(max_workers=4) as workers:
            for name, output in workers.map(lambda item: cut_track(source, temp, ffmpeg, item), tracks.items()):
                if output is None:
                    pack.writestr(name, source.read(name))
                else:
                    pack.write(output, name)
                    output.unlink()
                    cropped += 1
            for entry in source.infolist():
                if not entry.is_dir() and entry.filename not in tracks:
                    pack.writestr(entry, source.read(entry))
        pending.replace(args.output)
    print(f"Cropped {cropped} of {len(tracks)} Vorbis tracks without re-encoding.")


if __name__ == "__main__":
    main()
