#!/usr/bin/env python3
"""
Generate core/database/src/main/assets/databases/species_seed.csv
by combining:
  1. PokéAPI official CSVs (National Dex 1..1025 + battle-relevant forms, ko/en/ja names, types)
  2. smogon/pokemon-showdown data/mods/champions/formats-data.ts (inCurrentPool flag)

Usage:
    python scripts/generate_species_seed.py
"""

from __future__ import annotations

import csv
import io
import re
import urllib.request
from collections import defaultdict
from pathlib import Path

POKEAPI_CSV_BASE = "https://raw.githubusercontent.com/PokeAPI/pokeapi/master/data/v2/csv"
SHOWDOWN_CHAMPIONS_FORMATS_URL = (
    "https://raw.githubusercontent.com/smogon/pokemon-showdown/master/data/mods/champions/formats-data.ts"
)

OUTPUT_PATH = Path("core/database/src/main/assets/databases/species_seed.csv")

# Skip purely cosmetic / non-champions alternate forms from PokéAPI
EXCLUDED_FORM_SUBSTRINGS = (
    "-gmax",
    "-totem",
    "-cap",
    "-cosplay",
    "-rock-star",
    "-belle",
    "-pop-star",
    "-phd",
    "-libre",
    "-starter",
    "-battle-bond",
    "-ash",
    "-busted",
    "-gulping",
    "-gorging",
    "-hangry",
    "-noice",
    "-crowned",
    "-eternamax",
    "-dada",
    "-build",
    "-mode",
    "-terastal",
    "-stellar",
    "-wellspring-mask",
    "-hearthflame-mask",
    "-cornerstone-mask",
)


def fetch_text(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": "PokeChampionsTracker-SeedGen/1.0"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.read().decode("utf-8")


def fetch_csv(filename: str) -> list[dict[str, str]]:
    text = fetch_text(f"{POKEAPI_CSV_BASE}/{filename}")
    return list(csv.DictReader(io.StringIO(text)))


def normalize_showdown_id(value: str) -> str:
    return re.sub(r"[^a-z0-9]", "", value.lower())


def parse_champions_legal_ids(formats_ts: str) -> set[str]:
    """Extract Showdown species/form keys that are legal in Pokémon Champions."""
    legal: set[str] = set()
    # Match top-level entries: `\t<key>: { ... },`
    pattern = re.compile(r"^\t([a-z0-9]+):\s*\{([^}]*)\}", re.MULTILINE)
    for match in pattern.finditer(formats_ts):
        key = match.group(1)
        body = match.group(2)
        if 'isNonstandard: "Past"' in body or 'isNonstandard: "Future"' in body:
            continue
        if 'isNonstandard: "Unobtainable"' in body or 'isNonstandard: "CAP"' in body:
            continue
        if 'tier: "Illegal"' in body:
            continue
        legal.add(key)
    return legal


def should_include_alt_form(identifier: str, showdown_id: str, champions_legal: set[str]) -> bool:
    if showdown_id in champions_legal:
        return True
    if any(token in identifier for token in EXCLUDED_FORM_SUBSTRINGS):
        return False
    # Include major regional & mega forms even if not in current Champions pool
    return any(
        token in identifier
        for token in (
            "-mega",
            "-alola",
            "-galar",
            "-hisui",
            "-paldea",
            "-therian",
            "-origin",
            "-bloodmoon",
            "-rapid-strike",
            "-hisui",
        )
    )


def format_form_name(base_name: str, form_name: str | None, identifier: str) -> str:
    if form_name:
        cleaned = form_name.replace(",", " ").strip()
        if cleaned and cleaned.lower() != base_name.lower():
            if base_name.lower() in cleaned.lower():
                return cleaned
            return f"{base_name} ({cleaned})"
    # Fallback suffix from identifier when localized form name is absent
    suffix = identifier.split("-", 1)[1] if "-" in identifier else ""
    return f"{base_name} ({suffix})" if suffix else base_name


def main() -> None:
    print("Fetching Showdown Champions formats-data.ts...")
    champions_legal = parse_champions_legal_ids(fetch_text(SHOWDOWN_CHAMPIONS_FORMATS_URL))
    print(f"  -> Found {len(champions_legal)} legal entries in Champions formats-data.ts")

    print("Fetching PokéAPI CSV tables...")
    types_rows = fetch_csv("types.csv")
    pokemon_rows = fetch_csv("pokemon.csv")
    pokemon_types_rows = fetch_csv("pokemon_types.csv")
    species_names_rows = fetch_csv("pokemon_species_names.csv")
    forms_rows = fetch_csv("pokemon_forms.csv")
    form_names_rows = fetch_csv("pokemon_form_names.csv")

    type_id_to_name = {int(r["id"]): r["identifier"].upper() for r in types_rows}

    pokemon_types: dict[int, dict[int, str]] = defaultdict(dict)
    for r in pokemon_types_rows:
        pid = int(r["pokemon_id"])
        slot = int(r["slot"])
        pokemon_types[pid][slot] = type_id_to_name[int(r["type_id"])]

    # language_id: 3=ko, 9=en, 11=ja (fallback 1=ja-Hrkt)
    species_names: dict[int, dict[int, str]] = defaultdict(dict)
    for r in species_names_rows:
        sid = int(r["pokemon_species_id"])
        lang = int(r["local_language_id"])
        if lang in (1, 3, 9, 11):
            species_names[sid][lang] = r["name"].replace(",", " ").strip()

    # Map pokemon_id -> default form_id
    pokemon_to_form_id: dict[int, int] = {}
    for r in forms_rows:
        if r["is_default"] == "1":
            pokemon_to_form_id[int(r["pokemon_id"])] = int(r["id"])

    form_names: dict[int, dict[int, str]] = defaultdict(dict)
    for r in form_names_rows:
        fid = int(r["pokemon_form_id"])
        lang = int(r["local_language_id"])
        if lang in (1, 3, 9, 11):
            val = (r.get("pokemon_name") or r.get("form_name") or "").replace(",", " ").strip()
            if val:
                form_names[fid][lang] = val

    # Group PokéAPI pokemon entries by species_id
    by_species: dict[int, list[dict[str, str]]] = defaultdict(list)
    for r in pokemon_rows:
        by_species[int(r["species_id"])].append(r)

    output_rows: list[list[str]] = []
    in_pool_count = 0

    for species_id in sorted(by_species.keys()):
        entries = sorted(by_species[species_id], key=lambda x: (0 if x["is_default"] == "1" else 1, int(x["id"])))
        names = species_names.get(species_id, {})
        base_en = names.get(9, f"Pokemon-{species_id}")
        base_ko = names.get(3, base_en)
        base_ja = names.get(11, names.get(1, base_en))
        base_showdown_id = normalize_showdown_id(base_en)

        next_form_index = 1
        for entry in entries:
            pid = int(entry["id"])
            identifier = entry["identifier"]
            is_default = entry["is_default"] == "1"
            showdown_id = normalize_showdown_id(identifier)

            if not is_default and not should_include_alt_form(identifier, showdown_id, champions_legal):
                continue

            form_index = 0 if is_default else next_form_index
            if not is_default:
                next_form_index += 1

            # Determine if legal in current Champions pool
            in_pool = showdown_id in champions_legal or (is_default and base_showdown_id in champions_legal)
            if in_pool:
                in_pool_count += 1

            if is_default:
                name_ko, name_en, name_ja = base_ko, base_en, base_ja
            else:
                fid = pokemon_to_form_id.get(pid, -1)
                fnames = form_names.get(fid, {})
                name_ko = format_form_name(base_ko, fnames.get(3), identifier)
                name_en = format_form_name(base_en, fnames.get(9), identifier)
                name_ja = format_form_name(base_ja, fnames.get(11) or fnames.get(1), identifier)

            types_map = pokemon_types.get(pid, {})
            type1 = types_map.get(1, "NORMAL")
            type2 = types_map.get(2, "")
            icon_asset = f"species_{species_id}_{form_index}.png"

            output_rows.append(
                [
                    str(species_id),
                    str(form_index),
                    name_ko,
                    name_en,
                    name_ja,
                    type1,
                    type2,
                    icon_asset,
                    "1" if in_pool else "0",
                ]
            )

    OUTPUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    with OUTPUT_PATH.open("w", encoding="utf-8", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(
            ["speciesId", "formId", "nameKo", "nameEn", "nameJa", "type1", "type2", "iconAsset", "inCurrentPool"]
        )
        writer.writerows(output_rows)

    size_kb = OUTPUT_PATH.stat().st_size / 1024
    print(f"Wrote {len(output_rows)} rows ({in_pool_count} inCurrentPool=1) to {OUTPUT_PATH} ({size_kb:.1f} KB)")

    # Quick sanity check against Phase 0 sample Pokémon
    sample_names = {"브리두라스", "왕구리", "대짱이", "에이스번", "한카리아스", "핫삼", "보만다", "타부자고", "이어롭", "하마돈", "더시마사리", "대도각참"}
    found_in_pool = {row[2] for row in output_rows if row[2] in sample_names and row[8] == "1"}
    missing = sample_names - found_in_pool
    print(f"Phase 0 sample sanity check: {len(found_in_pool)}/{len(sample_names)} inCurrentPool=1 (missing={missing})")


if __name__ == "__main__":
    main()
