# Development

## Set up

macOS or Linux, 64-bit. You need rustup, CMake, Ninja, SQLite 3, Python 3, a JDK (17 or later) and, for the app, the
Android SDK with NDK 30.0.16248370.

```sh
git clone --recurse-submodules https://github.com/mvgiacomello/nostalre-launcher-retroid-pocket-nova.git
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
| Run what CI runs | `make ci` |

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

## Continuous integration

`.github/workflows/ci.yml` runs the Make targets on GitHub: static checks and Rust tests, the scripts on macOS, servers of
both eras with the login test, and the Android app, whose APK it keeps for 14 days. It needs no secrets. On a new fork,
turn Actions on in the repository's *Actions* tab.

The submodules point to forks: CI can only build a commit that was pushed there.
