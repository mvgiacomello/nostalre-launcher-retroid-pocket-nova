"""nostalre-english as the app runs it: the program itself, on the crate's fixtures. What it writes is compared byte by
byte in the crate's own tests (english/tests/golden.rs); here, what the app relies on: exit codes, messages, and what
is left behind when it fails."""
import json
import os
import pathlib
import tempfile
import unittest

from tests.lib.env import ROOT, need, run

FIXTURES = ROOT / "english" / "tests" / "fixtures"
BIN = pathlib.Path(os.environ.get("CARGO_TARGET_DIR", ROOT / "english" / "target")) / "debug" / "nostalre-english"


class English(unittest.TestCase):
    def setUp(self):
        need(BIN, "cargo build --manifest-path english/Cargo.toml")
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = pathlib.Path(tmp.name)

    def test_import(self):
        out = self.tmp / "data"
        result = run([BIN, "import", FIXTURES / "checkout", FIXTURES / "rathena", out])
        self.assertEqual(result.returncode, 0, result.stdout)
        self.assertRegex(result.stdout, r"copied \d+ files, \d+ items, \d+ skills")
        self.assertTrue((out / "num2itemdisplaynametable.txt").is_file())
        # again, over its own output, as an update does
        self.assertEqual(run([BIN, "import", FIXTURES / "checkout", FIXTURES / "rathena", out]).returncode, 0)

    def test_never_replaces_a_folder_it_did_not_write(self):
        out = self.tmp / "data"
        out.mkdir()
        (out / "mine.txt").write_text("the player's own")
        self.assertNotEqual(run([BIN, "import", FIXTURES / "checkout", FIXTURES / "rathena", out]).returncode, 0)
        self.assertEqual((out / "mine.txt").read_text(), "the player's own")

    def test_needed(self):
        blobs = [str(p.relative_to(FIXTURES / "checkout")) for p in (FIXTURES / "checkout").rglob("*") if p.is_file()]
        listing = self.tmp / "tree.json"
        listing.write_text(json.dumps({"truncated": False, "tree": [{"path": p, "type": "blob"} for p in [*blobs, "README.md"]]}))
        result = run([BIN, "needed", listing])
        self.assertEqual(result.returncode, 0, result.stdout)
        needed = result.stdout.splitlines()
        self.assertTrue(needed)
        self.assertLessEqual(set(needed), set(blobs))
        listing.write_text(json.dumps({"truncated": True, "tree": []}))
        self.assertNotEqual(run([BIN, "needed", listing]).returncode, 0)

    def test_usage(self):
        self.assertNotEqual(run([BIN]).returncode, 0)


if __name__ == "__main__":
    unittest.main()
