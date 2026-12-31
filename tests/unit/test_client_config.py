"""scripts/client_config.py: what a desktop run of the client reads, from a made-up game folder."""
import json
import os
import pathlib
import tempfile
import unittest

from tests.lib.env import SCRIPTS, run


class ClientConfig(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmp = pathlib.Path(os.path.realpath(tmp.name))
        self.data = self.tmp / "game-data"
        self.file("client/config.sample.json", json.dumps({"bgm_volume": 0.2}))
        self.file("game-data/data.grf")

    def file(self, name, text=""):
        path = self.tmp / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
        return path

    def config(self, era="renewal", **env):
        clean = {k: v for k, v in os.environ.items() if not k.startswith("NOSTALRE_")}
        result = run(["python3", "-I", SCRIPTS / "client_config.py", self.tmp / "client", self.data, self.tmp / "out", era],
                     env={**clean, **env})
        self.assertEqual(result.returncode, 0, result.stdout)
        return json.loads((self.tmp / "client" / "config.json").read_text())

    def loose(self, name):
        return (self.tmp / "out" / "nostalre-data" / name).read_text()

    def test_keeps_what_the_client_saved(self):
        self.file("client/config.json", json.dumps({"bgm_volume": 0.7, "era": "classic"}))
        config = self.config()
        self.assertEqual((config["bgm_volume"], config["era"]), (0.7, "renewal"))

    def test_archives(self):
        self.file("game-data/official_data.grf")
        both = [str(self.data / "data.grf"), str(self.data / "official_data.grf")]
        self.assertEqual(self.config()["grf_paths"], both)
        self.file("game-data/DATA.INI", "[Data]\n2=data.grf\n1=Official_Data.grf\n")
        self.assertEqual([pathlib.Path(p).name for p in self.config()["grf_paths"]], ["Official_Data.grf", "data.grf"])

    def test_nothing_loose(self):
        config = self.config()
        self.assertEqual((config["data_dir"], config["table_dirs"]), (None, []))

    def test_layers(self):
        """The player's own files, then the world's texts, then the common ones"""
        for place, names in {"data": "a", "english/classic/data": "ab", "english/data": "abc"}.items():
            for name in names:
                self.file(f"game-data/{place}/{name}.txt", place)
        config = self.config("classic")
        self.assertEqual([self.loose(f"{n}.txt") for n in "abc"], ["data", "english/classic/data", "english/data"])
        self.assertEqual(config["table_dirs"], [str(self.data / "english" / "data")])
        self.config("renewal")
        self.assertEqual(self.loose("b.txt"), "english/data")

    def test_names_of_the_archives_are_korean(self):
        name = "유저인터페이스"
        self.file(f"game-data/data/{name.encode('cp949').decode('latin-1')}/x.txt", "found")
        self.config()
        self.assertEqual(self.loose(f"{name}/x.txt"), "found")

    def test_the_accounts_of_these_scripts_are_gms(self):
        self.assertIs(self.config()["game_master"], True)

    def test_a_scripted_run_enters_its_character(self):
        self.assertIsNone(self.config()["solo"])
        self.assertEqual(self.config(NOSTALRE_CHAR_ID="150001")["solo"],
                         {"username": "tester", "password": "tester", "char_id": 150001})


if __name__ == "__main__":
    unittest.main()
