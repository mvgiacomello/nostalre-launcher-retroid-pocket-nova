"""grf-server as the hub uses it: a real process over HTTP, on a made-up archive"""
import http.client
import pathlib
import struct
import subprocess
import tempfile
import time
import unittest
import zlib

from tests.lib.env import OUT, need
from tests.lib.servers import free_ports


def grf(path, files):
    """A 0x200 archive (tests/unit/cpp covers the 0x300 format and encrypted entries)"""
    body = table = b""
    for name, data in files.items():
        packed = zlib.compress(data)
        padded = packed.ljust((len(packed) + 7) // 8 * 8, b"\0")
        table += name + b"\0" + struct.pack("<IIIBI", len(packed), len(padded), len(data), 1, len(body))
        body += padded
    packed = zlib.compress(table)
    header = b"Master of Magic".ljust(30, b"\0") + struct.pack("<IIII", len(body), 0, len(files) + 7, 0x200)
    path.write_bytes(header + body + struct.pack("<II", len(packed), len(table)) + packed)


class Bridge(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        need(OUT / "host" / "bin" / "grf-server", "scripts/build-bridge.sh host")
        cls.tmp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(cls.tmp.cleanup)
        root = pathlib.Path(cls.tmp.name)
        game, english = root / "game", root / "english"
        (game / "data").mkdir(parents=True)
        (english / "data").mkdir(parents=True)
        grf(root / "game" / "data.grf", {
            b"data\\only-grf.txt": b"archive",
            b"data\\over.txt": b"archive",
            b"data\\\xc0\xaf\xc0\xfa.txt": "유저".encode("cp949"),
        })
        (game / "data" / "over.txt").write_bytes(b"game folder")
        (english / "data" / "over.txt").write_bytes(b"english")
        (english / "data" / "english.txt").write_bytes(b"english")
        (root / "secret.txt").write_bytes(b"outside")
        cls.port, = free_ports(1)
        cls.server = subprocess.Popen(
            [OUT / "host" / "bin" / "grf-server", game, str(cls.port), "--loose", english, game / "data.grf"],
            stderr=subprocess.PIPE, text=True)
        cls.addClassCleanup(cls.stop)
        deadline = time.monotonic() + 20
        for line in cls.server.stderr:
            if "listening" in line:
                return
            assert time.monotonic() < deadline, "grf-server did not start"
        raise AssertionError("grf-server exited")

    @classmethod
    def stop(cls):
        cls.server.terminate()
        cls.server.wait(10)
        cls.server.stderr.close()

    def ask(self, method, path, body=None, headers=None):
        connection = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        self.addCleanup(connection.close)
        connection.request(method, path, body, headers or {})
        response = connection.getresponse()
        return response.status, response.read()

    def test_layers(self):
        self.assertEqual(self.ask("GET", "/data/only-grf.txt"), (200, b"archive"))
        self.assertEqual(self.ask("GET", "/data/over.txt"), (200, b"game folder"))
        self.assertEqual(self.ask("GET", "/data/english.txt"), (200, b"english"))
        self.assertEqual(self.ask("GET", "/data/none.txt"), (404, b""))

    def test_korean_names(self):
        # À¯Àú: the name's CP949 bytes as Latin-1 characters, percent-encoded as UTF-8
        self.assertEqual(self.ask("GET", "/data/%C3%80%C2%AF%C3%80%C3%BA.txt"), (200, "유저".encode("cp949")))

    def test_search(self):
        status, found = self.ask("POST", "/", "filter=data%2Fo.*txt")
        self.assertEqual((status, sorted(found.split(b"\n"))), (200, [b"data/only-grf.txt", b"data/over.txt"]))
        self.assertEqual(self.ask("POST", "/", "filter=%28"), (200, b""))  # not a regex

    def test_stays_in_its_folders(self):
        for path in ("/../secret.txt", "/data/../../secret.txt", "/%2e%2e/secret.txt"):
            self.assertEqual(self.ask("GET", path)[0], 404, path)

    def test_only_answers_this_device(self):
        self.assertEqual(self.ask("GET", "/data/over.txt", headers={"Origin": "https://example.com"}), (403, b""))
        self.assertEqual(self.ask("GET", "/data/over.txt", headers={"Origin": "http://localhost:1234"})[0], 200)

    def test_keeps_the_connection(self):
        connection = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        self.addCleanup(connection.close)
        connection.connect()
        first = connection.sock
        for _ in range(3):
            connection.request("GET", "/data/only-grf.txt")
            self.assertEqual(connection.getresponse().read(), b"archive")
        self.assertIs(connection.sock, first)


if __name__ == "__main__":
    unittest.main()
