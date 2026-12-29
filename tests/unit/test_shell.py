"""The shell helpers every script shares (scripts/common.sh) and the build scripts' options, in the system's own bash:
3.2 on macOS, where several of these broke."""
import os
import pathlib
import socket
import tempfile
import threading
import time
import unittest

from tests.lib.env import ROOT, SCRIPTS, bash, run


class Common(unittest.TestCase):
    def test_port_open(self):
        with socket.create_server(("127.0.0.1", 0)) as server:
            port = server.getsockname()[1]
            self.assertEqual(bash(f"port_open {port}").returncode, 0)
        self.assertNotEqual(bash(f"port_open {port}").returncode, 0)

    def test_wait_for_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            log = pathlib.Path(tmp) / "map.log"  # not there yet, as at a server's start
            threading.Timer(1, lambda: log.write_text("[Status]: ready [now]\n")).start()
            self.assertEqual(bash(f'wait_for_line 10 "ready [now]" "{log}"').returncode, 0)
            started = time.monotonic()
            self.assertEqual(bash(f'wait_for_line 1 "never" "{log}" || echo gave up').stdout, "gave up\n")
            self.assertLess(time.monotonic() - started, 5)

    def test_grep_matches_like_grep_aoP(self):
        with tempfile.NamedTemporaryFile() as file:
            file.write(b"\xff Done loading '3173' NPCs\nplayer 1, player 22\n")
            file.flush()
            self.assertEqual(bash(f"""grep_matches "loading '\\K\\d+(?=' NPCs)" "{file.name}" """).stdout, "3173\n")
            self.assertEqual(bash(f"""grep_matches 'player \\K\\d+' "{file.name}" """).stdout, "1\n22\n")
            self.assertEqual(bash(f"""grep_matches 'nobody' < "{file.name}" """).stdout, "")

    def test_eras_have_their_own_servers_and_database(self):
        show = 'echo "${HOST_BIN#$OUT/} ${HOST_DB#$OUT/}"'
        self.assertEqual(bash(show, {"NOSTALRE_ERA": "renewal"}).stdout, "host/bin db\n")
        self.assertEqual(bash(show, {"NOSTALRE_ERA": "classic"}).stdout, "host/bin-classic db-classic\n")

    def test_the_other_worlds_servers_are_noticed(self):
        with tempfile.TemporaryDirectory() as tmp, socket.create_server(("127.0.0.1", 0)) as server:
            port, env = server.getsockname()[1], {"NOSTALRE_OUT": tmp, "NOSTALRE_ERA": "classic"}
            self.assertNotEqual(bash(f"other_world_runs {port}", env).returncode, 0)  # nobody's we started
            (pathlib.Path(tmp) / "logs").mkdir()
            era = pathlib.Path(tmp) / "logs" / "servers-era"
            era.write_text("renewal\n")
            self.assertEqual(bash(f"other_world_runs {port}", env).returncode, 0)
            era.write_text("classic\n")
            self.assertNotEqual(bash(f"other_world_runs {port}", env).returncode, 0)
            era.write_text("renewal\n")  # left from a run that is over
        self.assertNotEqual(bash(f"other_world_runs {port}", env).returncode, 0)

    def test_stage_server_leaves_local_settings_out(self):
        with tempfile.TemporaryDirectory() as tmp:
            checkout, stage = pathlib.Path(tmp) / "checkout", pathlib.Path(tmp) / "stage"
            for file in ("conf/a.conf", "conf/import-tmpl/battle_conf.txt", "conf/msg_conf/import-tmpl/map.conf",
                         "db/import-tmpl/item_db.yml", "npc/a.txt", "src/not-shipped.cpp"):
                (checkout / file).parent.mkdir(parents=True, exist_ok=True)
                (checkout / file).write_text(file)
            run(["git", "init", "-q", checkout])
            run(["git", "-C", checkout, "add", "-A"])
            (checkout / "conf/import").mkdir()
            (checkout / "conf/import/battle_conf.txt").write_text("my own rates")
            result = bash(f'stage_server "{stage}"', {"RATHENA_DIR": str(checkout)})
            self.assertEqual(result.returncode, 0, result.stdout)
            self.assertEqual((stage / "conf/import/battle_conf.txt").read_text(), "conf/import-tmpl/battle_conf.txt")
            self.assertTrue((stage / "db/import/item_db.yml").exists())
            self.assertFalse((stage / "src").exists())


class Options(unittest.TestCase):
    """Refused before anything is built"""

    def refused(self, script, *args, **env):
        result = run([SCRIPTS / script, *args], env={**os.environ, **env}, timeout=20)
        self.assertNotEqual(result.returncode, 0)
        return result.stdout

    def test_unknown_ones(self):
        self.assertIn("unknown option", self.refused("build-apk.sh", "--fast"))
        self.assertIn("unknown part", self.refused("build-apk.sh", "--only", "client,servers"))
        self.assertIn("unknown era", self.refused("build-server.sh", "host", "pre-re"))
        self.assertIn("unknown target", self.refused("build-server.sh", "windows"))
        self.assertIn("unknown check", self.refused("lint.sh", "spelling"))

    def test_the_app_is_only_built_in_out(self):
        self.assertIn("NOSTALRE_OUT", self.refused("build-apk.sh", NOSTALRE_OUT="/nonexistent"))


class Repository(unittest.TestCase):
    def test_no_game_files_or_keys_are_tracked(self):
        files = run(["git", "-C", ROOT, "ls-files"]).stdout.splitlines()
        self.assertGreater(len(files), 50)
        kinds = (".grf", ".gpf", ".jks", ".keystore", ".apk", ".db", ".rsw", ".gnd", ".spr", ".act", ".rsm")
        # the importer's fixtures are named like game files and hold a few made-up bytes
        self.assertEqual([f for f in files if f.lower().endswith(kinds)
                          and not (f.startswith("english/tests/fixtures/") and (ROOT / f).stat().st_size < 200)], [])

    def test_scripts_are_executable(self):
        files = run(["git", "-C", ROOT, "ls-files", "-s", "scripts/*.sh"]).stdout.splitlines()
        # common.sh is sourced, but upstream has it executable too
        self.assertEqual([f for f in files if not f.startswith("100755")], [])


if __name__ == "__main__":
    unittest.main()
