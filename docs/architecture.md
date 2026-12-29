# Architecture

Everything runs on the device, and nothing listens beyond it.

```text
 hub (Kotlin, main process)                game (Rust, :game process)
 characters, settings, backups             wgpu renderer, UI, input, audio
   |  starts, watches, stops                  |            |
   v                                          |            | reads directly
 login-server 6900 --- char-server 6121 --- map-server 5121|
   \_____________________|____________________/            v
                 SQLite: files/save            game folder (your GRF archives)
   ^                                                       ^
 grf-server 8001 (bridge/): pictures for the hub __________|
```

| Part | Notes |
| --- | --- |
| Client, `client/` | Speaks kRO's 2025-07-16 protocol to 127.0.0.1. Settings in `files/config.json`; log in `files/client.log` |
| Servers, `server/` | rAthena, with SQLite in place of MySQL. Android runs them as programs the package carries as `lib*.so`, the only files an app may execute |
| Data | `conf/`, `db/` and `npc/` are packed as `server.zip` and unpacked on install; the player's choices go to `conf/import` |
| Hub, `android/` | The only one that starts and stops the servers: map first, then char, then login, so that each can save |
| Bridge, `bridge/` | Serves files out of the archives to the hub, which draws characters with them. The client does not use it |
| English text, `english/` | Runs on the device on a translation downloaded there; the output lies over the game folder's files |

## What must agree

- **Packets.** `PACKETVER` is compiled into the servers, and the client's packet tables are dumped from them
  (`scripts/packetdb-dump.sh`).
- **Tables.** Skills, items, jobs and effects are generated from the server's data. `make check-data` fails when they differ.
- **Era.** Renewal or pre-renewal is compiled into the servers: see [classic.md](classic.md).
- **Ports.** Fixed on the device, so two nostalRE apps cannot run together. The client reads the char and map ports as
  signed 16-bit numbers: they must be below 32768.
