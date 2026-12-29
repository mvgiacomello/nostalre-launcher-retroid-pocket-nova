"""The Python that turns rAthena's sources into tables and queries, on small made-up inputs. That the committed tables
match the real server is a component check (scripts/check-generated.sh)."""
import pathlib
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
