# tests/

What is not inside a part's own folder. `docs/testing.md` explains the levels: use the lowest one that can fail for the bug.

| Folder | Level |
| --- | --- |
| `unit/` | Scripts, generators, the Makefile, CI, VS Code and docs; `unit/cpp` for the bridge |
| `component/` | One real program at a time |
| `integration/` | The client's network code against real servers |
| `device/` | Checks on the logs of a run on the Nova, for `scripts/test-nova.sh` |
| `lib/` | `env.py` (running, skipping loudly), `servers.py` (servers in a folder and on ports of their own), `fake_device.py` (an adb that is a script) |

- Python's `unittest`, standard library only.
- `need(...)` skips with what is missing and how to get it. With `TEST_STRICT=1` it fails instead, so CI skips nothing.
- No game files, no real device, no fixed ports, no files outside a temporary folder, no sleep where a condition can be waited
  for.
- An error or warning in a server's log fails a test. Fix the cause; do not add it to a list of exceptions.
- See a new test fail without its fix once.

One test: `make test-unit-python TESTS=tests.unit.test_shell`.
