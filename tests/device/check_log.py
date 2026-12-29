#!/usr/bin/env python3
"""Whether a run of the game was clean, from its client.log: no panic, the script finished, every map loaded, and no file
missing that is not known to be (known-missing.txt).

Usage: check_log.py <client.log> [--known FILE] [--maps a,b,c]
Prints what is wrong, one finding a line; exits 1 when there is any."""
import argparse
import pathlib
import re
import sys

LEVEL = re.compile(r"^\S+\s+(?P<level>WARN|ERROR)\s+(?P<target>[\w:]+): (?P<message>.*)$")
# how the client words a file it could not get or read; the group is the file. tests/unit/test_device_e2e.py holds these
# against the client's source
MISSING = [re.compile(p) for p in (
    r"Failed to (?:load|decode) texture (.+?)(?:: .*)?$",
    r"Failed to (?:read|parse) (?:SPR|ACT|IMF|RSM|RSW|GND|palette) (\S.*?)(?:: .*)?$",
    r"(?:Minimap texture|sound|cart sprite|Body palette|Head palette|falcon sprite) not found: (.+)$",
    r"failed to decode (?:sound|bgm) (.+?)(?:: .*)?$",
    r"(?:Effect SPR|Effect ACT|STR texture)(?: \w+)* (?:missing|failed): (.+?)(?: \(.*)?$",
    r"STR file missing(?: \(tried \d+ name\(s\)\))?: (\S+)",
    r"(?:trap model|gr2 container) parse failed (?:for )?(.+?)(?:: .*)?$",
    r"no player sprite for gid=\d+ (job=\d+)",
    r"(No sprite path for id \d+)",
    # whatever else could not be opened
    r"file not found in archive: (.+?)\)?$",
)]


def missing_files(log):
    """Every file the log calls missing or unreadable, with one line that says so"""
    found = {}
    for line in log.splitlines():
        m = LEVEL.match(line)
        if not m:
            continue
        for pattern in MISSING:
            hit = pattern.search(m.group("message"))
            if hit:
                found.setdefault(hit.group(1).strip(), line)
                break
    return found


def findings(log, known=(), maps=()):
    out = [f"panic: {line}" for line in log.splitlines() if "panicked" in line]
    # quit is the script's last step; the process may end before "script done" is written
    if "script done" not in log and "script: Quit" not in log:
        steps = re.findall(r"script: (.*)", log)
        out.append(f"the script did not finish; its last step: {steps[-1] if steps else 'none, it never started'}")
    # a step that could not do its part: a map not reached, nobody to talk to
    out += [f"script: {m}" for m in re.findall(r" (?:WARN|ERROR)\s+\S+: script: (.*)", log)]
    for name in maps:
        if f"Map {name}.rsw" not in log:
            out.append(f"map never loaded: {name}")
    out += [f"missing: {name}" for name in missing_files(log) if name not in known]
    out += [f"packet: {m}" for m in sorted(set(re.findall(r"skipping un(?:known|parsed) packet \S+", log)))]
    return out


def read_known(path):
    lines = pathlib.Path(path).read_text(encoding="utf-8").splitlines()
    return {line.strip() for line in lines if line.strip() and not line.startswith("#")}


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("log")
    parser.add_argument("--known", default=pathlib.Path(__file__).with_name("known-missing.txt"))
    parser.add_argument("--maps", default="")
    args = parser.parse_args()
    log = pathlib.Path(args.log).read_text(encoding="utf-8", errors="replace")
    known = read_known(args.known)
    out = findings(log, known, [m for m in args.maps.split(",") if m])
    print("\n".join(out) or "client log: clean")
    return 1 if out else 0


if __name__ == "__main__":
    sys.exit(main())
