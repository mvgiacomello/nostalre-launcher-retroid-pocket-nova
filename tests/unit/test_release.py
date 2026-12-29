"""scripts/release.sh around a stand-in for the build: which files it leaves, and what it refuses."""
import hashlib
import os
import pathlib
import shutil
import tempfile
import unittest

from tests.lib.env import SCRIPTS, run

GIT = ["git", "-c", "user.name=Someone", "-c", "user.email=s@example.com"]
# makes the APK the real one would: signed with a key, unsigned when asked, none otherwise
BUILD = """#!/usr/bin/env bash
out="$(cd "$(dirname "$0")/.." && pwd)/out"; mkdir -p "$out"
echo "$*" > "$out/options"
if [ -n "${KEY:-}" ]; then echo signed > "$out/nostalre.apk"
elif [[ " $* " == *" --unsigned "* ]]; then echo unsigned > "$out/nostalre-unsigned.apk"
else exit 1; fi
"""
APKSIGNER = """#!/usr/bin/env bash
grep -q '^signed' "${@: -1}" && echo "Signer #1 certificate SHA-256 digest: c0ffee"
"""


class Release(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = pathlib.Path(tmp.name) / "checkout"
        self.sdk = pathlib.Path(tmp.name) / "sdk"
        (self.root / "scripts").mkdir(parents=True)
        for name in ("common.sh", "release.sh"):
            shutil.copy(SCRIPTS / name, self.root / "scripts" / name)
        self.program(self.root / "scripts" / "build-apk.sh", BUILD)
        self.program(self.sdk / "build-tools" / "36.0.0" / "apksigner", APKSIGNER)
        gradle = self.root / "android" / "app" / "build.gradle.kts"
        gradle.parent.mkdir(parents=True)
        gradle.write_text('\t\tversionCode = 11\n\t\tversionName = "0.5.0"\n')
        (self.root / ".gitignore").write_text("/out/\n/client/\n/server/\n")
        for repo in (self.root / "client", self.root / "server", self.root):
            repo.mkdir(exist_ok=True)
            run([*GIT, "init", "-q", repo])
            run([*GIT, "-C", repo, "add", "."])
            run([*GIT, "-C", repo, "commit", "-q", "--allow-empty", "-m", "all"])

    def program(self, path, text):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
        path.chmod(0o755)

    def release(self, *args, key=""):
        env = {k: v for k, v in os.environ.items() if k not in ("NOSTALRE_OUT", "NOSTALRE_DIR", "RATHENA_DIR")}
        return run([self.root / "scripts" / "release.sh", *args], env={**env, "ANDROID_HOME": str(self.sdk), "KEY": key})

    def files(self):
        folder = self.root / "out" / "release"
        return {p.name: p.read_text() for p in folder.iterdir()} if folder.exists() else {}

    def test_signed(self):
        result = self.release("--tag", "nova-v0.5.0", key="mine")
        self.assertEqual(result.returncode, 0, result.stdout)
        files = self.files()
        name = "nostalre-nova-0.5.0-arm64.apk"
        self.assertEqual(sorted(files), ["SHA256SUMS", name, "notes.md"])
        self.assertEqual(files["SHA256SUMS"], f"{hashlib.sha256(files[name].encode()).hexdigest()}  {name}\n")
        self.assertNotIn("Unsigned", files["notes.md"])
        self.assertIn("c0ffee", files["notes.md"])
        for repo in ("", "client", "server"):
            self.assertIn(run(["git", "-C", self.root / repo, "rev-parse", "HEAD"]).stdout.strip(), files["notes.md"])
        self.assertEqual((self.root / "out" / "options").read_text(), "--classic --release\n")

    def test_without_a_key(self):
        self.assertNotEqual(self.release().returncode, 0)
        self.assertEqual(self.files(), {})

    def test_unsigned_says_so(self):
        # the last signed build must not be taken for this one
        self.assertEqual(self.release(key="mine").returncode, 0)
        result = self.release("--allow-unsigned")
        self.assertEqual(result.returncode, 0, result.stdout)
        files = self.files()
        self.assertEqual(files["nostalre-nova-0.5.0-arm64-unsigned.apk"], "unsigned\n")
        self.assertTrue(files["notes.md"].startswith("> **Unsigned build.**"))

    def test_another_versions_tag(self):
        result = self.release("--tag", "nova-v0.4.0", key="mine")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("expected nova-v0.5.0", result.stdout)
        self.assertEqual(self.files(), {})

    def test_uncommitted_changes(self):
        with open(self.root / "scripts" / "common.sh", "a") as script:
            script.write("# changed\n")
        self.assertIn("uncommitted", self.release(key="mine").stdout)
        self.assertEqual(self.files(), {})


if __name__ == "__main__":
    unittest.main()
