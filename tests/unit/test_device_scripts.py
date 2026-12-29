"""scripts/build-nova.sh and backup-save.sh against a fake device: what they install, and above all what they refuse."""
import pathlib
import sqlite3
import tempfile
import unittest

from tests.lib.env import SCRIPTS, bash, run
from tests.lib.fake_device import NOVA, FakeDevice


class DeviceCase(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.device = FakeDevice(pathlib.Path(self.tmp.name) / "device")

    def script(self, name, *args, **env):
        return run([SCRIPTS / name, *args], env={**self.device.env, **env})

    def installs(self):
        return [c for c in self.device.calls if " install " in c]


class NovaSerial(DeviceCase):
    def serial(self, **env):
        return bash("nova_serial", env={**self.device.env, **env})

    def test_picks_the_nova_among_other_devices(self):
        self.device.state["devices"] = {"PHONE": {"model": "Pixel 9"}, "NOVA1": {"model": NOVA}}
        self.device.save_state()
        self.assertEqual(self.serial().stdout.strip(), "NOVA1")

    def test_refuses_a_device_that_is_not_a_nova(self):
        self.device.state["devices"] = {"PHONE": {"model": "Pixel 9"}}
        self.device.save_state()
        self.assertNotEqual(self.serial().returncode, 0)
        self.assertNotEqual(self.serial(ADB_SERIAL="PHONE").returncode, 0)

    def test_refuses_an_unauthorized_nova(self):
        self.device.state["devices"] = {"NOVA1": {"model": NOVA, "state": "unauthorized"}}
        self.device.save_state()
        self.assertNotEqual(self.serial().returncode, 0)


class Install(DeviceCase):
    def setUp(self):
        super().setUp()
        self.device.install()
        self.device.build(code=11, name="0.4.1")
        self.device.save()

    def install(self, *args):
        return self.script("build-nova.sh", "--install-only", *args)

    def refused(self, *args):
        result = self.install(*args)
        self.assertNotEqual(result.returncode, 0, result.stdout)
        self.assertEqual(self.installs(), [])
        return result.stdout

    def test_backs_up_then_installs_over_the_old_one(self):
        result = self.install()
        self.assertEqual(result.returncode, 0, result.stdout)
        self.assertEqual(len(self.installs()), 1)
        self.assertIn(" install -r ", self.installs()[0])
        copied = next(i for i, c in enumerate(self.device.calls) if "tar -cf" in c)
        self.assertLess(copied, self.device.calls.index(self.installs()[0]))
        self.assertEqual(len(list(self.device.backups.iterdir())), 1)
        self.assertIn("Installed 0.4.1", result.stdout)

    def test_never_uninstalls_or_clears(self):
        self.install()
        self.device.build(code=12, signer="bb" * 32)
        self.install()
        for call in self.device.calls:
            self.assertNotRegex(call, r"uninstall|pm clear| rm ")

    def test_refuses_another_key(self):
        self.device.build(code=11, signer="bb" * 32)
        self.assertIn("another key", self.refused())

    def test_refuses_another_app(self):
        self.device.build(package="com.nostalre.nova.test")
        self.assertIn("not com.nostalre.nova", self.refused())
        self.refused("--app-id")

    def test_refuses_an_older_version(self):
        self.device.build(code=9)
        self.assertIn("older", self.refused())

    def test_waits_for_the_servers_to_save(self):
        self.device.servers("101 102", "101", "")
        result = self.install()
        self.assertEqual(result.returncode, 0, result.stdout)
        self.assertIn("Close the app", result.stdout)
        looks = [i for i, c in enumerate(self.device.calls) if "pidof" in c]
        self.assertEqual(len(looks), 4)  # and once more after the backup
        self.assertGreater(self.device.calls.index(self.installs()[0]), looks[-1])

    def test_refuses_when_the_app_is_opened_during_the_backup(self):
        self.device.servers("", "101")
        self.assertIn("opened again", self.refused())

    def test_a_device_that_does_not_answer_is_not_a_first_install(self):
        self.device.flag("deaf")
        self.refused()

    def test_a_classic_only_player_is_backed_up_too(self):
        (self.device.root / "data/files/save/ragnarok.db").unlink()
        self.device.save("classic", ("Old",))
        self.assertEqual(self.install().returncode, 0)
        folder, = self.device.backups.iterdir()
        self.assertTrue((folder / "save/classic/ragnarok.db").exists())

    def test_no_backup_no_install(self):
        self.device.state["debuggable"] = False
        self.device.save_state()
        self.assertIn("no backup", self.refused())
        self.assertEqual(self.install("--no-backup").returncode, 0)
        self.assertEqual(len(self.installs()), 1)

    def test_first_install_needs_no_save(self):
        (self.device.root / "installed.apk").unlink()
        self.assertEqual(self.install().returncode, 0)
        self.assertEqual(len(self.installs()), 1)

    def test_installed_but_never_started_has_nothing_to_back_up(self):
        for file in (self.device.root / "data").rglob("*.db"):
            file.unlink()
        self.assertEqual(self.install().returncode, 0)
        self.assertEqual(len(self.installs()), 1)


class Backup(DeviceCase):
    def test_copies_every_world_and_names_the_characters(self):
        self.device.save()
        self.device.save("classic", ("Old", "Older"))
        result = self.script("backup-save.sh")
        self.assertEqual(result.returncode, 0, result.stdout)
        folder = pathlib.Path(result.stdout.splitlines()[-1])
        self.assertIn("2 characters: Old, Older", (folder / "characters.txt").read_text())
        with sqlite3.connect(folder / "save" / "ragnarok.db") as db:
            self.assertEqual(db.execute("SELECT name FROM char").fetchall(), [("Toti",)])
        db.close()

    def test_a_broken_copy_is_no_backup(self):
        save = self.device.save()
        save.write_bytes(save.read_bytes()[:3000])
        result = self.script("backup-save.sh")
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertEqual(list(self.device.backups.iterdir()), [])

    def test_a_save_that_changes_under_the_copy_is_copied_again(self):
        """SQLite's log reaching the database half way: the first copy is whole, and lacks the newest character"""
        self.device.save()
        self.device.flag("checkpoint")
        result = self.script("backup-save.sh")
        self.assertEqual(result.returncode, 0, result.stdout)
        self.assertIn("2 characters: Toti, JustMade", result.stdout)

    def test_no_answer_is_not_no_save(self):
        self.device.save()
        self.device.flag("deaf")
        self.assertEqual(self.script("backup-save.sh").returncode, 1)
        self.assertFalse(self.device.backups.exists())

    def test_no_save_is_its_own_status(self):
        (self.device.root / "data").mkdir()
        self.assertEqual(self.script("backup-save.sh").returncode, 2)


if __name__ == "__main__":
    unittest.main()
