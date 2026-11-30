"""Build the SRD 5.1 monster definitions from the SRD PDF.

Requires pdfplumber. Pass a local copy of the SRD 5.1 PDF; no network is used.
The script reads each stat block by page column and font, writes one JSON
definition per creature into app/src/main/resources/content/srd-5.1/monsters,
and records the PDF hash in the monster source index. Run it again with
--check to compare the committed definitions with the PDF without writing.
"""

import argparse
import collections
import hashlib
import json
import re
import sys
import unicodedata
from pathlib import Path

import pdfplumber

ROOT = Path(__file__).resolve().parents[2]
PACK = ROOT / "app/src/main/resources/content/srd-5.1"
FIRST_PAGE, LAST_PAGE = 261, 403
LABELS = (
    "Armor Class",
    "Hit Points",
    "Speed",
    "Saving Throws",
    "Skills",
    "Damage Vulnerabilities",
    "Damage Resistances",
    "Damage Immunities",
    "Condition Immunities",
    "Senses",
    "Languages",
    "Challenge",
)
SKILLS = {
    "Acrobatics": "dex",
    "Animal Handling": "wis",
    "Arcana": "int",
    "Athletics": "str",
    "Deception": "cha",
    "History": "int",
    "Insight": "wis",
    "Intimidation": "cha",
    "Investigation": "int",
    "Medicine": "wis",
    "Nature": "int",
    "Perception": "wis",
    "Performance": "cha",
    "Persuasion": "cha",
    "Religion": "int",
    "Sleight of Hand": "dex",
    "Stealth": "dex",
    "Survival": "wis",
}
DAMAGE_TYPES = (
    "acid bludgeoning cold fire force lightning necrotic piercing poison psychic radiant "
    "slashing thunder"
).split()
CONDITIONS = (
    "blinded charmed deafened exhaustion frightened grappled incapacitated invisible paralyzed "
    "petrified poisoned prone restrained stunned unconscious"
).split()
ALIGNMENTS = {
    "lawful good": "lawful_good",
    "neutral good": "neutral_good",
    "chaotic good": "chaotic_good",
    "lawful neutral": "lawful_neutral",
    "neutral": "neutral",
    "chaotic neutral": "chaotic_neutral",
    "lawful evil": "lawful_evil",
    "neutral evil": "neutral_evil",
    "chaotic evil": "chaotic_evil",
    "unaligned": "unaligned",
}
EDITIONS = {
    "2504d2a0abb0a4d491a939be4f17910a2dde0312570ab8d208080225ccf0a1f0": "SRD 5.1 Creative Commons edition (SRD_CC_v5.1.pdf)",
    "d3f94417d2532f42a5abaec07e71a59007bf6cc46992c6458be6667f7a9f1e34": "SRD 5.1 OGL edition (SRD-OGL_V5.1.pdf); the extraction is identical to the Creative Commons edition",
}
XP = {
    "0": 0, "1/8": 25, "1/4": 50, "1/2": 100, "1": 200, "2": 450, "3": 700, "4": 1100,
    "5": 1800, "6": 2300, "7": 2900, "8": 3900, "9": 5000, "10": 5900, "11": 7200, "12": 8400,
    "13": 10000, "14": 11500, "15": 13000, "16": 15000, "17": 18000, "18": 20000, "19": 22000,
    "20": 25000, "21": 33000, "22": 41000, "23": 50000, "24": 62000, "25": 75000, "26": 90000,
    "27": 105000, "28": 120000, "29": 135000, "30": 155000,
}


def font_class(word):
    name = word["fontname"]
    if "BoldItalic" in name:
        return "BI"
    if "Bold" in name or "Gill" in name:
        return "B"
    if "Italic" in name:
        return "I"
    return ""


def column_lines(page, left, right):
    crop = page.crop((left, 60, right, page.height - 45))
    words = crop.extract_words(extra_attrs=["fontname", "size"])
    rows = collections.defaultdict(list)
    for word in words:
        rows[round(word["top"] / 2)].append(word)
    for top in sorted(rows):
        yield sorted(rows[top], key=lambda word: word["x0"])


def render(words):
    parts, current, buffer = [], None, []
    for word in words:
        kind = font_class(word)
        text = word["text"].replace("\xa0", " ").replace("­", "")
        if kind != current:
            if buffer:
                parts.append((current, " ".join(buffer)))
            current, buffer = kind, [text]
        else:
            buffer.append(text)
    if buffer:
        parts.append((current, " ".join(buffer)))
    line = " ".join(("{%s|%s}" % (kind, text)) if kind else text for kind, text in parts)
    return re.sub(r"\{B\|(Hit Point|Sense)\} s\b", r"{B|\1s}", line)


def read_lines(pdf_path):
    lines = []
    with pdfplumber.open(pdf_path) as pdf:
        for number in range(FIRST_PAGE - 1, LAST_PAGE):
            page = pdf.pages[number]
            for left, right in ((0, 312), (312, 612)):
                for words in column_lines(page, left, right):
                    split = re.split(r" (?=\{B\|(?:Senses|Languages|Challenge|Skills)\})", render(words))
                    lines.extend(split)
    return lines


def plain(line):
    return re.sub(r"\{(?:BI|B|I)\|([^}]*)\}", r"\1", line)


def tidy(text):
    text = re.sub(r"[‐‑](?:\s*)", "-", text)
    text = re.sub(r"-{2,}", "-", text)
    text = unicodedata.normalize("NFC", text)
    text = " ".join(text.split())
    text = re.sub(r" ([,.;:)])", r"\1", text)
    text = re.sub(r"\( ", "(", text)
    # Word spacing differs between the two SRD PDFs; dice formulas and closing brackets are fixed.
    text = re.sub(r"(\d+d\d+) ?([+\-\u2212]) ?(\d+)", r"\1 \2 \3", text)
    text = re.sub(r"\)(?=[A-Za-z])", ") ", text)
    return text.replace("s uggestion", "suggestion")


def join_lines(lines):
    out = ""
    for line in lines:
        line = plain(line).strip()
        if not line:
            continue
        if out and re.search(r"[-‐‑]$", out):
            out = re.sub(r"[-‐‑]+$", "-", out) + line
        else:
            out = (out + " " + line) if out else line
    return tidy(out)


def slug(name):
    name = name.lower().replace("’", "").replace("'", "")
    return re.sub(r"[^a-z0-9]+", "-", name).strip("-")


def blocks(lines):
    starts = [
        i
        for i in range(len(lines) - 1)
        if re.fullmatch(r"\{B\|[^}]+\}", lines[i]) and lines[i + 1].startswith("{I|")
    ]
    for n, start in enumerate(starts):
        end = starts[n + 1] if n + 1 < len(starts) else len(lines)
        for i in range(start + 1, end):
            if lines[i].startswith("{B|Appendix"):
                end = i
                break
        yield tidy(plain(lines[start])), lines[start + 1 : end]


def split_type(text):
    size, rest = text.split(" ", 1)
    kind_part, alignment = rest.rsplit(", ", 1)
    tags = []
    match = re.fullmatch(r"swarm of (Tiny|Small|Medium|Large|Huge|Gargantuan) (\w+?)s?", kind_part)
    if match:
        kind, tags = match.group(2), ["swarm"]
    else:
        match = re.fullmatch(r"(\w+)(?: \((.+)\))?", kind_part)
        kind = match.group(1)
        if match.group(2):
            tags = match.group(2).split(", ")
    alignment = alignment.strip()
    mapped = ALIGNMENTS.get(alignment)
    if mapped is None:
        tags.append("alignment: " + alignment)
        mapped = "any"
    return size.lower(), kind, tags, mapped


def parse_speeds(text):
    speeds, hover = {}, False
    if "(hover)" in text:
        hover = True
        text = text.replace("(hover)", "")
    for part in re.split(r",\s*", text):
        part = part.strip()
        match = re.fullmatch(r"(?:(burrow|climb|fly|swim) )?(\d+) ft\.", part)
        if not match:
            raise ValueError("speed: " + text)
        speeds[match.group(1) or "walk"] = int(match.group(2))
    if hover:
        speeds["hover"] = True
    return speeds


def parse_modifiers(kind, text, notes):
    out = []
    text = text.replace("\u2019", "'")
    for group in text.split(";"):
        group = group.strip()
        unless = None
        match = re.search(
            r"from nonmagical (?:attacks|weapons)(?: (?:that aren't|not made with) (silvered|adamantine)(?: weapons)?)?$",
            group,
        )
        if match:
            unless = match.group(1) or "magical"
            group = group[: match.start()].strip()
        elif re.search(r"from magic weapons", group):
            notes.append(kind + ": " + group)
            continue
        types = [word for word in re.split(r",\s*(?:and )?|\s+and\s+", group) if word]
        if not types or any(word not in DAMAGE_TYPES for word in types):
            raise ValueError("damage modifier: " + text)
        entry = {"kind": kind, "types": types}
        if unless:
            entry["unless"] = unless
        out.append(entry)
    return out


def parse_senses(text):
    senses = {}
    for part in re.split(r",\s*", text):
        match = re.fullmatch(r"(blindsight|darkvision|tremorsense|truesight) (\d+) ft\.(?: \(.*\))?", part)
        if match:
            senses[match.group(1)] = int(match.group(2))
            continue
        match = re.fullmatch(r"passive Perception (\d+)", part)
        if match:
            senses["passivePerception"] = int(match.group(1))
            continue
        if "blind beyond this radius" in part:
            continue
        raise ValueError("senses: " + text)
    return senses


def parse_armor(armor, speed):
    plain_armor = re.fullmatch(r"(\d+)(?: \((.*?)\))?(?:, (.*))?", armor)
    if plain_armor:
        ac = {"value": int(plain_armor.group(1))}
        source = ", ".join(part for part in plain_armor.groups()[1:] if part)
        if source:
            ac["source"] = source
        armor_forms = None
    else:
        match = re.fullmatch(
            r"(\d+) in humanoid form, (\d+) \(natural armor\) in (\w+)(?: or | and )hybrid form", armor
        )
        if not match:
            raise ValueError("armor: " + armor)
        ac = {"value": int(match.group(1))}
        armor_forms = (match.group(3), int(match.group(2)))
    note = re.fullmatch(r"(.*?) \((.*) in (\w+)(?: (?:or|and) (hybrid))? form\)", speed)
    animal_speed = parse_speeds(note.group(2)) if note else None
    animal = note.group(3) if note else None
    if armor_forms is None and note is None:
        return ac, None
    animal = armor_forms[0] if armor_forms else animal
    forms = []
    for key in (animal, "hybrid"):
        form = {"key": key, "name": key.capitalize() + " form"}
        if armor_forms:
            form["ac"] = {"value": armor_forms[1], "source": "natural armor"}
        if animal_speed and (key == animal or "hybrid" in speed):
            form["speeds"] = animal_speed
        if "ac" in form or "speeds" in form:
            forms.append(form)
    return ac, forms or None


DAMAGE = re.compile(
    r"(\d+)(?: \(([0-9d +\-−]+)\))? ([a-z]+) damage"
)


def hits(sentence):
    clause = r"(\d+)(?: \(([0-9d +\-\u2212]+)\))? ([a-z]+) damage"
    match = re.match(rf"{clause}(?: plus {clause})*", sentence)
    if not match:
        return []
    out = []
    for found in re.finditer(clause, match.group(0)):
        if found.group(3) not in DAMAGE_TYPES:
            continue
        roll = (found.group(2) or found.group(1)).replace("\u2212", "-")
        out.append({"roll": roll, "damageType": found.group(3)})
    return out


ATTACK = re.compile(
    r"^(Melee|Ranged|Melee or Ranged) (Weapon|Spell) Attack: ([+\-−]\d+) to hit, "
    r"(?:(?:reach (\d+) ft\.)?(?:,? or )?(?:range (\d+)(?:/(\d+))? ft\.)?)[^.]*?\. Hit: (.*)$"
)


def parse_attack(text):
    match = ATTACK.match(text)
    if not match:
        return None
    mode, kind, bonus, reach, normal, far, rest = match.groups()
    found = hits(rest)
    if not found:
        return None
    attack = {
        "kind": ("ranged_" if mode == "Ranged" else "melee_") + kind.lower(),
        "bonus": bonus.replace("−", "-").lstrip("+"),
        "hits": found,
    }
    if reach:
        attack["reach"] = int(reach)
    if normal:
        attack["range"] = {"normal": int(normal)}
        if far:
            attack["range"]["long"] = int(far)
    return attack


SAVE = re.compile(
    r"DC (\d+) (Strength|Dexterity|Constitution|Intelligence|Wisdom|Charisma) saving throw"
)


def parse_action(name, text, entry_cost=False):
    name = tidy(name).rstrip(".").strip()
    action = {"name": name, "text": text}
    only = re.search(r"\((.+?) Forms? Only\)", name)
    if only:
        action["forms"] = [
            word.lower() for word in re.split(r",? (?:or|and) |, ", only.group(1)) if word
        ]
    recharge = re.search(r"\(Recharge (\d)(?:–|-)(\d)\)", name)
    if recharge:
        action["recharge"] = {"on": "START_OF_OWN_TURN", "die": "1d6", "threshold": int(recharge.group(1))}
    elif re.search(r"\(Recharges after a (?:Short or )?Long Rest\)", name):
        pass
    day = re.search(r"\((\d+)/Day\)", name)
    if day:
        action["limit"] = {"per": "long_rest", "uses": day.group(1)}
    cost = re.search(r"\(Costs (\d+) Actions\)", name)
    if cost:
        action["cost"] = int(cost.group(1))
    attack = parse_attack(text)
    if attack:
        # Link printed weapon actions to item data for underwater exceptions (RS-ENV-047).
        weapon_keys = {
            "Dagger": "dagger",
            "Javelin": "javelin",
            "Shortsword": "shortsword",
            "Spear": "spear",
            "Trident": "trident",
            "Dart": "dart",
            "Net": "net",
            "Light Crossbow": "crossbow-light",
            "Heavy Crossbow": "crossbow-heavy",
            "Hand Crossbow": "crossbow-hand",
        }
        if attack["kind"].endswith("weapon") and name in weapon_keys:
            attack["weaponKey"] = "srd-5.1:" + weapon_keys[name]
        action["attack"] = attack
    return action


def parse_sections(body):
    sections = collections.OrderedDict(traits=[], actions=[], reactions=[], legendary=[], intro=[])
    current = "traits"
    paragraph = None

    def flush():
        nonlocal paragraph
        if paragraph is not None:
            sections[paragraph[0]].append((paragraph[1], join_lines(paragraph[2])))
            paragraph = None

    for line in body:
        text = plain(line).strip()
        if line.startswith("{B|Monsters ("):
            continue
        if (
            line.startswith("{B|")
            and current != "legendary"
            and not re.match(r"\{B\|(Actions|Reactions|Legendary Actions)\}", line)
        ):
            break
        if line.startswith("{B|Actions}"):
            flush()
            current = "actions"
            continue
        if line.startswith("{B|Reactions}"):
            flush()
            current = "reactions"
            continue
        if line.startswith("{B|Legendary Actions}"):
            flush()
            current = "legendary"
            paragraph = ("intro", None, [])
            continue
        starter = re.match(r"^\{BI\|([^}]*)\}(.*)$", line)
        if current == "legendary" and paragraph and paragraph[0] == "intro":
            if re.match(r"^\{B\|[^}]*\}", line) and not line.startswith("{B|Legendary"):
                flush()
                paragraph = None
        if starter or (current == "legendary" and re.match(r"^\{B\|[^}]*\}", line)):
            match = starter or re.match(r"^\{B\|([^}]*)\}(.*)$", line)
            flush()
            name, rest = match.group(1).strip(), match.group(2)
            paragraph = (current, name, [rest])
            continue
        if paragraph is None:
            paragraph = (current, None, [line])
        else:
            paragraph[2].append(line)
    flush()
    return sections


def parse_block(name, lines):
    header = plain(lines[0])
    index = 1
    while index < len(lines) and not plain(lines[index]).startswith("Armor Class"):
        header += " " + plain(lines[index])
        index += 1
    size, kind, tags, alignment = split_type(tidy(header).replace(" ,", ","))
    fields, current, abilities, body_start = {}, None, None, None
    for i in range(index, len(lines)):
        line = lines[i]
        text = plain(line).strip()
        if text.startswith("STR DEX CON INT WIS CHA"):
            numbers = re.findall(r"(\d+) \(([+\-−]\d+)\)", plain(lines[i + 1]))
            abilities = dict(zip(("str", "dex", "con", "int", "wis", "cha"), (int(n[0]) for n in numbers)))
            current = "abilities-done"
            continue
        if current == "abilities-done" and re.match(r"^\d+ \(", text):
            current = None
            continue
        label = next((l for l in LABELS if re.match(rf"^\{{B\|{l}", line) or (current != "abilities-done" and text.startswith(l + " ") and line.startswith("{B"))), None)
        if label:
            fields[label] = [text[len(label) :].strip()]
            current = label
            if label == "Challenge":
                body_start = i + 1
                break
            continue
        if current in fields:
            fields[current].append(text)
    if body_start is None or abilities is None:
        raise ValueError("incomplete stat block: " + name)
    value = {k: join_lines(v) for k, v in fields.items()}
    sections = parse_sections(lines[body_start:])
    return size, kind, tags, alignment, abilities, value, sections


def build(name, lines):
    size, kind, tags, alignment, abilities, f, sections = parse_block(name, lines)
    ac, forms = parse_armor(f["Armor Class"], f["Speed"])
    hp = re.fullmatch(r"(\d+) \(([0-9d +\-−]+)\)", f["Hit Points"])
    dice = hp.group(2).replace("−", "-")
    cr = re.fullmatch(r"(\S+) \(([\d,]+) XP\)", f["Challenge"])
    rating = cr.group(1)
    proficiency = 2 if "/" in rating else max(2, 1 + (int(rating) + 3) // 4)
    monster = {
        "kind": "monster",
        "key": "srd-5.1:" + slug(name),
        "name": name,
        "size": size,
        "type": kind,
        "alignment": alignment,
    }
    if tags:
        monster["tags"] = tags
    monster["ac"] = ac
    monster["hp"] = {"dice": dice, "average": int(hp.group(1))}
    monster["speeds"] = parse_speeds(re.sub(r" \(.* form\)$", "", f["Speed"]))
    if forms:
        monster["forms"] = forms
    monster["abilities"] = abilities
    if "Saving Throws" in f:
        monster["saves"] = {
            m.group(1).lower(): int(m.group(2).replace("−", "-"))
            for m in re.finditer(r"(Str|Dex|Con|Int|Wis|Cha) ([+\-−]\d+)", f["Saving Throws"])
        }
    if "Skills" in f:
        monster["skills"] = {
            m.group(1).lower().replace(" ", "_"): int(m.group(2).replace("−", "-"))
            for m in re.finditer(r"([A-Z][A-Za-z ]+?) ([+\-−]\d+)", f["Skills"])
        }
    modifiers, tags_extra = [], []
    for label, kind_name in (
        ("Damage Vulnerabilities", "vulnerability"),
        ("Damage Resistances", "resistance"),
        ("Damage Immunities", "immunity"),
    ):
        if label in f:
            modifiers += parse_modifiers(kind_name, f[label], tags_extra)
    if modifiers:
        monster["damageModifiers"] = modifiers
    if tags_extra:
        monster["tags"] = monster.get("tags", []) + tags_extra
    if "Condition Immunities" in f:
        immunities = [w for w in re.split(r",\s*(?:and )?|\s+and\s+", f["Condition Immunities"]) if w]
        if any(w not in CONDITIONS for w in immunities):
            raise ValueError("conditions: " + f["Condition Immunities"])
        monster["conditionImmunities"] = ["srd-5.1:" + w for w in immunities]
    if "Senses" in f:
        monster["senses"] = parse_senses(f["Senses"])
    if "Languages" in f:
        monster["languages"] = f["Languages"]
    monster["challenge"] = {
        "cr": int(rating) if "/" not in rating else rating,
        "xp": int(cr.group(2).replace(",", "")),
        "proficiencyBonus": proficiency,
    }
    for key, section in (("traits", "traits"), ("actions", "actions"), ("reactions", "reactions")):
        entries = [
            parse_action(entry_name, text)
            for entry_name, text in sections[section]
            if entry_name is not None
        ]
        if entries:
            monster[key] = entries
    legendary = [e for e in sections["legendary"] if e[0] is not None and e[1]]
    if legendary:
        intro = " ".join(text for _, text in sections["intro"])
        uses = re.search(r"can take (\d+) legendary actions", intro)
        monster["legendaryActions"] = {
            "uses": int(uses.group(1)) if uses else 3,
            "entries": [parse_action(n, t) for n, t in legendary],
        }
    complete_forms(monster)
    return monster


def complete_forms(monster):
    referenced = []
    for section in ("traits", "actions", "reactions"):
        for entry in monster.get(section, []):
            for key in entry.get("forms", []):
                if key not in referenced:
                    referenced.append(key)
    if not referenced and "forms" not in monster:
        return
    base = "humanoid" if "forms" in monster or "humanoid" in referenced else "true"
    forms = monster.get("forms", [])
    known = {form["key"] for form in forms}
    for key in referenced:
        if key != base and key not in known:
            forms.append({"key": key, "name": key.capitalize() + " form"})
    monster["baseForm"] = base
    monster["forms"] = forms
    ordered = {}
    for field, value in monster.items():
        if field not in ("forms", "baseForm"):
            ordered[field] = value
    monster.clear()
    monster.update(ordered)
    monster["baseForm"] = base
    monster["forms"] = forms


def merge(target, patch):
    for key, value in patch.items():
        if isinstance(value, dict) and isinstance(target.get(key), dict):
            merge(target[key], value)
        else:
            target[key] = value


def apply_structure(monsters):
    """Add the engine-readable structure of the tier 1 and tier 2 stat blocks (Ruleset 12.10)."""
    patches = json.loads((Path(__file__).parent / "srd-monster-structure.json").read_text())
    by_slug = {monster["key"].split(":")[1]: monster for monster in monsters}
    for slug_name, sections in patches.items():
        monster = by_slug[slug_name]
        for section, entries in sections.items():
            target = (
                monster["legendaryActions"]["entries"]
                if section == "legendaryActions"
                else monster[section]
            )
            for name, patch in entries.items():
                entry = next((e for e in target if e["name"] == name), None)
                if entry is None:
                    raise ValueError(f"{slug_name}: no {section} entry named {name}")
                merge(entry, patch)


def build_all(pdf_path):
    lines = read_lines(pdf_path)
    out, seen = [], set()
    for name, body in blocks(lines):
        monster = build(name, body)
        if monster["key"] in seen:
            raise ValueError("duplicate key " + monster["key"])
        seen.add(monster["key"])
        out.append(monster)
    apply_structure(out)
    return out


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", type=Path)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--dump", type=Path)
    args = parser.parse_args()
    digest = hashlib.sha256(args.pdf.read_bytes()).hexdigest()
    index_path = ROOT / "app/src/main/resources/content/srd-5.1-monster-source.json"
    if args.check:
        pinned = json.loads(index_path.read_text(encoding="utf-8"))["pdfSha256"]
        if pinned != digest:
            sys.exit("The PDF does not match the pinned monster source")
    monsters = build_all(args.pdf)
    if args.dump:
        args.dump.write_text(json.dumps(monsters, indent=2, ensure_ascii=False), encoding="utf-8")
    target = PACK / "monsters"
    changed = 0
    for monster in monsters:
        path = target / (monster["key"].split(":")[1] + ".json")
        rendered = json.dumps(monster, indent=2, ensure_ascii=False) + "\n"
        if args.check:
            if not path.exists() or path.read_text(encoding="utf-8") != rendered:
                print("differs:", path.name)
                changed += 1
        else:
            target.mkdir(parents=True, exist_ok=True)
            path.write_text(rendered, encoding="utf-8")
    if not args.check:
        index_path.write_text(
            json.dumps(
                {
                    "description": "Source of the SRD 5.1 monster and nonplayer character stat blocks",
                    "edition": EDITIONS.get(digest, "unrecognised SRD 5.1 PDF"),
                    "pdfSha256": digest,
                    "pages": [FIRST_PAGE, LAST_PAGE],
                    "statBlocks": len(monsters),
                    "generator": "deploy/scripts/build_srd_monsters.py",
                    "structure": "deploy/scripts/srd-monster-structure.json",
                },
                indent=2,
            )
            + "\n",
            encoding="utf-8",
        )
    if args.check:
        extra = {p.name for p in target.glob("*.json")} - {m["key"].split(":")[1] + ".json" for m in monsters}
        for name in sorted(extra):
            print("not in source:", name)
            changed += 1
        if changed:
            sys.exit(1)
    print(f"{len(monsters)} stat blocks; source sha256 {digest}")


if __name__ == "__main__":
    main()
