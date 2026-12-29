# nostalRE Nova: how to work here

Ragnarok Online, offline, on the Retroid Pocket Nova: a native Rust client and rAthena's servers in one Android app.
A fork of [si-klyde/nostalre-launcher](https://github.com/si-klyde/nostalre-launcher). README.md is for players and
first builds; this file is for changing code. `make help` lists every command.

## Map

| Path | What it is | Its tests |
| --- | --- | --- |
| `client/` | The game (submodule, Rust). Android library and desktop program | `cargo test` in it; `tests/integration` |
| `server/` | rAthena on SQLite (submodule, C++). `server/NOSTALRE.md` lists the changes | `server/src/test`; `tests/component` |
| `android/` | The app: hub, saves, settings, the servers as processes (Kotlin) | `android/app/src/test` |
| `bridge/` | `grf-server`: game files over local HTTP, for the hub's pictures | `tests/unit/cpp`, `tests/component` |
| `english/` | Converts the English translation into game files (Rust) | `english/tests` |
| `scripts/` | Build, install, run, generate, check | `tests/unit` |
| `tests/` | Everything not inside a part's own folder | [docs/testing.md](docs/testing.md) |
| `docs/` | [Development](docs/development.md), [architecture](docs/architecture.md), [saves](docs/saves.md), [Classic](docs/classic.md), [upstream](docs/upstream-sync.md) | links checked by `tests/unit` |

`game-data/` (your game files), `out/` (builds) and `backups/` (saves) are never committed.

## Rules

1. **A player's save is the one thing that cannot be rebuilt.** Never uninstall `com.nostalre.nova`, clear its data or
   write to its database. Install only with `make install`, which backs the save up first. Try things out in the test app
   (`com.nostalre.nova.test`).
2. **No game files in git, ever**, nor anything extracted from them: GRF, sprites, maps, sounds, tables from kRO. A test
   makes its own small files, or skips and says so.
3. **No secrets in output.** Signing passwords are in `~/.gradle/gradle.properties`: scripts use them, nobody prints them.
4. **Every fix has a test that fails without it**, at the lowest level that can catch it. Never weaken a test to pass.
5. **Small diff against upstream.** Match the file's style, move no code without need: every line changed is a merge
   conflict later. Kotlin packages stay `io.github.siklyde.nostalre`; only the app ID and name are ours.
6. **Generated files are not edited.** Change the generator in `scripts/`, rerun it; `make check-data` finds stale ones.
7. **A submodule's change is committed there first**, on its `nova` branch. The pointer here moves in its own commit.
8. **The scripts run on macOS's bash 3.2** and on Linux: no `ss`, `grep -P`, associative arrays, or
   `"${empty[@]}"` under `set -u`. `scripts/common.sh` has the replacements.
9. **The client and server speak one packet version** (`PACKETVER` in `scripts/common.sh`), Renewal or Classic.

## Style

Comments say why, not what. Shell and Kotlin use tabs, Python and Rust four spaces; Kotlin has spaces inside
parentheses, as around it. Player-facing text is English, short, and says what to do next.

## Before a commit

`make lint-fast` and the suite of what changed (`make test-unit-python`, `-cpp`, `-rust`, `-kotlin`, `make test-component`,
`make test-integration`); `make ci` before a push. What only a device can show needs `make test-device`, or a note that it
was not tried. Commits: one change each, imperative subject with its area (`app: ...`, `scripts: ...`), the why in the
body.

## Agents and skills

`.claude/agents`: **gate-runner** picks and runs the checks a change needs; **reviewer** looks for bugs in a diff;
**test-engineer** writes the missing test; **log-reader** finds the cause in a run's logs.
`.claude/skills`: **install-nova**, **test-nova**, **upstream-sync**, **debug-log**.
