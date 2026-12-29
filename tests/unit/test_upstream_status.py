"""scripts/upstream-status.sh on small repositories of its own: what it reports, and that it only reports."""
import os
import pathlib
import shutil
import tempfile
import unittest

from tests.lib.env import SCRIPTS, run

IDENTITY = {"GIT_AUTHOR_NAME": "Someone", "GIT_AUTHOR_EMAIL": "s@example.com", "GIT_COMMITTER_NAME": "Someone",
            "GIT_COMMITTER_EMAIL": "s@example.com", "GIT_CONFIG_GLOBAL": "/dev/null"}


class UpstreamStatus(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.theirs, self.ours = pathlib.Path(tmp.name) / "theirs", pathlib.Path(tmp.name) / "ours"
        self.git(None, "init", "-q", "-b", "main", self.theirs)
        self.commit(self.theirs, "a.txt", "one\n", "first")
        self.git(None, "clone", "-q", self.theirs, self.ours)
        (self.ours / "scripts").mkdir()
        for name in ("common.sh", "upstream-status.sh"):
            shutil.copy(SCRIPTS / name, self.ours / "scripts" / name)

    def git(self, repo, *args):
        result = run(["git", *(["-C", repo] if repo else []), *args], env={**os.environ, **IDENTITY})
        self.assertEqual(result.returncode, 0, result.stdout)
        return result.stdout.strip()

    def commit(self, repo, name, text, message):
        (repo / name).parent.mkdir(parents=True, exist_ok=True)
        (repo / name).write_text(text)
        self.git(repo, "add", name)
        self.git(repo, "commit", "-q", "-m", message)

    def status(self, url=None):
        summary = self.ours.parent / "summary.md"
        result = run([self.ours / "scripts" / "upstream-status.sh"], env={
            **os.environ, **IDENTITY, "UPSTREAMS": f". them {url or self.theirs} main", "GITHUB_STEP_SUMMARY": str(summary)})
        # git's own complaints come before it
        self.assertTrue(result.stdout.endswith(summary.read_text()), result.stdout)
        summary.unlink()
        return result

    def test_nothing_new(self):
        result = self.status()
        self.assertEqual(result.returncode, 0)
        self.assertIn("**launcher** from them: nothing new", result.stdout)

    def test_new_commits_with_what_needs_care(self):
        self.commit(self.theirs, "sql-files/main.sql", "CREATE TABLE x;\n", "a table more")
        self.commit(self.ours, "b.txt", "ours\n", "our own")
        before = self.git(self.ours, "rev-parse", "HEAD"), self.git(self.ours, "branch", "-a")
        out = self.status().stdout
        self.assertIn("1 new", out)
        self.assertIn("a table more (Someone,", out)
        self.assertIn("look closely at: sql-files/main.sql", out)
        self.assertIn("merges without conflicts", out)
        self.assertEqual((self.git(self.ours, "rev-parse", "HEAD"), self.git(self.ours, "branch", "-a")), before)
        self.assertFalse((self.ours / "sql-files").exists())

    def test_conflicts(self):
        self.commit(self.theirs, "a.txt", "theirs\n", "their change")
        self.commit(self.ours, "a.txt", "ours\n", "our change")
        self.assertIn("conflicts in: a.txt", self.status().stdout)

    def test_a_ported_commit_is_not_new(self):
        self.commit(self.theirs, "a.txt", "two\n", "ported one")
        self.git(self.ours, "fetch", "-q", "origin")
        self.commit(self.ours, "c.txt", "ours\n", "our own")
        self.git(self.ours, "cherry-pick", "-x", "origin/main")
        self.assertIn("nothing new", self.status().stdout)

    def test_an_unreachable_one_fails_after_the_report(self):
        result = self.status(url=self.theirs / "gone")
        self.assertEqual(result.returncode, 1)
        self.assertIn("could not be fetched", result.stdout)


if __name__ == "__main__":
    unittest.main()
