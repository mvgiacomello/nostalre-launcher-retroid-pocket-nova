"""The device test's own logic (scripts/test-nova.sh, tests/device/check_log.py) on a made-up Nova: what it reports, and
above all that it never touches the real app. That the real hub and game answer as this one does only a run on the
device can say."""
import pathlib
import sys
import tempfile
import unittest

from tests.lib.env import RATHENA, ROOT, SCRIPTS, need, run
from tests.lib.fake_device import FakeDevice

sys.path.insert(0, str(ROOT / "tests" / "device"))
import check_log  # noqa: E402

TEST_APP, REAL_APP = "com.nostalre.nova.test", "com.nostalre.nova"
WARN = "2026-01-01T00:00:00Z  WARN "
CLEAN = "\n".join(["2026-01-01T00:00:00Z  INFO nostalre_game::map_loader: Map %s.rsw indoor=false" % m
                   for m in ("prontera", "geffen", "payon", "prt_fild08", "pay_dun00")]
                  + ["INFO script shot 10-arrived", "INFO script: Quit"])

# answers the hub's keys the way the app does
ADB = r'''#!{python}
import os, pathlib, sqlite3, subprocess, sys
root = pathlib.Path({root!r})
args = sys.argv[1:]
if args[:1] == ["-s"]:
    args = args[2:]
args = [a for a in args if a != "-T"]
command = " ".join(args[1:])
with open(root / "calls.log", "a") as log:
    log.write(" ".join(args) + "\n")
app = root / "app"
shared = root / "shared"
def db(sql):
    connection = sqlite3.connect(app / "files/save/ragnarok.db")
    connection.execute(sql); connection.commit(); connection.close()
if args == ["devices"]:
    print("List of devices attached\nNOVA1\tdevice")
elif args[0] == "install":
    app.mkdir()
elif args[0] == "uninstall":
    subprocess.run(["rm", "-rf", app]); sys.exit(0)
elif args[0] == "pull":
    subprocess.run(["cp", "-R", shared, args[2]])
elif args[0] == "logcat":
    if "-d" in args and (root / "crash").exists(): print((root / "crash").read_text())
elif command == "getprop ro.product.model":
    print("Retroid Pocket Nova\r")
elif command.startswith("pidof lib"):
    if (root / "servers").exists(): print("4242")
elif command.startswith("pidof "):
    looks = root / "game-looks"
    n = int(looks.read_text()) if looks.exists() else 0
    if n > 0:
        looks.write_text(str(n - 1)); print("77")
elif command.startswith("dumpsys window"):
    print("isKeyguardShowing=" + ("true" if (root / "locked").exists() else "false"))
elif command.startswith("cd '/sdcard/nostalRE Nova'"):
    if shared.exists():
        for f in sorted(shared.rglob("*")):
            if f.is_file(): print(f"{f.read_text()}  ./{f.name}")
elif command.startswith("ls "):
    sys.exit(0)
elif command == "rm -rf '/sdcard/nostalRE Nova test'":
    pass
elif command.startswith("uiautomator dump"):
    print('<node class="android.widget.Button" bounds="[0,0][9,9]" /><node class="android.widget.EditText" bounds="[100,200][300,240]" />')
elif command.startswith("screencap"):
    print("png")
elif command.startswith("am start"):
    (app / "files/logs").mkdir(parents=True)
    (app / "files/logs/map-server.log").write_text("[Status]: Map-server connected to char-server\n")
    if (root / "touches-backups").exists(): (shared / "new.zip").write_text("rotated")
elif command == "input keyevent KEYCODE_BUTTON_START":
    db("INSERT INTO `char` (account_id, name, last_map, online) VALUES (2000000, 'NovaTest', 'prontera', 0)")
elif command == "input keyevent KEYCODE_BUTTON_A":
    (app / "files/client.log").write_text((root / "client.log").read_text())
    (root / "game-looks").write_text((root / "looks").read_text())
elif command.startswith("run-as com.nostalre.nova.test "):
    inner = command[len("run-as com.nostalre.nova.test "):]
    sys.exit(subprocess.run(inner, shell=True, cwd=app).returncode)
elif command.startswith("run-as com.nostalre.nova cat shared_prefs/game.xml"):
    print('<string name="game_dir">/storage/emulated/0/My RO</string>')
elif command.split()[0] in ("am", "input", "appops", "pm"):
    pass
else:
    sys.exit("fake adb: unexpected " + " ".join(args))
'''


class CheckLog(unittest.TestCase):
    def test_a_clean_run(self):
        self.assertEqual(check_log.findings(CLEAN, maps=["prontera", "geffen"]), [])

    def test_missing_files_but_the_known_ones(self):
        log = "\n".join([CLEAN,
            WARN + "nostalre_renderer::texture: Failed to load texture data/texture/a b.bmp: io error: file not found in archive: x",
            WARN + "nostalre_renderer::effect::str_pipeline: STR file missing (tried 1 name(s)): ring4 (data/x.str: io error)",
            WARN + "nostalre_audio::manager: sound not found: data/wav/new.wav",
            WARN + "somewhere: no luck: file not found in archive: data/sprite/x.spr"])
        self.assertEqual(check_log.findings(log, known={"ring4"}),
                         ["missing: data/texture/a b.bmp", "missing: data/wav/new.wav", "missing: data/sprite/x.spr"])

    def test_panic_unfinished_script_and_lost_maps(self):
        log = "INFO script: Wait(5s)\nERROR nostalre_client: panicked at src/x.rs:1\n"
        self.assertEqual(check_log.findings(log, maps=["payon"]), [
            "panic: ERROR nostalre_client: panicked at src/x.rs:1",
            "the script did not finish; its last step: Wait(5s)",
            "map never loaded: payon"])

    def test_the_known_list_reads(self):
        self.assertIn("ring4", check_log.read_known(ROOT / "tests/device/known-missing.txt"))


class TestNova(unittest.TestCase):
    def setUp(self):
        need(RATHENA / "sql-files" / "main.sql", "git submodule update --init server")
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = pathlib.Path(tmp.name)
        self.device = FakeDevice(self.root)
        self.device._program("bin/adb", ADB)
        self.device._program("bin/sleep", "#!/bin/sh\nexec /bin/sleep 0.05\n")  # this device answers at once
        self.apk = self.root / "test.apk"
        self.device.apk(self.apk, package=TEST_APP)
        self.set("client.log", CLEAN)
        self.set("looks", "3")
        (self.root / "shared").mkdir()
        self.set("shared/save.zip", "mine")

    def set(self, name, text=""):
        (self.root / name).write_text(text)

    def go(self, *args):
        return run([SCRIPTS / "test-nova.sh", "--apk", self.apk, *args], env=self.device.env, timeout=120)

    def tearDown(self):
        """Whatever happened: the real app only ever had its game folder's name read"""
        for call in self.device.calls:
            words = call.replace("/", " ").replace("'", " ").split()
            if REAL_APP in words:
                self.assertEqual(call, f"shell run-as {REAL_APP} cat shared_prefs/game.xml")

    def test_a_good_run(self):
        result = self.go()
        self.assertEqual(result.returncode, 0, result.stdout)
        self.assertIn("PASSED", result.stdout)
        self.assertIn("shell input tap 200 220", self.device.calls)
        self.assertIn("ls '/storage/emulated/0/My RO/data.grf'", "\n".join(self.device.calls))
        folder, = (self.device.out / "nova-test").iterdir()
        self.assertTrue((folder / "10-arrived.png").exists())
        self.assertEqual((folder / "shared-backups" / "save.zip").read_text(), "mine")
        self.assertFalse((self.root / "app").exists())  # the test app is gone again

    def test_a_new_missing_file_fails(self):
        self.set("client.log", CLEAN + "\n" + WARN + "a::b: sound not found: data/wav/new.wav")
        result = self.go()
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("missing: data/wav/new.wav", result.stdout)

    def test_a_crash_fails(self):
        self.set("crash", f"Fatal signal 11 in {TEST_APP}:game")
        result = self.go()
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("a crash is in", result.stdout)

    def test_a_game_that_ends_early_fails(self):
        self.set("client.log", "INFO script: Wait(5s)")
        result = self.go()
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("the game ended before its script did", result.stdout)

    def test_changed_backups_fail(self):
        self.set("touches-backups")
        result = self.go()
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("the shared backup folder changed", result.stdout)

    def test_refuses(self):
        for name, says in (("servers", "a game is running"), ("locked", "is locked")):
            self.set(name)
            result = self.go()
            (self.root / name).unlink()
            self.assertEqual(result.returncode, 1)
            self.assertIn(says, result.stdout)
        self.device.apk(self.apk, package=REAL_APP)
        self.assertIn("is not the test app", self.go().stdout)
        self.assertFalse([c for c in self.device.calls if c.startswith(("install", "uninstall"))])


if __name__ == "__main__":
    unittest.main()
