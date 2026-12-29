"""Paths the suites share, and how they skip. Plain Python 3.9 (macOS's own) and its standard library."""
import os
import pathlib
import subprocess
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRIPTS = ROOT / "scripts"
OUT = pathlib.Path(os.environ.get("NOSTALRE_OUT", ROOT / "out"))
RATHENA = pathlib.Path(os.environ.get("RATHENA_DIR", ROOT / "server"))
CLIENT = pathlib.Path(os.environ.get("NOSTALRE_DIR", ROOT / "client"))
# where a failed run leaves its logs, for whoever (or whatever CI) reads the failure
ARTIFACTS = OUT / "test-artifacts"


def server_bin(era):
    return OUT / "host" / ("bin" if era == "renewal" else "bin-classic")


def need(path, how):
    """A build the test uses. Missing: skipped on a developer's machine, a failure with TEST_STRICT=1 (CI), where a
    suite that quietly tests nothing would look green."""
    if pathlib.Path(path).exists():
        return
    message = f"{path} is missing: {how}"
    if os.environ.get("TEST_STRICT") == "1":
        raise AssertionError(message)
    raise unittest.SkipTest(message)


def run(args, **kwargs):
    """subprocess.run with the output as text, for asserting on"""
    kwargs.setdefault("timeout", 120)
    return subprocess.run([str(a) for a in args], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
                          errors="replace", **kwargs)


def bash(code, env=None, **kwargs):
    """bash with scripts/common.sh sourced: the system's own bash, so macOS runs 3.2 as the scripts do there"""
    return run(["/usr/bin/env", "bash", "-c", f'set -euo pipefail; source "{SCRIPTS}/common.sh"; {code}'],
               env={**os.environ, **(env or {})}, **kwargs)
