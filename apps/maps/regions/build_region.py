# /// script
# requires-python = ">=3.12"
# dependencies = ["osmium==4.4.0", "pyvalhalla==3.9.1"]
# ///
import argparse
import datetime
import gzip
import hashlib
import json
import shutil
import subprocess
import sys
import tarfile
import time
import urllib.request
from pathlib import Path

import search_index

HERE = Path(__file__).parent
PLANETILER = "https://github.com/onthegomap/planetiler/releases/download/v0.12.0/planetiler_linux_amd64.tar.gz"
PLANETILER_SHA256 = "ded5291e8236268d99f7be7679896e68ab5c3a16196a92dfa0c218b9db9bba1b"
GEOFABRIK = "https://download.geofabrik.de"


def save(url: str, target: Path) -> None:
    request = urllib.request.Request(url, headers={"User-Agent": "moss-region-builder"})
    with urllib.request.urlopen(request, timeout=60) as source, target.open("wb") as sink:
        shutil.copyfileobj(source, sink, 1 << 20)


def fetch(url: str, target: Path, pauses: tuple[int, ...] = (10, 30, 60, 120)) -> Path:
    if target.exists():
        return target
    part = target.with_suffix(".part")
    for pause in pauses:
        try:
            save(url, part)
            return part.rename(target)
        except OSError as error:
            print(f"{url} failed, next try in {pause} s: {error}", flush=True)
            time.sleep(pause)
    save(url, part)
    return part.rename(target)


def run(*command: str | Path) -> None:
    print("+", *command, flush=True)
    subprocess.run([str(part) for part in command], check=True)


def cut_source(region: dict, work: Path) -> Path:
    target = work / f"{region['id']}.osm.pbf"
    if target.exists():
        return target
    parts: list[Path] = []
    for source in region["sources"]:
        name = source.rsplit("/", 1)[-1]
        downloaded = fetch(f"{GEOFABRIK}/{source}-latest.osm.pbf", work / "download" / f"{name}.osm.pbf")
        part = work / f"{region['id']}-{name}.osm.pbf"
        box = ",".join(map(str, region["box"]))
        run("osmium", "extract", "--no-progress", "--strategy=smart", "-b", box, downloaded, "-O", "-o", part)
        parts.append(part)
    run("osmium", "merge", "--no-progress", *parts, "-O", "-o", target)
    return target


def planetiler(work: Path) -> Path:
    archive = fetch(PLANETILER, work / "download" / "planetiler.tar.gz")
    if hashlib.sha256(archive.read_bytes()).hexdigest() != PLANETILER_SHA256:
        raise ValueError("planetiler.tar.gz is not the expected file")
    with tarfile.open(archive) as files:
        files.extract("planetiler", work, filter="data")
    return (work / "planetiler").resolve()


def build_map(region: dict, source: Path, work: Path, target: Path, memory: str) -> None:
    options = {
        "osm-path": source.resolve(),
        "output": target.resolve(),
        "bounds": ",".join(map(str, region["box"])),
        "download-dir": (work / "download").resolve(),
        "tmpdir": (work / "tmp").resolve(),
        "languages": "de,en",
        "maxzoom": 14,
    }
    run(planetiler(work), f"--memory={memory}", "--download", "--force", *(f"--{key}={value}" for key, value in options.items()))


def valhalla(command: str, *options: str | Path) -> None:
    run(Path(sys.executable).parent / command, *options)


def build_routing(source: Path, work: Path, target: Path) -> None:
    from valhalla.config import get_config

    tiles = (work / "tiles").resolve()
    shutil.rmtree(tiles, ignore_errors=True)
    tiles.mkdir(parents=True)
    target.touch()
    settings = get_config(tile_extract=str(target.resolve()), tile_dir=str(tiles), verbose=False)
    target.unlink()
    config = work / "valhalla.json"
    config.write_text(json.dumps(settings))
    valhalla("valhalla_build_tiles", "-c", config, source)
    valhalla("valhalla_build_extract", "-c", config, "-O")


def pack(source: Path, target: Path) -> Path:
    with source.open("rb") as raw, target.open("wb") as sink, gzip.GzipFile("", "wb", 9, sink, 0) as packed:
        shutil.copyfileobj(raw, packed, 1 << 20)
    return target


def describe(path: Path, unpacked: int) -> dict:
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    return {"file": path.name, "size": path.stat().st_size, "unpacked": unpacked, "sha256": digest}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("region")
    parser.add_argument("--work", type=Path, default=Path("build/geo"))
    parser.add_argument("--memory", default="3g")
    options = parser.parse_args()
    region = next(entry for entry in json.loads((HERE / "regions.json").read_text()) if entry["id"] == options.region)
    work, output = options.work, options.work / "out"
    for folder in (work / "download", work / "tmp", output):
        folder.mkdir(parents=True, exist_ok=True)
    source = cut_source(region, work)
    version = datetime.date.today().isoformat()
    name = f"{region['id']}-{version}"
    search, routing, tiles = work / f"{name}.db", work / f"{name}.tar", output / f"{name}.pmtiles"
    print(search_index.build(source, tuple(region["box"]), search), "places", flush=True)
    build_routing(source, work, routing)
    build_map(region, source, work, tiles, options.memory)
    files = {
        "map": describe(tiles, tiles.stat().st_size),
        "search": describe(pack(search, output / f"{name}.db.gz"), search.stat().st_size),
        "routing": describe(pack(routing, output / f"{name}.tar.gz"), routing.stat().st_size),
    }
    entry = {key: region[key] for key in ("id", "name", "detail", "box")}
    dated = {**entry, "version": version, "files": files}
    (output / f"{region['id']}.json").write_text(json.dumps(dated, indent=1))
    print(json.dumps(dated, indent=1))


if __name__ == "__main__":
    main()
