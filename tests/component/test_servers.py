"""Each server of each era loads all of its data and stops by itself (--run-once), with no error or warning of its own:
a broken NPC script, a bad YAML entry, a query SQLite does not take or a binary of the wrong era."""
import unittest

from tests.lib.servers import Servers, problems


class RunOnce(unittest.TestCase):
    def loads(self, era):
        servers = Servers(era, name="run-once")
        self.addCleanup(servers.close)
        for server in ("login-server", "char-server", "map-server"):
            result = servers.run_once(server)
            (servers.logs / f"{server}.log").write_text(result.stdout)
            if result.returncode or problems(result.stdout):
                self.fail(f"{era} {server} exited with {result.returncode}: {problems(result.stdout)[:20]}\n"
                          f"logs: {servers.keep_logs()}")
        return result.stdout

    def test_renewal(self):
        self.assertIn("npc/re/", self.loads("renewal"))

    def test_classic(self):
        log = self.loads("classic")
        self.assertNotIn("npc/re/", log)
        self.assertNotIn("db/re/", log)

    def test_a_broken_npc_is_noticed(self):
        """The check itself: what it must catch"""
        servers = Servers("renewal", name="broken-npc")
        self.addCleanup(servers.close)
        (servers.data / "npc" / "broken.txt").write_text("prontera,150,150,4\tscript\tBroken\t100,{\n\tmes \"no end\"\n}\n")
        servers.imports("map_conf.txt", "npc: npc/broken.txt\n")
        self.assertEqual(problems(servers.run_once("map-server").stdout), ["[Error]: script error on npc/broken.txt line 3"])


if __name__ == "__main__":
    unittest.main()
