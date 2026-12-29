"""The client's network code against the real servers, without the game: nostalRE's session probe
(client/lib/network/examples/session_probe.rs) logs in, makes a character, enters the map, walks and talks. It exits
non-zero on any packet the client cannot frame, parse or handle, so a protocol change on either side shows here.
Needs no game files."""
import os
import pathlib
import unittest

from tests.lib.env import CLIENT, need, run
from tests.lib.servers import Servers, problems

PROBE = pathlib.Path(os.environ.get("CARGO_TARGET_DIR", CLIENT / "target")) / "debug" / "examples" / "session_probe"


class Login(unittest.TestCase):
    def setUp(self):
        need(PROBE, "cd client && cargo build -p nostalre-network --example session_probe")

    def probe(self, servers, *args, password="tester"):
        return run([PROBE, "--login", f"127.0.0.1:{servers.login_port}", "--user", "tester", "--pass", password, *args],
                   timeout=90)

    def new_character_enters_the_world(self, era):
        with Servers(era, name="login") as servers:
            result = self.probe(servers, "--create", "Tester", "--chat", "@warp prontera 150 180", "--seconds", "2")
            self.assertEqual(result.returncode, 0, result.stdout)
            self.assertIn("created Tester in slot 0", result.stdout)
            self.assertIn("walk: moved", result.stdout)
            self.assertTrue(result.stdout.rstrip().endswith("clean"), result.stdout)
            self.assertEqual(servers.sql("SELECT command FROM atcommandlog"), [("@warp prontera 150 180",)])

            # stopped in order, every server ends by itself and the save has it all
            self.assertEqual(servers.stop(), {"map-server": 0, "char-server": 0, "login-server": 0})
            self.assertEqual(servers.sql("SELECT last_map, last_x, last_y, online FROM `char`"), [("prontera", 150, 180, 0)])

            servers.start()
            again = self.probe(servers, "--seconds", "1")
            self.assertEqual(again.returncode, 0, again.stdout)
            self.assertIn("on prontera", again.stdout)
            for server in ("login-server", "char-server", "map-server"):
                self.assertEqual(problems(servers.log(server)), [], server)

    def test_renewal(self):
        self.new_character_enters_the_world("renewal")

    def test_classic(self):
        self.new_character_enters_the_world("classic")

    def test_a_wrong_password_is_refused(self):
        with Servers("renewal", name="password") as servers:
            result = self.probe(servers, "--create", "Tester", "--seconds", "1", password="wrong")
            self.assertNotEqual(result.returncode, 0)
            self.assertEqual(servers.sql("SELECT COUNT(*) FROM `char`"), [(0,)])


if __name__ == "__main__":
    unittest.main()
