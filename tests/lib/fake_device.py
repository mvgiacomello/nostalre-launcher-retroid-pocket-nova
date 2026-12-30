"""A Nova that is only files: stand-ins for adb and the Android build tools, so the scripts that touch the device are
tested without one, down to what they must never do. An "APK" here is a small JSON file."""
import json
import os
import pathlib
import sqlite3
import stat
import sys

ADB = r'''#!{python}
import json, os, pathlib, subprocess, sys
root = pathlib.Path({root!r})
state = json.loads((root / "state.json").read_text())
args = sys.argv[1:]
serial = os.environ.get("ANDROID_SERIAL")
if args[:1] == ["-s"]:
    serial, args = args[1], args[2:]
with open(root / "calls.log", "a") as log:
    log.write(" ".join([str(serial or "-")] + args) + "\n")
if args == ["devices"]:
    print("List of devices attached")
    for name, device in state["devices"].items():
        print(name + "\t" + device.get("state", "device"))
    sys.exit()
if serial is None and len(state["devices"]) > 1:
    sys.exit("adb: more than one device/emulator")
serial = serial or next(iter(state["devices"]), None)
device = state["devices"].get(serial) or sys.exit("adb: device not found")
command = " ".join(args[1:])
files = root / "data"
if args[0] == "pull":
    (pathlib.Path(args[2])).write_text((root / "installed.apk").read_text())
elif args[0] == "install":
    (root / "installed.apk").write_text(pathlib.Path(args[-1]).read_text())
    print("Success")
elif command == "getprop ro.product.model":
    print(device["model"] + "\r")
elif command.startswith("pm ") and (root / "deaf").exists():
    sys.exit("cmd: Can't find service: package")
elif command.startswith("pm list packages"):
    # as Android does it: every package with the text in its name
    print("package:com.nostalre.nova.test\r")
    if (root / "installed.apk").exists():
        print("package:com.nostalre.nova\r")
elif command.startswith("pm path"):
    if (root / "installed.apk").exists():
        print("package:/data/app/base.apk\r")
    else:
        sys.exit(1)
elif command.startswith("pidof lib"):
    # one look per line of the file, so a test can have the servers stop while the script waits
    looks = (root / "servers").read_text().splitlines() if (root / "servers").exists() else []
    print(looks[0] if looks else "")
    (root / "servers").write_text("\n".join(looks[1:]))
elif command.startswith("run-as"):
    if not state["debuggable"]:
        sys.exit("run-as: package not debuggable")
    package, _, inner = command[len("run-as "):].partition(" ")
    if "cksum" in inner and (root / "deaf").exists():
        sys.exit("error: closed")
    status = subprocess.run(inner, shell=True, cwd=files).returncode
    if "tar " in inner and (root / "checkpoint").exists():
        # the servers' last changes reach the database just after it was copied
        (root / "checkpoint").unlink()
        import sqlite3
        db = sqlite3.connect(files / "files/save/ragnarok.db")
        db.execute("INSERT INTO char VALUES ('JustMade')"); db.commit(); db.close()
    sys.exit(status)
else:
    sys.exit("fake adb: unexpected " + command)
'''

AAPT2 = r'''#!{python}
import json, sys
apk = json.load(open(sys.argv[3]))
print("package: name='%s' versionCode='%s' versionName='%s' platformBuildVersionName='14'" % (apk["package"], apk["code"], apk["name"]))
'''

APKSIGNER = r'''#!{python}
import json, sys
print("Signer #1 certificate SHA-256 digest: " + json.load(open(sys.argv[-1]))["signer"])
'''

NOVA = "Retroid Pocket Nova"


class FakeDevice:
    def __init__(self, root):
        self.root = pathlib.Path(root)
        self.out = self.root / "out"
        self.backups = self.root / "backups"
        self.out.mkdir(parents=True)
        self.state = {"debuggable": True, "devices": {"NOVA1": {"model": NOVA}}}
        self._program("bin/adb", ADB)
        self._program("sdk/build-tools/36.0.0/aapt2", AAPT2)
        self._program("sdk/build-tools/36.0.0/apksigner", APKSIGNER)
        self.save_state()

    def _program(self, name, text):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text.replace("{python}", sys.executable).replace("{root!r}", repr(str(self.root))))
        path.chmod(path.stat().st_mode | stat.S_IXUSR)

    def save_state(self):
        (self.root / "state.json").write_text(json.dumps(self.state))

    def apk(self, path, package="com.nostalre.nova", code=10, name="0.4.0", signer="aa" * 32):
        path.write_text(json.dumps({"package": package, "code": code, "name": name, "signer": signer}))

    def install(self, **apk):
        self.apk(self.root / "installed.apk", **apk)

    def build(self, **apk):
        self.apk(self.out / "nostalre.apk", **apk)

    def servers(self, *looks):
        """What each look for running servers finds"""
        (self.root / "servers").write_text("\n".join(looks))

    def flag(self, name):
        """deaf: adb is there and the device answers nothing useful; checkpoint: the save changes as it is copied"""
        (self.root / name).write_text("")

    def save(self, world="", characters=("Alma",)):
        folder = self.root / "data" / "files" / "save" / world
        folder.mkdir(parents=True, exist_ok=True)
        with sqlite3.connect(folder / "ragnarok.db") as db:
            db.execute("CREATE TABLE char (name TEXT)")
            db.executemany("INSERT INTO char VALUES (?)", [(c,) for c in characters])
        db.close()
        return folder / "ragnarok.db"

    @property
    def env(self):
        env = {k: v for k, v in os.environ.items() if k not in ("ANDROID_SERIAL", "ADB_SERIAL", "GAME_APP")}
        return {**env, "PATH": f"{self.root / 'bin'}:{env['PATH']}", "ANDROID_HOME": str(self.root / "sdk"),
                "NOSTALRE_OUT": str(self.out), "BACKUPS": str(self.backups)}

    @property
    def calls(self):
        log = self.root / "calls.log"
        return log.read_text().splitlines() if log.exists() else []
