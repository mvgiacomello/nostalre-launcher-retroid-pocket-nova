"""The app's supervisor over real servers of both eras: the Kotlin suite RealServersTest, which skips itself where the
servers, the database or the session probe are not built. `make test-unit-kotlin` has none of them on a clean machine, so
here they are there, and a skip is a failure."""
import os
import pathlib
import unittest
import xml.etree.ElementTree as xml

from tests.lib.env import CLIENT, OUT, RATHENA, ROOT, SCRIPTS, bash, need, run, server_bin

SUITE = "io.github.siklyde.nostalre.RealServersTest"
RESULTS = ROOT / "android" / "app" / "build" / "test-results" / "testDebugUnitTest" / f"TEST-{SUITE}.xml"


class AppServers(unittest.TestCase):
    def test_the_supervisor(self):
        if (OUT, RATHENA, CLIENT) != (ROOT / "out", ROOT / "server", ROOT / "client"):
            self.skipTest("the suite uses this checkout's own servers: unset NOSTALRE_OUT, RATHENA_DIR and NOSTALRE_DIR")
        need(pathlib.Path(bash('echo "$SDK"').stdout.strip()) / "platforms", "the Android SDK, or set ANDROID_HOME")
        need(CLIENT / "target" / "debug" / "examples" / "session_probe", "make build-host")
        for era in ("renewal", "classic"):
            need(server_bin(era) / "map-server", "make build-host")
        database = OUT / "build" / "apk" / "assets" / "ragnarok.db"  # where the app's build leaves it
        if not database.exists():
            made = run([SCRIPTS / "make-db.sh"], env={**os.environ, "RA_DB": str(database)})
            self.assertEqual(made.returncode, 0, made.stdout)

        RESULTS.unlink(missing_ok=True)
        # --rerun: Gradle does not know that the servers are what is tested
        result = bash(f'cd "$ROOT/android" && ./gradlew --quiet testDebugUnitTest --rerun --tests {SUITE}', timeout=1500)
        self.assertEqual(result.returncode, 0, result.stdout[-6000:])
        suite = xml.parse(RESULTS).getroot()
        self.assertGreater(int(suite.get("tests")), 0)
        self.assertEqual(suite.get("skipped"), "0", "are the ports 26900, 26121 or 25121 in use?")


if __name__ == "__main__":
    unittest.main()
