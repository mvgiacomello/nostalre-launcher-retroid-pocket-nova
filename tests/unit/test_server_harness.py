"""The harness's reading of a server log: what the server suites pass or fail on"""
import unittest

from tests.lib.servers import free_ports, problems


class Problems(unittest.TestCase):
    def test_finds_errors_warnings_and_failed_queries(self):
        log = "\n".join([
            "[Status]: Loading NPCs...",
            "[Error]: \a",
            "script error on npc/broken.txt line 3",
            "[Warning]: Using the default user/password s1/p1 is NOT RECOMMENDED.",
            "[Warning]: npc_parse: duplicate name",
            "[SQL]: Connected to main database",
            "[SQL]: DB error - no such column: x",
            "[Info]: 'Error' logged in.",
        ])
        self.assertEqual(problems(log), [
            "[Error]: script error on npc/broken.txt line 3",
            "[Warning]: npc_parse: duplicate name",
            "[SQL]: DB error - no such column: x",
        ])
        self.assertEqual(problems(""), [])


class Ports(unittest.TestCase):
    def test_the_client_can_reach_them(self):
        """Above 32767 its packets make them negative"""
        ports = free_ports(5)
        self.assertEqual(len(set(ports)), 5)
        self.assertLess(max(ports), 32768)


if __name__ == "__main__":
    unittest.main()
