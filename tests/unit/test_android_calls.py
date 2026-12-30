"""What the client may call on Android: only a device runs that code, so a wrong call shows up nowhere else."""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CLIENT = ROOT / "client"
ACTIVITY = ROOT / "android/app/src/main/java/io/github/siklyde/nostalre/GameActivity.kt"


def code(path):
    return re.sub(r"//.*", "", path.read_text(encoding="utf-8"))


class AndroidCalls(unittest.TestCase):
    def test_nothing_takes_the_lock_the_event_loop_holds(self):
        """android-activity holds its lock for reading around every winit callback; these three want to write."""
        writers = re.compile(r"\b(set_window_flags|enable_motion_axis|disable_motion_axis)\s*\(")
        sources = [p for part in ("client/src", "lib") for p in (CLIENT / part).rglob("*.rs")]
        self.assertGreater(len(sources), 100)
        self.assertEqual([], [str(p.relative_to(ROOT)) for p in sources if writers.search(code(p))])

    def test_the_activity_has_what_the_client_calls(self):
        """Found by name when it is called: a renamed method builds, and then does nothing."""
        calls = re.findall(r'call_method\(\s*&activity,\s*"(\w+)",\s*"\(Z\)V"', code(CLIENT / "client/src/away.rs"))
        self.assertEqual(["keepScreenOn"], calls)
        self.assertRegex(ACTIVITY.read_text(encoding="utf-8"), r"\n\tfun keepScreenOn\( on: Boolean \) = runOnUiThread")


if __name__ == "__main__":
    unittest.main()
