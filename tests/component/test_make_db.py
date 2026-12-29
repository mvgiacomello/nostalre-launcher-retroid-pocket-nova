"""scripts/make-db.sh: the database the app ships and the desktop servers use, from rAthena's MySQL schema"""
import os
import pathlib
import sqlite3
import tempfile
import unittest

from tests.lib.env import RATHENA, SCRIPTS, need, run


class MakeDb(unittest.TestCase):
    def setUp(self):
        need(RATHENA / "sql-files" / "main.sql", "git submodule update --init server")
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.db = pathlib.Path(tmp.name) / "save" / "ragnarok.db"

    def make(self, *args):
        return run([SCRIPTS / "make-db.sh", *args], env={**os.environ, "RA_DB": str(self.db)})

    def sql(self, query):
        db = sqlite3.connect(self.db)
        try:
            with db:
                return db.execute(query).fetchall()
        finally:
            db.close()

    def test_the_apps_database(self):
        self.assertEqual(self.make().returncode, 0)
        # the database alone: its folder goes into the APK as it is
        self.assertEqual([f.name for f in self.db.parent.iterdir()], ["ragnarok.db"])
        self.assertEqual(self.sql("PRAGMA integrity_check"), [("ok",)])
        tables = {name for name, in self.sql("SELECT name FROM sqlite_master WHERE type = 'table'")}
        self.assertLessEqual({"login", "char", "inventory", "storage", "party", "atcommandlog"}, tables)
        # the servers' own account only: the app makes the player's
        self.assertEqual(self.sql("SELECT sex FROM login"), [("S",)])

    def test_test_accounts(self):
        self.make("--test-account")
        self.assertEqual(self.sql("SELECT userid, group_id FROM login WHERE sex != 'S' ORDER BY userid"),
                         [("prober", 99), ("tester", 99)])

    def test_never_replaces_characters_unasked(self):
        self.make()
        self.sql("INSERT INTO `char` (account_id, name) VALUES (2000000, 'Toti')")
        self.assertNotEqual(self.make().returncode, 0)
        self.assertEqual(self.sql("SELECT name FROM `char`"), [("Toti",)])
        self.assertEqual(self.make("--force").returncode, 0)
        self.assertEqual(self.sql("SELECT name FROM `char`"), [])


if __name__ == "__main__":
    unittest.main()
