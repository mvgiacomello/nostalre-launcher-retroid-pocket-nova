#!/usr/bin/env python3
"""nostalre-client's Game Master lists (lib/game/data/game_master.tsv): every item, monster and map of rAthena's two eras.

The menu's Game Master page offers what the server has, so it lists the server's data, not the game files': those have
items no server knows, and may be in Korean. The names here are for finding a thing and for what the game files do not name.

One line each, fields apart by tabs, era `r` (Renewal), `c` (Classic) or `b` (both alike):
  item     era  id  shelf (game_master.rs's SHELVES)  refinable (+ or -)  who can use it  name
  monster  era  id  level  rank (- none, b boss, m MVP)  name
  map      era  name
  job      era  id  its bit in a job mask  its bit in a tier mask
Who can use an item is `-` for everybody, else `jobs/tiers/least level/most level/sex`: masks in hex, 0 and `-` for no limit.

Usage: game-master.py [rathena dir] [output file]
"""

import re
import sys
from pathlib import Path

from rathena_data import load_body, parse_enum

ROOT = Path(__file__).resolve().parent.parent
RATHENA = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "server"
OUT = Path(sys.argv[2]) if len(sys.argv) > 2 else ROOT / "client" / "lib" / "game" / "data" / "game_master.tsv"
ERAS = {"r": "re", "c": "pre-re"}
ITEM_DBS = ["item_db_usable.yml", "item_db_equip.yml", "item_db_etc.yml"]
# the server refuses to spawn it (atcommand.cpp, @monster)
EMPERIUM = 1288
# the jobs and tiers an item's Jobs and Classes name (itemdb.cpp), by their bits in the masks
JOBS = ["Novice", "Swordman", "Mage", "Archer", "Acolyte", "Merchant", "Thief", "Taekwon", "Gunslinger", "Ninja", "Summoner",
        "SuperNovice", "Knight", "Wizard", "Hunter", "Priest", "Blacksmith", "Assassin", "StarGladiator", "Rebellion",
        "KagerouOboro", "Spirit_Handler", "Crusader", "Sage", "BardDancer", "Monk", "Alchemist", "Rogue", "SoulLinker"]
TIERS = ["Normal", "Upper", "Baby", "Third", "Third_Upper", "Third_Baby", "Fourth"]
TIER_GROUPS = {"All": TIERS, "All_Upper": ["Upper", "Third_Upper", "Fourth"], "All_Baby": ["Baby", "Third_Baby"],
               "All_Third": ["Third", "Third_Upper", "Third_Baby"]}
WEDDING_RINGS = {2634: "m", 2635: "f"}
# where a card goes and what armour covers, by the item's Locations
PLACES = {"right_hand": "weapon", "left_hand": "shield", "armor": "armor", "garment": "garment", "shoes": "shoes",
          "both_accessory": "accessory", "right_accessory": "accessory-right", "left_accessory": "accessory-left",
          "head_top": "head-top", "head_mid": "head-mid", "head_low": "head-low"}
BOOSTS = r"SC_(EXPBOOST|JEXPBOOST|ITEMBOOST|LIFEINSURANCE|PERIOD_)"
# what a consumable is for: the first that fits its script (s) and its lowercase name (n)
USES = [
    ("upgrade", lambda s, n: re.search(r"laphine_|item_reform|item_enchant|refineui", s)),
    ("mercenary", lambda s, n: "mercenary_" in s),
    ("taming", lambda s, n: re.search(r"\bpet\b\s*[;(\d]", s)),
    ("transform", lambda s, n: "transform" in s),
    ("scroll", lambda s, n: "scroll" in n),
    ("travel", lambda s, n: re.search(r"AL_TELEPORT|PARTYFLEE|\bwarp\b|F_CashPartyCall|F_CashCity", s) and "heal" not in s),
    ("summon", lambda s, n: re.search(r"\bmonster[ (]", s)),
    ("boost", lambda s, n: re.search(BOOSTS, s)),
    # before what heals: many dishes restore a little SP too
    ("statfood", lambda s, n: re.search(r"SC_(\w*FOOD|INCALLSTATUS|INC(STR|AGI|VIT|INT|DEX|LUK)\b)", s)),
    # the potions that heal little by little do it with a status
    ("sp", lambda s, n: healed(s) == (False, True) or "MANAPOTION" in s),
    ("hp", lambda s, n: healed(s) == (True, False) and "potion" in n or "LIFEPOTION" in s),
    ("hpsp", lambda s, n: healed(s) == (True, True)),
    ("food", lambda s, n: any(healed(s))),
    ("cure", lambda s, n: "sc_end" in s),
    ("battle", lambda s, n: re.search(
        r"SC_(ASPDPOTION|M?ATKPOTION|SPEEDUP|ATTHASTE_CASH|2011RWC_SCROLL|COMBAT_PILL|LIMIT_POWER_BOOSTER|SKF_(M?ATK|ASPD))", s)),
    ("element", lambda s, n: re.search(r"ENCHANTARMS|ELEMENTALCHANGE|SC_ARMOR_ELEMENT|SC_ARMOR_PROPERTY", s)
        or re.search(r"(fire|cold|earth|thunder)proof", n)),
    ("skill", lambda s, n: re.search(r"itemskill|unitskilluseid", s)),
    ("buff", lambda s, n: re.search(r"sc_start|bonus_script", s)),
]

# what gives other items: by the sort of what it gives, or by its name where the script leaves that to chance
GIVES = r"getgroupitem|getrandgroupitem|getitem|rentitem"
# not the element's arrows, kunai and scrolls
SHADOW = r"(?<!scroll of )shadow(?! arrow quiver| armor scroll| kunai summon)"
HOLDS = {"card": r"card-", "ammo": r"ammo-", "costume": r"costume-", "shadow": r"shadow-",
         "potion": r"use-(hp|sp|hpsp|food|statfood|cure)$"}
BOXES = [("costume", r"costume"), ("shadow", SHADOW), ("card", r"(?<!christmas )(?<!lucky )\bcard|album"),
         ("ammo", r"quiver|arrow|bullet|sphere|cannon|kunai|shuriken|magazine|cartridge"),
         ("potion", r"potion|food|juice|elixir|fruit")]


def healed(script):
    """Whether a script heals HP and SP: the two arguments of its healing commands, neither a plain 0."""
    hp = sp = False
    for call in re.findall(r"\b(?:itemheal|percentheal|heal)\b([^;]*);", script):
        depth, parts = 0, [""]
        text = call.strip()
        if text.startswith("(") and text.endswith(")"):
            text = text[1:-1]
        for char in text:
            depth += (char == "(") - (char == ")")
            if char == "," and depth == 0:
                parts.append("")
            else:
                parts[-1] += char
        parts = [part.strip() for part in parts] + ["0"]
        # what costs HP or SP heals none
        hp = hp or not re.match(r"0$|-", parts[0])
        sp = sp or not re.match(r"0$|-", parts[1])
    return hp, sp


def box(script, name, shelves):
    """The sort of a box; `shelves` are those of what is no box, by item ID."""
    named = next((sort for sort, words in BOXES if re.search(words, name)), "other")
    given = re.findall(r"\bgetitem\w*\s*\(?\s*([^,;]+)", script)
    if not given or "group" in script or not all(one.isdigit() for one in given):
        return named
    sorts = {next((sort for sort, shelf in HOLDS.items() if re.match(shelf, shelves.get(int(one), ""))), "other")
             for one in given}
    if len(sorts) == 1 and sorts != {"other"}:
        return sorts.pop()
    # a Kafra Card is no monster's
    return "other" if named == "card" and "card" not in sorts else named


def shelf(item, shelves):
    kind = str(item.get("Type", "Etc")).lower()
    sort = str(item.get("SubType", "")).lower()
    places = [place.lower() for place, on in (item.get("Locations") or {}).items() if on]
    if kind in ("weapon", "ammo"):
        return f"{kind}-{sort}"
    if kind == "petegg":
        return "pet-egg"
    if kind == "petarmor":
        return "pet-gear"
    if kind == "shadowgear":
        return places[0].replace("_", "-")
    if kind == "card":
        if sort == "enchant":
            return "enchant"
        # costumes' stones and the like, which no gear takes
        if not places:
            return "etc"
        if all(place.startswith("head_") for place in places):
            return "card-head"
        return "card-" + (PLACES[places[0]] if len(places) == 1 else "any")
    if kind == "armor":
        costume = "costume-" if places[0].startswith("costume_") else ""
        if len(places) > 1:
            return (costume or "armor-") + "head-several"
        return (costume or "armor-") + PLACES[places[0].removeprefix("costume_")]
    if kind in ("healing", "usable", "delayconsume", "cash"):
        script, name = str(item.get("Script") or ""), str(item["Name"]).lower()
        # they give the ticket that is used up at the refiner
        if re.search(r"refine ticket|upgrade certificate", name):
            return "use-upgrade"
        if re.search(GIVES, script) and "heal" not in script:
            if "rentitem" in script:
                return "box-rent"
            return "box-" + box(script, name, shelves)
        fallback = "food" if kind == "healing" else "other"
        return "use-" + next((use for use, fits in USES if fits(script, name)), fallback)
    return "etc"


def mask(chosen, names, groups):
    """The bits of a Jobs or Classes map, everybody's without one: All first, as the server reads it."""
    if chosen is None:
        return (1 << len(names)) - 1
    bits = 0
    for name, on in sorted(chosen.items(), key=lambda pair: pair[0] != "All"):
        part = sum(1 << names.index(one) for one in groups.get(name, [name]))
        bits = bits | part if on else bits & ~part
    return bits


def who(item):
    jobs = mask(item.get("Jobs"), JOBS, {"All": JOBS})
    tiers = mask(item.get("Classes"), TIERS, TIER_GROUPS)
    least, most = int(item.get("EquipLevelMin") or 0), int(item.get("EquipLevelMax") or 0)
    # whatever the file says (itemdb.cpp, defaultGender)
    sex = WEDDING_RINGS.get(item["Id"]) or {"Female": "f", "Male": "m"}.get(item.get("Gender"), "-")
    if (jobs, tiers, most, sex) == (mask(None, JOBS, {}), mask(None, TIERS, {}), 0, "-") and least <= 1:
        return "-"
    return f"{jobs:x}/{tiers:x}/{least}/{most}/{sex}"


def item(entry, shelves):
    return shelf(entry, shelves), "+" if entry.get("Refineable") else "-", who(entry), clean(entry["Name"])


def job_bits(source):
    """{job id: (job bit, tier bit)} as the server sorts jobs: pc_jobid2mapid over the enums e_job and e_mapid."""
    text = (source / "map.hpp").read_text()
    values = {name: int(value, 16) for name, value in re.findall(r"#define (JOBL_\w+) (0x[0-9a-fA-F]+)", text)}
    flag = dict(values)
    last = -1
    for name, value in re.findall(r"^\s*(MAPID_\w+)\s*(?:=\s*([\w|]+))?\s*,", text, re.M):
        if value:
            last = 0
            for part in value.split("|"):
                last |= values[part] if part in values else int(part, 0)
        else:
            last += 1
        values[name] = last
    names = {name.upper().replace("_", ""): bit for bit, name in enumerate(JOBS)}
    base = {values[name] & 0xfff: names[name[6:].replace("_", "")] for name in values
            if name.startswith("MAPID_") and name[6:].replace("_", "") in names}
    ids = parse_enum(source.parent / "common" / "mmo.hpp", "enum e_job", "JOB_")
    cases = re.search(r"^uint64 pc_jobid2mapid\(.*?\n}", (source / "pc.cpp").read_text(), re.S | re.M)[0]
    found, waiting = {}, []
    for job, mapid in re.findall(r"case (JOB_\w+):|return (MAPID_\w+);", cases):
        if job:
            waiting.append(job)
            continue
        value = values[mapid]
        if value & 0xfff in base:
            third = value & flag["JOBL_THIRD"]
            tier = ("Fourth" if value & flag["JOBL_FOURTH"]
                    else ("Third_Upper" if third else "Upper") if value & flag["JOBL_UPPER"]
                    else ("Third_Baby" if third else "Baby") if value & flag["JOBL_BABY"]
                    else "Third" if third else "Normal")
            for name in waiting:
                found[name] = base[value & 0xfff], TIERS.index(tier)
        waiting = []
    # the same jobs mounted, which only the client knows as jobs of their own
    for name in ids:
        if name not in found and name[:-1] in found and name.endswith("2"):
            found[name] = found[name[:-1]]
    return {ids[name]: bits for name, bits in found.items()}


def monster(entry):
    modes = entry.get("Modes") or {}
    rank = "m" if modes.get("Mvp") else "b" if entry.get("Class") == "Boss" else "-"
    return str(entry.get("Level", 1)), rank, clean(entry["Name"])


def clean(name):
    return " ".join(str(name).split())


def maps(conf):
    """The maps the server loads, both eras' the same."""
    return re.findall(r"^map:\s*([^\s/]+)", conf.read_text(), re.M)


def rows(word, per_era):
    """Lines for {era: {id: fields}}: one where the eras agree, else one each."""
    renewal, classic = per_era["r"], per_era["c"]
    for key in sorted(renewal.keys() | classic.keys()):
        if renewal.get(key) == classic.get(key):
            yield "\t".join([word, "b", str(key), *renewal[key]])
            continue
        for era in ERAS:
            if key in per_era[era]:
                yield "\t".join([word, era, str(key), *per_era[era][key]])


def items_of(folder):
    entries = {e["Id"]: e for db in ITEM_DBS for e in load_body(folder / db)}
    # twice: a box's sort needs those of the items in it
    shelves = {key: shelf(e, {}) for key, e in entries.items()}
    return {key: item(e, shelves) for key, e in entries.items()}


def main():
    items = {era: items_of(RATHENA / "db" / folder) for era, folder in ERAS.items()}
    monsters = {era: {e["Id"]: monster(e) for e in load_body(RATHENA / "db" / folder / "mob_db.yml") if e["Id"] != EMPERIUM}
                for era, folder in ERAS.items()}
    names = sorted(set(maps(RATHENA / "conf" / "maps_athena.conf")))
    lines = ["# Generated by scripts/game-master.py from rAthena's item and monster databases, map list and jobs; do not edit."]
    lines += rows("item", items)
    lines += rows("monster", monsters)
    lines += [f"map\tb\t{name}" for name in names]
    lines += [f"job\tb\t{job}\t{bit}\t{tier}" for job, (bit, tier) in sorted(job_bits(RATHENA / "src" / "map").items())]
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text("\n".join(lines) + "\n")
    print(f"wrote {OUT} ({len(lines) - 1} lines)")


if __name__ == "__main__":
    main()
