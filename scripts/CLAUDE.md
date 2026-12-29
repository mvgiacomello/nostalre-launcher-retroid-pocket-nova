# scripts/

Everything the Makefile runs. A script works alone too, from any folder, and says how in its first comment.

- **Bash 3.2 and BSD tools**, as on a new Mac, and Linux: no `grep -P`, `ss`, `mapfile`, associative arrays, or `"${empty[@]}"`
  under `set -u`. `common.sh` has replacements (`grep_matches`, `port_open`, ...), paths, versions and the app IDs: source it
  instead of repeating them.
- `set -euo pipefail` is on. `grep -q` at the end of a pipe can fail it; a command in an `if` hides its own errors.
- **On the device** go through `backup-save.sh`, `build-nova.sh` and `test-nova.sh`. They choose the right device, protect the
  save, and refuse when unsure. `adb shell` inside a loop needs `</dev/null`.
- Generators (`*-tables.py`, `skill-enum.py`, ...) print the file; `check-generated.sh` knows where each belongs.
- Never print a signing password, nor pass one on a command line.
- Error messages say what to do next.

A new script gets a Make target, a VS Code entry when people start it, and a test in `tests/unit`: scripts that need a device
are tested against `tests/lib/fake_device.py`. Then `make lint-fast test-unit-python`.
