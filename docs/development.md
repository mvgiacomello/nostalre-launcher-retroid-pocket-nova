# Development

## Set up

macOS or Linux, 64-bit. You need rustup, CMake, Ninja, SQLite 3, Python 3, a JDK (17 or later) and, for the app, the
Android SDK with NDK 30.0.16248370.

```sh
git clone --recurse-submodules --branch nova https://github.com/mvgiacomello/nostalre-launcher-retroid-pocket-nova.git
cd nostalre-launcher-retroid-pocket-nova
make setup     # prepares the checkout and lists what this machine still lacks
make test      # needs no game files and no device
```

`make setup` installs nothing system-wide. It makes `out/venv` for the Python scripts and adds the Rust target and
components with rustup.

## Everyday commands

`make help` lists them all; VS Code's Run and Debug menu has the same ones.

| To | Run |
| --- | --- |
| Build the app | `make build`, or only a part and repack: `make build-client`, `make build-server`, `make build-fast` |
| Put it on the Nova | `make install` (backs the save up, checks the signature, never uninstalls) |
| Play on this machine | Put your game files in `game-data/`, then `make run` |
| Check a change | `make lint-fast`, then the suites in [testing.md](testing.md) |
| Regenerate the client's tables after a change in `server/` | `make build-host generate` |
| Run every check | `make check` |
| Run what CI runs, the app's build included | `make ci` |
| See what is new upstream | `make upstream` ([upstreams.md](upstreams.md)) |
| Make a release's files | `make release` ([releasing.md](releasing.md)) |

## Settings of the scripts

| Variable | Meaning |
| --- | --- |
| `RATHENA_DIR`, `NOSTALRE_DIR` | Another checkout than `server/` and `client/` |
| `NOSTALRE_ERA` | `renewal` (default) or `classic`: which servers and database the desktop scripts use |
| `NOSTALRE_OUT` | Another folder than `out/` for host builds and tests (not for the app, which Gradle packs from `out/`) |
| `ADB_SERIAL` | Which device, when several Novas are connected |
| `ANDROID_HOME`, `ANDROID_NDK_HOME`, `JAVA_HOME` | As usual |
| `NINJA_JOBS`, `CARGO_BUILD_JOBS` | Fewer jobs, on a busy machine |

## Signing

Android updates an app only with one signed by the same key. Keep yours, with its password, somewhere safe: without it
the installed app can never be updated, only uninstalled, which deletes its characters. The key's place and passwords go
into `~/.gradle/gradle.properties` (names in `scripts/build-apk.sh`), never into the repository. Without them, builds use
the machine's Android debug key.

CI's package is signed with a key that exists only during that run. It installs only where no nostalRE Nova is.

## Tables from rAthena

Parts of the client and the app are generated from the server's data. Nobody edits them by hand: change the generator or the
data, run `make generate`, and commit each table where it lands.

| Script | Writes |
| --- | --- |
| `scripts/skill-enum.py` | `client/rust-ro/models/src/enums/skill_enums.rs` |
| `scripts/effect-id.py` | `client/rust-ro/models/src/enums/effect_id.rs` |
| `scripts/item-tables.py` | `client/lib/game/src/item_tables.rs` |
| `scripts/package-tables.py` | `client/lib/game/src/package_tables.rs` |
| `scripts/upgrade-tables.py` | `client/lib/game/src/upgrade_tables.rs` |
| `scripts/job-tables.py` | `client/lib/game/src/job_tables.rs` |
| `scripts/skill-tree.py` | `client/lib/game/src/skill_tree_tables.rs` |
| `scripts/job-names.py` | `android/app/src/main/java/io/github/siklyde/nostalre/JobNames.kt` |
| `scripts/packetdb-dump.sh` | `client/lib/network/data/rathena-20250716.tsv`, with its layout file |

## Editors

`.vscode/` has a *Run and Debug* menu with every Make target, build and test tasks (the default ones repack the app and run all
tests), and settings for rust-analyzer and the Python tests. A unit test keeps the menu and the Makefile in step.

## Continuous integration

| Workflow | When | Does |
| --- | --- | --- |
| `.github/workflows/ci.yml` | Pushes to `nova` and `main`, pull requests | What `make ci` does, in four jobs: static checks and Rust tests, the scripts on macOS, the servers of both worlds with the login test, and the app, whose APK it keeps for 14 days |
| `.github/workflows/release.yml` | Tags `nova-v*` | CI, then a draft release: [releasing.md](releasing.md) |
| `.github/workflows/upstream.yml` | Mondays | `make upstream`, into the run's summary |

They run Make targets, so a failure can be repeated here. CI needs no secrets. Actions are pinned by commit and Dependabot
proposes updates once a month. On a new fork, turn Actions on in the repository's *Actions* tab; weekly runs also need the
workflow to be on the default branch.

The submodules point to forks: CI can only build a commit that was pushed there. Each has a small CI of its own on `nova`.
