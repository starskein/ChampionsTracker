#!/usr/bin/env python3
"""
Generate core/recognition/src/main/assets/recognition/species_icon_signatures.csv
from PokéAPI official HOME sprites for all Pokémon in the current Champions pool.

Each row stores:
    speciesId,formId,dhashHex,hist15 (15 comma-separated 0..1000 ints)
where hist15 = 12 hue bins (30 deg each) + 3 achromatic bins (dark, mid-gray, light).

Uses only Python standard library (zero external dependencies).
"""

from __future__ import annotations

import colorsys
import concurrent.futures
import csv
import io
import struct
import urllib.request
import zlib
from pathlib import Path

SEED_CSV = Path("core/database/src/main/assets/databases/species_seed.csv")
POKEAPI_POKEMON_CSV = "https://raw.githubusercontent.com/PokeAPI/pokeapi/master/data/v2/csv/pokemon.csv"
CHAMPIONS_SPRITE_URL = (
    "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/versions/generation-ix/champions/{pid}.webp"
)
CHAMPIONS_SHINY_URL = (
    "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/versions/generation-ix/champions/shiny/{pid}.webp"
)
HOME_SPRITE_URL = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/home/{pid}.png"
HOME_SHINY_URL = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/home/shiny/{pid}.png"
FALLBACK_SPRITE_URL = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/{pid}.png"
FALLBACK_SHINY_URL = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/shiny/{pid}.png"
OUTPUT_PATH = Path("core/recognition/src/main/assets/recognition/species_icon_signatures.csv")
SHINY_OUTPUT_PATH = Path("core/recognition/src/main/assets/recognition/species_icon_signatures_shiny.csv")


def fetch_bytes(url: str) -> bytes:
    req = urllib.request.Request(url, headers={"User-Agent": "PokeChampionsTracker-IconGen/1.0"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        return resp.read()


def decode_png_rgba(data: bytes) -> tuple[int, int, bytearray]:
    """Minimal pure-Python decoder for standard 8-bit PNG (RGB/RGBA/Palette/Gray)."""
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError("Invalid PNG signature")
    pos = 8
    width = height = bit_depth = color_type = 0
    palette: list[tuple[int, int, int]] = []
    trns = b""
    idat_chunks: list[bytes] = []

    while pos < len(data):
        length, chunk_type = struct.unpack(">I4s", data[pos : pos + 8])
        chunk_data = data[pos + 8 : pos + 8 + length]
        pos += 12 + length
        if chunk_type == b"IHDR":
            width, height, bit_depth, color_type, _, _, interlace = struct.unpack(">IIBBBBB", chunk_data)
            if bit_depth != 8 or interlace != 0:
                raise ValueError(f"Unsupported PNG bit_depth={bit_depth} interlace={interlace}")
        elif chunk_type == b"PLTE":
            palette = [(chunk_data[i], chunk_data[i + 1], chunk_data[i + 2]) for i in range(0, len(chunk_data), 3)]
        elif chunk_type == b"tRNS":
            trns = chunk_data
        elif chunk_type == b"IDAT":
            idat_chunks.append(chunk_data)
        elif chunk_type == b"IEND":
            break

    raw = zlib.decompress(b"".join(idat_chunks))
    bpp = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[color_type]
    stride = width * bpp
    recon = bytearray(height * stride)

    def paeth(a: int, b: int, c: int) -> int:
        p = a + b - c
        pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
        return a if (pa <= pb and pa <= pc) else (b if pb <= pc else c)

    src_pos = 0
    for y in range(height):
        flt = raw[src_pos]
        src_pos += 1
        row_start = y * stride
        prev_start = (y - 1) * stride
        for x in range(stride):
            val = raw[src_pos]
            src_pos += 1
            a = recon[row_start + x - bpp] if x >= bpp else 0
            b = recon[prev_start + x] if y > 0 else 0
            c = recon[prev_start + x - bpp] if (x >= bpp and y > 0) else 0
            if flt == 1:
                val = (val + a) & 0xFF
            elif flt == 2:
                val = (val + b) & 0xFF
            elif flt == 3:
                val = (val + ((a + b) >> 1)) & 0xFF
            elif flt == 4:
                val = (val + paeth(a, b, c)) & 0xFF
            recon[row_start + x] = val

    rgba = bytearray(width * height * 4)
    out = 0
    for i in range(0, len(recon), bpp):
        if color_type == 6:
            rgba[out : out + 4] = recon[i : i + 4]
        elif color_type == 2:
            rgba[out], rgba[out + 1], rgba[out + 2], rgba[out + 3] = recon[i], recon[i + 1], recon[i + 2], 255
        elif color_type == 3:
            idx = recon[i]
            r, g, b = palette[idx] if idx < len(palette) else (0, 0, 0)
            a = trns[idx] if idx < len(trns) else 255
            rgba[out], rgba[out + 1], rgba[out + 2], rgba[out + 3] = r, g, b, a
        elif color_type == 4:
            v, a = recon[i], recon[i + 1]
            rgba[out], rgba[out + 1], rgba[out + 2], rgba[out + 3] = v, v, v, a
        else:
            v = recon[i]
            rgba[out], rgba[out + 1], rgba[out + 2], rgba[out + 3] = v, v, v, 255
        out += 4
    return width, height, rgba


def compute_signature(w: int, h: int, rgba: bytearray) -> tuple[str, list[int], int]:
    # 1) Find foreground bounding box (alpha > 40)
    min_x, min_y, max_x, max_y = w, h, -1, -1
    step = max(1, min(w, h) // 64)
    bins = [0] * 15
    fg_count = 0

    for y in range(0, h, step):
        row = y * w * 4
        for x in range(0, w, step):
            idx = row + x * 4
            a = rgba[idx + 3]
            if a <= 40:
                continue
            if x < min_x:
                min_x = x
            if x > max_x:
                max_x = x
            if y < min_y:
                min_y = y
            if y > max_y:
                max_y = y

            r, g, b = rgba[idx], rgba[idx + 1], rgba[idx + 2]
            hue, sat, val = colorsys.rgb_to_hsv(r / 255.0, g / 255.0, b / 255.0)
            if sat < 0.18 or val < 0.16:
                if val < 0.30:
                    bins[12] += 1  # dark / black
                elif val < 0.72:
                    bins[13] += 1  # gray
                else:
                    bins[14] += 1  # white
            else:
                bins[int(hue * 12) % 12] += 1
            fg_count += 1

    if fg_count == 0 or max_x <= min_x or max_y <= min_y:
        return "0" * 16, [0] * 15, 100

    norm_bins = [int(round(c * 1000 / fg_count)) for c in bins]

    # 2) Compute 64-bit dHash on foreground bounding box (9x8 grid)
    bw = max_x - min_x + 1
    bh = max_y - min_y + 1
    aspect100 = max(20, min(400, int(round(bw * 100 / bh))))
    grid = [0] * 72
    for row in range(8):
        sy = min_y + (bh * row) // 8
        for col in range(9):
            sx = min_x + (bw * col) // 9
            idx = (sy * w + sx) * 4
            a = rgba[idx + 3]
            if a <= 40:
                luma = 0
            else:
                luma = (rgba[idx] * 299 + rgba[idx + 1] * 587 + rgba[idx + 2] * 114) // 1000
            grid[row * 9 + col] = luma

    dhash = 0
    bit = 0
    for row in range(8):
        for col in range(8):
            if grid[row * 9 + col] > grid[row * 9 + col + 1]:
                dhash |= 1 << bit
            bit += 1

    return f"{dhash:016x}", norm_bins, aspect100


def build_species_to_pokeapi_ids() -> dict[tuple[int, int], int]:
    """Replicate generate_species_seed.py ordering to map (speciesId, formId) -> pokeapi pokemon_id."""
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


def decode_image_rgba(data: bytes) -> tuple[int, int, bytearray]:
    """Decode PNG or WebP bytes to (width, height, rgba bytearray)."""
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return decode_png_rgba(data)
    from PIL import Image

    with Image.open(io.BytesIO(data)) as img:
        rgba_img = img.convert("RGBA")
        return rgba_img.width, rgba_img.height, bytearray(rgba_img.tobytes())


def process_one(item: tuple[int, int, int, bool]) -> tuple[list[str], str] | None:
    sid, fid, pid, shiny = item
    urls = (
        (
            ("champions_shiny", CHAMPIONS_SHINY_URL),
            ("home_shiny", HOME_SHINY_URL),
            ("default_shiny", FALLBACK_SHINY_URL),
        )
        if shiny
        else (
            ("champions", CHAMPIONS_SPRITE_URL),
            ("home", HOME_SPRITE_URL),
            ("default", FALLBACK_SPRITE_URL),
        )
    )
    for source_name, template in urls:
        try:
            raw = fetch_bytes(template.format(pid=pid))
            w, h, rgba = decode_image_rgba(raw)
            dhash_hex, hist, aspect100 = compute_signature(w, h, rgba)
            return [str(sid), str(fid), dhash_hex, ";".join(map(str, hist)), str(aspect100)], source_name
        except Exception:
            continue
    return None


def main() -> None:
    import sys

    shiny = "--shiny" in sys.argv
    out_path = SHINY_OUTPUT_PATH if shiny else OUTPUT_PATH
    seed_rows = list(csv.DictReader(SEED_CSV.open("r", encoding="utf-8")))
    pool_rows = [r for r in seed_rows if r.get("inCurrentPool") == "1"]
    print(f"Loaded {len(pool_rows)} Champions-pool species from {SEED_CSV} (shiny={shiny})")

    pid_map = build_species_to_pokeapi_ids()
    tasks: list[tuple[int, int, int, bool]] = []
    for r in pool_rows:
        sid, fid = int(r["speciesId"]), int(r["formId"])
        pid = pid_map.get((sid, fid)) or pid_map.get((sid, 0))
        if pid is not None:
            tasks.append((sid, fid, pid, shiny))

    print(f"Downloading & hashing {len(tasks)} sprites in parallel...")
    results: list[list[str]] = []
    source_counts: dict[str, int] = {}
    with concurrent.futures.ThreadPoolExecutor(max_workers=16) as pool:
        for res in pool.map(process_one, tasks):
            if res is not None:
                row, src = res
                results.append(row)
                source_counts[src] = source_counts.get(src, 0) + 1

    results.sort(key=lambda x: (int(x[0]), int(x[1])))
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with out_path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["speciesId", "formId", "dhashHex", "hist15", "aspect100"])
        writer.writerows(results)

    size_kb = out_path.stat().st_size / 1024
    print(f"Wrote {len(results)} icon signatures to {out_path} ({size_kb:.1f} KB), sources={source_counts}")


if __name__ == "__main__":
    main()
