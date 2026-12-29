# android/: the app

Kotlin, no UI framework: views are built in code with `Ui.kt`. `../CLAUDE.md` has the rules for the whole repository.

| Where (`app/src/main/java/io/github/siklyde/nostalre/`) | What |
| --- | --- |
| `MainActivity`, `Hub`, `SettingsScreen`, `HelpScreen` | The hub, in the main process |
| `ServerService`, `Supervisor`, `ServerProcess` | The servers as child processes: start in order, restart, stop in order |
| `ServerSettings`, `ServerConf`, `ServerOverrides` | What the player picks, and the rAthena files it becomes |
| `SaveStore`, `Saves`, `Backups`, `SaveSchema` | The save, its backups, export and import, and upgrades of its tables |
| `World` | Renewal or Classic, and what each has of its own |
| `GameConfig`, `GameSession`, `GameDir` | The client's `config.json`, its process, the player's game folder |
| `English*` | Downloading and installing the translation |

- The game runs in a process of its own (`:game`). It shares files with the hub, not memory.
- `out/build/apk/` holds what `scripts/build-apk.sh` packs: native programs as `lib*.so`, and the assets. Gradle alone cannot build
  the app from nothing.
- Shipped preference keys and file names never change meaning: installed apps still have the old ones.
- Style: tabs, spaces inside parentheses, a KDoc sentence where the reason is not obvious. Match the file.

`make test-unit-kotlin` runs the JVM tests, `scripts/lint.sh android` Android's lint, `make build-fast` packs the app around the
native parts as last built. `ScreensTest` draws screens into the app's `build/screens`; `RealServersTest` starts real servers and is
skipped without `make build-host`.
