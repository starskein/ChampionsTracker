#!/usr/bin/env python3
"""
Download lightweight PokéAPI sprite PNGs for all Pokémon in the current Champions pool
into core/designsystem/src/main/assets/icons/species_{speciesId}_{formId}.png.

Uses only Python standard library (zero external dependencies).
"""

from __future__ import annotations

import concurrent.futures
import csv
import io
import urllib.request
from pathlib import Path

SEED_CSV = Path("core/database/src/main/assets/databases/species_seed.csv")
POKEAPI_POKEMON_CSV = "https://raw.githubusercontent.com/PokeAPI/pokeapi/master/data/v2/csv/pokemon.csv"
SPRITE_URL = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/{pid}.png"
HOME_FALLBACK_URL = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/home/{pid}.png"
OUTPUT_DIR = Path("core/designsystem/src/main/assets/icons")


def fetch_bytes(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "PokeChampionsTracker-IconDownloader/1.0"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        return resp.read()


def build_species_to_pokeapi_ids() -> dict[tuple[int, int], int]:
    text = fetch_bytes(POKEAPI_POKEMON_CSV).decode("utf-8")
    rows = list(csv.DictReader(io.StringIO(text)))
    by_species: dict[int, list[dict[str, str]]] = {}
    for r in rows:
        by_species.setdefault(int(r["species_id"]), []).append(r)

    mapping: dict[tuple[int, int], int] = {}
    for sid, entries in by_species.items():
        entries.sort(key=lambda x: (0 if x["is_default"] == "1" else 1, int(x["id"])))
        mapping[(sid, 0)] = int(entries[0]["id"])
        for idx, e in enumerate(entries[1:], start=1):
            mapping[(sid, idx)] = int(e["id"])
    return mapping


def download_one(item: tuple[int, int, int]) -> tuple[bool, int]:
    sid, fid, pid = item
    target = OUTPUT_DIR / f"species_{sid}_{fid}.png"
    if target.exists() and target.stat().st_size > 100:
        return True, target.stat().st_size

    for template in (SPRITE_URL, HOME_FALLBACK_URL):
        try:
            raw = fetch_bytes(template.format(pid=pid))
            if raw[:8] == b"\x89PNG\r\n\x1a\n":
                target.write_bytes(raw)
                return True, len(raw)
        except Exception:
            continue
    return False, 0


def main() -> None:
    seed_rows = list(csv.DictReader(SEED_CSV.open("r", encoding="utf-8")))
    pool_rows = [r for r in seed_rows if r.get("inCurrentPool") == "1"]
    print(f"Loaded {len(pool_rows)} Champions-pool species from {SEED_CSV}")

    pid_map = build_species_to_pokeapi_ids()
    tasks: list[tuple[int, int, int]] = []
    for r in pool_rows:
        sid, fid = int(r["speciesId"]), int(r["formId"])
        pid = pid_map.get((sid, fid)) or pid_map.get((sid, 0))
        if pid is not None:
            tasks.append((sid, fid, pid))

    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    print(f"Downloading {len(tasks)} sprites into {OUTPUT_DIR}...")
    ok_count = 0
    total_bytes = 0
    with concurrent.futures.ThreadPoolExecutor(max_workers=16) as pool:
        for ok, size in pool.map(download_one, tasks):
            if ok:
                ok_count += 1
                total_bytes += size

    print(f"Done: {ok_count}/{len(tasks)} icons saved ({total_bytes / 1024:.1f} KB total)")


if __name__ == "__main__":
    main()
