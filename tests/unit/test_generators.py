"""The Python that turns rAthena's sources into tables and queries, on small made-up inputs. That the committed tables
match the real server is a component check (scripts/check-generated.sh)."""
import pathlib
import subprocess
import sys
import tempfile
import unittest

from tests.lib.env import SCRIPTS

sys.path.insert(0, str(SCRIPTS))
import extract_queries  # noqa: E402

try:
    import rathena_data
except ModuleNotFoundError:  # PyYAML, from make setup
    rathena_data = None

ENUM = """
/// @see enum e_job
enum e_job : uint16 {
	JOB_NOVICE,
	JOB_SWORDMAN, // a comment
	OTHER_THING,
	JOB_MAGE,
	JOB_HEX = 0x10,
	JOB_SAME = JOB_MAGE,
	JOB_NEXT,
};
"""


@unittest.skipIf(rathena_data is None, "PyYAML is not installed: make setup, then run through make")
class RathenaData(unittest.TestCase):
    def test_parse_enum(self):
        with tempfile.TemporaryDirectory() as tmp:
            header = pathlib.Path(tmp) / "mmo.hpp"
            header.write_text(ENUM)
            self.assertEqual(rathena_data.parse_enum(header, "enum e_job", "JOB_"), {
                "JOB_NOVICE": 0, "JOB_SWORDMAN": 1, "JOB_MAGE": 3, "JOB_HEX": 16, "JOB_SAME": 3, "JOB_NEXT": 4})

    def test_load_body(self):
        with tempfile.NamedTemporaryFile("w", suffix=".yml") as file:
            file.write("Header:\n  Type: ITEM_DB\nBody:\n  - Id: 501\n")
            file.flush()
            self.assertEqual(rathena_data.load_body(file.name), [{"Id": 501}])

    def test_skill_variant(self):
        self.assertEqual(rathena_data.skill_variant("NV_BASIC"), "NvBasic")


ITEMS = """
Body:
  - {Id: 501, AegisName: Red_Potion, Name: Red Potion, Type: Healing, Script: "itemheal rand(45,65),0;"}
  - {Id: 505, AegisName: Blue_Potion, Name: Blue Potion, Type: Healing, Script: "itemheal 0,rand(40,60);"}
  - {Id: 12071, Name: Fried Monkey Tails, Type: Healing, Script: "sc_start SC_STRFOOD,1200000,6; percentheal 10,2;"}
  - {Id: 12507, Name: Yellow Butterfly Wing, Type: Usable, Script: 'callfunc "F_CashCity",1;'}
  - {Id: 23203, Name: Small Mana Potion, Type: Usable, Script: "sc_start2 SC_S_MANAPOTION,60000,5,5;"}
  - {Id: 22816, Name: True Life Potion, Type: Usable, Script: "sc_start SC_SPEEDUP0,1,1; sc_start2 SC_L_LIFEPOTION,1,1,1;"}
  - {Id: 22913, Name: Weapon +9 Refine Ticket, Type: Usable, Script: "getitem 6228,1;"}
  - {Id: 1767, Name: Arrow of Shadow, Type: Ammo, SubType: Arrow}
  - {Id: 6716, Name: CRI Stone, Type: Card}
  - {Id: 12658, Name: Transformation Scroll, Type: Usable, Script: "transform 1109,1200000;"}
  - {Id: 12684, Name: ASPD Potion, Type: Usable, Script: "sc_start SC_ATTHASTE_CASH,60000,0;"}
  - {Id: 12909, Name: Kafra Card Box, Type: Usable, Script: "getitem 14539,10;"}
  - {Id: 13517, Name: Blue Box, Type: Usable, Script: "getitem 505,10;"}
  - {Id: 13558, Name: Weapon Card Album, Type: Usable, Script: "getrandgroupitem(IG_CARDS);"}
  - {Id: 14539, Name: Shadow Armor Scroll, Type: Usable, Script: "sc_start4 SC_ARMOR_ELEMENT_WATER,1,1;"}
  - {Id: 12013, Name: Shadow Arrow Quiver, Type: Usable, Script: "getitem 1767,500;"}
  - {Id: 14076, Name: 10 Scroll of Shadow Armor Box, Type: Usable, Script: "getitem 14539,10;"}
  - {Id: 100994, Name: Arrow Shadow Cube, Type: Usable, Script: "getitem 24000,1;"}
  - {Id: 2634, Name: Wedding Ring, Type: Armor, Locations: {Both_Accessory: true}}
  - {Id: 603, AegisName: Old_Blue_Box, Name: Old Blue Box, Type: Usable, Script: "getgroupitem(IG_BLUEBOX);"}
  - {Id: 1201, AegisName: Knife, Name: Knife, Type: Weapon, SubType: Dagger, Refineable: true, EquipLevelMin: 1,
     Jobs: {All: true, Mage: false}}
  - {Id: 1250, AegisName: Jur, Name: Jur, Type: Weapon, SubType: Katar, EquipLevelMin: 18, Gender: Female,
     Jobs: {Assassin: true}, Classes: {All_Upper: true}}
  - {Id: 2220, AegisName: Hat, Name: Hat, Type: Armor, Refineable: true, Locations: {Head_Top: true}}
  - {Id: 2601, AegisName: Ring, Name: Ring, Type: Armor, Locations: {Both_Accessory: true}}
  - {Id: 4001, AegisName: Poring_Card, Name: Poring Card, Type: Card, Locations: {Armor: true}}
  - {Id: 4712, AegisName: Inteligence3, Name: INT+3, Type: Card, SubType: Enchant}
  - {Id: 9001, AegisName: Poring_Egg, Name: Poring Egg, Type: Petegg}
  - {Id: 19500, AegisName: C_Hat, Name: Costume Hat, Type: Armor, Locations: {Costume_Head_Top: true}}
"""


# the shape of the server's own: a third job is its second one with a flag, and a mounted one is the client's alone
MAP_HPP = """
#define JOBL_2_1 0x100
#define JOBL_THIRD 0x1000
#define JOBL_FOURTH 0x10000
#define JOBL_UPPER 0x100000
#define JOBL_BABY 0x200000
enum e_mapid : uint64{
	MAPID_NOVICE = 0x0,
	MAPID_SWORDMAN,
	MAPID_WEDDING,
	MAPID_SUPER_NOVICE = JOBL_2_1|MAPID_NOVICE,
	MAPID_KNIGHT,
	MAPID_LORD_KNIGHT = JOBL_UPPER|MAPID_KNIGHT,
	MAPID_RUNE_KNIGHT = JOBL_THIRD|MAPID_KNIGHT,
	MAPID_RUNE_KNIGHT_T = JOBL_THIRD|MAPID_LORD_KNIGHT,
};
"""
MMO_HPP = """
enum e_job {
	JOB_NOVICE,
	JOB_SWORDMAN,
	JOB_KNIGHT = 7,
	JOB_KNIGHT2 = 13,
	JOB_WEDDING = 22,
	JOB_RUNE_KNIGHT_T = 4060,
};
"""
PC_CPP = """
	uint64 class_ = pc_jobid2mapid(sd->status.class_);
}
uint64 pc_jobid2mapid(uint16 b_class)
{
	switch(b_class) {
		case JOB_NOVICE:  return MAPID_NOVICE;
		case JOB_WEDDING: return MAPID_WEDDING;
		case JOB_SWORDMAN:
		case JOB_KNIGHT:  return MAPID_KNIGHT;
		case JOB_RUNE_KNIGHT_T: return MAPID_RUNE_KNIGHT_T;
	}
}
"""


@unittest.skipIf(rathena_data is None, "PyYAML is not installed: make setup, then run through make")
class GameMaster(unittest.TestCase):
    def test_a_line_each_and_one_per_era_where_they_differ(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            for era, level in (("re", 98), ("pre-re", 71)):
                folder = root / "db" / era
                folder.mkdir(parents=True)
                (folder / "item_db_usable.yml").write_text(ITEMS)
                (folder / "item_db_equip.yml").write_text("Body: []\n")
                (folder / "item_db_etc.yml").write_text(
                    "Body:\n  - {Id: 909, Name: Jellopy}\n" if era == "re" else "Body: []\n")
                (folder / "mob_db.yml").write_text(
                    f"Body:\n  - {{Id: 1201, Name: Rybio, Level: {level}}}\n  - {{Id: 1288, Name: Emperium, Level: 90}}\n"
                    "  - {Id: 1039, Name: Baphomet, Level: 81, Class: Boss, Modes: {Mvp: true}}\n"
                    "  - {Id: 1096, Name: Angeling, Level: 20, Class: Boss}\n")
            (root / "conf").mkdir()
            (root / "conf" / "maps_athena.conf").write_text("map: prontera\n//map: gone\nmap: 1@tower\nmap: prontera\n")
            for path, text in (("map/map.hpp", MAP_HPP), ("common/mmo.hpp", MMO_HPP), ("map/pc.cpp", PC_CPP)):
                source = root / "src" / path
                source.parent.mkdir(parents=True, exist_ok=True)
                source.write_text(text)
            out = root / "out.tsv"
            subprocess.run([sys.executable, SCRIPTS / "game-master.py", root, out], check=True, capture_output=True)
            lines = [line.replace("\t", " ") for line in out.read_text().splitlines()[1:]]
        self.assertEqual(lines, [
            "item b 501 use-hp - - Red Potion", "item b 505 use-sp - - Blue Potion", "item b 603 box-other - - Old Blue Box",
            "item r 909 etc - - Jellopy",
            # everybody but the third job of the list, the Mage; the second an Assassin's of the higher tiers
            "item b 1201 weapon-dagger + 1ffffffb/7f/1/0/- Knife", "item b 1250 weapon-katar - 20000/52/18/0/f Jur",
            "item b 1767 ammo-arrow - - Arrow of Shadow",
            "item b 2220 armor-head-top + - Hat", "item b 2601 armor-accessory - - Ring", "item b 2634 armor-accessory - 1fffffff/7f/0/0/m Wedding Ring",
            "item b 4001 card-armor - - Poring Card",
            "item b 4712 enchant - - INT+3", "item b 6716 etc - - CRI Stone", "item b 9001 pet-egg - - Poring Egg",
            # a dish that restores a little too, what heals or travels by a status or a function, a ticket, the element
            "item b 12013 box-ammo - - Shadow Arrow Quiver", "item b 12071 use-statfood - - Fried Monkey Tails",
            "item b 12507 use-travel - - Yellow Butterfly Wing", "item b 12658 use-transform - - Transformation Scroll",
            # by what is in a box, and by its name where that is left to chance
            "item b 12684 use-battle - - ASPD Potion", "item b 12909 box-other - - Kafra Card Box",
            "item b 13517 box-potion - - Blue Box", "item b 13558 box-card - - Weapon Card Album",
            "item b 14076 box-other - - 10 Scroll of Shadow Armor Box",
            "item b 14539 use-scroll - - Shadow Armor Scroll", "item b 19500 costume-head-top - - Costume Hat",
            "item b 22816 use-hp - - True Life Potion", "item b 22913 use-upgrade - - Weapon +9 Refine Ticket",
            "item b 23203 use-sp - - Small Mana Potion", "item b 100994 box-shadow - - Arrow Shadow Cube",
            # never an Emperium: the server refuses it
            "monster b 1039 81 m Baphomet", "monster b 1096 20 b Angeling",
            "monster r 1201 98 - Rybio", "monster c 1201 71 - Rybio", "map b 1@tower", "map b prontera",
            # job, tier; a wedding dress has neither
            "job b 0 0 0", "job b 1 12 0", "job b 7 12 0", "job b 13 12 0", "job b 4060 12 4"])


class Queries(unittest.TestCase):
    def test_split_args_keeps_nested_commas(self):
        self.assertEqual(extract_queries.split_args('"a, b", f(c, d), e'), ['"a, b"', "f(c, d)", "e"])

    def test_call_text_stops_at_its_own_parenthesis(self):
        self.assertEqual(extract_queries.call_text('Sql(a, ")", b(c)) + d', 3), 'a, ")", b(c)')

    def test_literal_joins_strings_and_format_macros(self):
        self.assertEqual(extract_queries.literal('"id = %" PRIu32 " x"'), "id = %u x")
        self.assertIsNone(extract_queries.literal('"a" + b'))

    def test_fill(self):
        tables = {"char_db": "char"}
        fill = extract_queries.fill
        self.assertEqual(fill("SELECT * FROM `%s` WHERE id = %u AND name = '%s'", ["schema_config.char_db", "id", "name"], tables),
                         ("SELECT * FROM `char` WHERE id = 1 AND name = 'x'", None))
        self.assertIsNone(fill("SELECT * FROM `%s`", ["nothing_known"], tables)[0])
        self.assertIsNone(fill("SELECT %s", ["columns"], tables)[0])


if __name__ == "__main__":
    unittest.main()
