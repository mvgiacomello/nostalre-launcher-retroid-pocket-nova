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
  - {Id: 501, AegisName: Red_Potion, Name: Red Potion, Type: Healing}
  - {Id: 1201, AegisName: Knife, Name: Knife, Type: Weapon, Refineable: true}
  - {Id: 2220, AegisName: Hat, Name: Hat, Type: Armor, Refineable: true, Locations: {Head_Top: true}}
  - {Id: 2601, AegisName: Ring, Name: Ring, Type: Armor, Locations: {Both_Accessory: true}}
  - {Id: 4001, AegisName: Poring_Card, Name: Poring Card, Type: Card}
  - {Id: 4712, AegisName: Inteligence3, Name: INT+3, Type: Card, SubType: Enchant}
  - {Id: 9001, AegisName: Poring_Egg, Name: Poring Egg, Type: Petegg}
  - {Id: 19500, AegisName: C_Hat, Name: Costume Hat, Type: Armor, Locations: {Costume_Head_Top: true}}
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
            out = root / "out.tsv"
            subprocess.run([sys.executable, SCRIPTS / "game-master.py", root, out], check=True, capture_output=True)
            lines = [line.replace("\t", " ") for line in out.read_text().splitlines()[1:]]
        self.assertEqual(lines, [
            "item b 501 u - Red Potion", "item r 909 e - Jellopy", "item b 1201 w + Knife", "item b 2220 h + Hat",
            "item b 2601 r - Ring", "item b 4001 c - Poring Card", "item b 4712 n - INT+3", "item b 9001 p - Poring Egg",
            "item b 19500 o - Costume Hat",
            # never an Emperium: the server refuses it
            "monster b 1039 81 m Baphomet", "monster b 1096 20 b Angeling",
            "monster r 1201 98 - Rybio", "monster c 1201 71 - Rybio", "map b 1@tower", "map b prontera"])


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
