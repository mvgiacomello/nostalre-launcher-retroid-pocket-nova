# nostalRE Nova: how to work here

Ragnarok Online, offline, on the Retroid Pocket Nova: a native Rust client and rAthena's servers in one Android app.
A fork of [si-klyde/nostalre-launcher](https://github.com/si-klyde/nostalre-launcher). README.md is for players and
first builds; this file is for changing code, and each part's own `CLAUDE.md` has what holds only there.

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
| `docs/` | [Development](docs/development.md), [architecture](docs/architecture.md), [saves](docs/saves.md), [worlds](docs/worlds.md), [upstreams](docs/upstreams.md), [releasing](docs/releasing.md), and pages for players | links checked by `tests/unit` |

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
6. **Generated files are not edited.** Change the generator in `scripts/`, run `make generate`; `make check-data` finds stale ones.
7. **A submodule's change is committed there first**, on its `nova` branch. The pointer here moves in its own commit.
8. **The scripts run on macOS's bash 3.2** and on Linux: no `ss`, `grep -P`, associative arrays, or
   `"${empty[@]}"` under `set -u`. `scripts/common.sh` has the replacements.
9. **The client and server speak one packet version** (`PACKETVER` in `scripts/common.sh`), Renewal or Classic.

## Style

Comments say why, not what. Shell and Kotlin use tabs, Python and Rust four spaces; Kotlin has spaces inside
parentheses, as around it. Player-facing text is English, short, and says what to do next.

## Commands

`make help` lists them all.

| To | Run |
| --- | --- |
| Build the app, or only what changed | `make build`; `make build-fast`, `-client`, `-server`, `-bridge`, `-english` |
| Play on this machine | `make run` (needs `game-data/`), `ERA=classic` for the other world |
| Check quickly | `make lint-fast` |
| Test one level | `make test-unit` (`-python`, `-cpp`, `-rust`, `-kotlin`), `make test-component`, `make test-integration` |
| Check everything, then what CI does | `make check`, `make ci` |
| Update the Nova, or test on it | `make install`, `make test-device` |

## Tests

Many unit tests, fewer of single programs, a few logins against real servers, one run on the device:
[docs/testing.md](docs/testing.md). `gate-runner` knows which ones a change needs.

## Done means

1. A test failed before the change and passes now.
2. `make lint-fast` and the suites of every part it touches pass; before a push, `make ci`.
3. It works with the pad alone, in both worlds where that applies, and an existing save and settings survive it.
4. Docs and `CHANGELOG.md` say what players or builders will notice.
5. What only a device can show was tried with `make test-device`, or the report says that it was not.
6. Committed as one change: imperative subject with its area (`app: ...`, `scripts: ...`), the why in the body. Pushing,
   tagging and publishing are the user's.

## Agents and skills

| Agents (`.claude/agents`) | For |
| --- | --- |
| **client-dev**, **server-dev**, **android-dev** | One change in that part, with its test |
| **test-engineer** | The missing test |
| **gate-runner** | Picking and running the checks a change needs |
| **reviewer** | Bugs in a diff |
| **log-reader** | The cause in a run's logs |
| **device-tester** | A test on the Nova |
| **upstream-porter** | Merging upstream, porting commits |

Skills (`.claude/skills`): **install-nova**, **test-nova**, **debug-log**, **debug-missing-texture**, **add-server-setting**,
**upstream-sync**, **port-commit**, **release**.
