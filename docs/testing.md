# Testing

Each level catches what the one below cannot. Put a test at the lowest level that can fail for the bug.

| Level | Command | What it covers | Needs |
| --- | --- | --- | --- |
| Static | `make lint` (`make lint-fast` for the quick ones) | Shell (syntax, shellcheck), workflows, Python, JSON, rustfmt, clippy, Android lint | shellcheck and actionlint, or Docker |
| Generated | `make check-data` | The client's tables match the server's data and packets | `make setup` |
| Unit | `make test-unit` | Client, importer, app, bridge, shared server rules, scripts, the device test's logic | |
| Component | `make test-component` | One real program at a time: each server of both eras loads everything, the database, the bridge over HTTP, the importer | host builds, made as needed |
| Integration | `make test-integration` | Real servers of both eras: the client's network code logs in, makes a character, enters the map, and finds it after a restart; the app's supervisor starts, restarts and stops them without losing a step | host builds, made as needed; the Android SDK for the supervisor |
| Device | `make test-device` | The app on the Nova: hub, new character, windows, five maps, clean exit | a Nova on USB, unlocked, with game files |

The servers have tests of their own too, which log in and play: `tools/ci/nostalre.sh renewal`, then `tools/ci/live.sh renewal`
in `server/`, and the same with `classic`. The server fork's CI runs them; `make ci` does not.

`make test` runs unit, component and integration; `make check` adds the static and generated checks; `make ci` also builds the
app, as GitHub does. None of them needs game files or a device.

## Rules

- **Skips are loud.** Without a tool or a build, a check says that it was skipped and how to get it. With `CI=true` (lint)
  or `TEST_STRICT=1` (tests), as on GitHub, it fails instead. The app's tests need no build: `make test-unit-kotlin` packs
  the server data they start from by itself.
- **No game files.** Tests make tiny archives and tables of their own.
- **Nothing shared.** Server tests run in their own folder and database, on free ports, so they can run beside a game.
- **Logs are results.** A server test fails on any error or warning in a server's log, not only on its exit code. Kept logs
  are in `out/test-artifacts`.

Run one test: `make test-unit-python TESTS=tests.unit.test_shell.Common.test_port_open`.

## Where they are

- `tests/unit`, `tests/component`, `tests/integration`: Python's unittest, with shared helpers in `tests/lib`.
- `tests/unit/cpp`: the bridge. `server/src/test`: the server's own.
- `android/app/src/test`, `english/tests`, and tests inside `client/`'s crates.
- `tests/device`: how a run's log is judged, and `known-missing.txt`, the files kRO's data lacks.

## On the device

`make test-device` builds and installs a **separate app**, `com.nostalre.nova.test`, and removes it afterwards. It never
writes to nostalRE Nova or its characters. It does not start while a game runs, because both use the same ports. Results
are in `out/nova-test/<time>/`: screenshots, logs and `summary.txt`.

It fails on a crash of the game or a server, a panic, a map that never loads, a character that is not saved, or a missing file that
`known-missing.txt` does not list. Look at the screenshots too: a test cannot tell whether a screen looks right.

With the real app open in the field, `scripts/test-map-tour-native.sh` and `scripts/test-skill-spam-native.sh` drive the
running game and need a character with GM commands.

`./gradlew connectedDebugAndroidTest` in `android/` checks saves and the server service on an **emulator**. Never run it with
your Nova connected: it installs over nostalRE Nova itself and may uninstall it afterwards, characters included. CI does not
run it.

## Older, larger checks

`make test-custom-npcs` and `make test-population` play this fork's NPC services and the AI players on local servers.
The first also needs game files; the second takes about an hour, or a few minutes for one stage
(`scripts/test-population.sh party`). `scripts/test-sql-compat.sh` compares SQLite with MariaDB, in Docker. CI does not
run these.
