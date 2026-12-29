# Architecture

Everything runs on the device, and nothing listens beyond it.

```mermaid
flowchart TB
    subgraph app["The app: com.nostalre.nova"]
        hub["Hub (Kotlin)<br/>characters, settings, saves"]
        game["Game (Rust, its own process)<br/>wgpu, input, audio"]
        subgraph servers["Servers, one set per world (C++)"]
            login["login-server :6900"]
            char["char-server :6121"]
            map["map-server :5121<br/>NPCs, monsters, AI players"]
        end
        bridge["grf-server :8001 (C++)"]
        english["nostalre-english (Rust)"]
        save[("SQLite<br/>files/save")]
    end
    files[/"Your game folder<br/>data.grf, official_data.grf"/]
    backups[/"Shared storage<br/>nostalRE Nova/saves"/]

    hub -- "starts, restarts, stops" --> servers
    hub -- "config.json, then starts" --> game
    hub -- "pictures" --> bridge
    hub -- "runs once" --> english
    hub -- "backs up" --> backups
    game -- "packets" --> login & char & map
    login & char & map --> save
    char --- login
    map --- char
    game -- "reads" --> files
    bridge -- "reads" --> files
```

| Part | Notes |
| --- | --- |
| Client, `client/` | Speaks kRO's 2025-07-16 protocol to 127.0.0.1. Settings in `files/config.json`, log in `files/client.log` |
| Servers, `server/` | rAthena, with SQLite in place of MySQL. Android runs them as programs that the package carries as `lib*.so`, the only files an app may execute |
| Server data | `conf/`, `db/` and `npc/` are packed as `server.zip` and unpacked on install; the player's choices go to `conf/import/` and `db/import/` at each start |
| Hub, `android/` | The only one that starts and stops the servers. It starts one again when it dies, and stops them in order (map, char, login), so that each can save |
| Bridge, `bridge/` | Serves files out of the archives to the hub, which draws characters with them. The client does not use it |
| English text, `english/` | Turns a translation downloaded on the device into the game's own file formats; the result lies over the game folder's files |

## From the icon to the field

1. The hub checks the game folder and the save, writes the settings into the servers' files and starts login, char and map.
2. It shows the characters it reads from the database, drawn from sprites the bridge serves.
3. *Play* writes `config.json`, with the archives, the character and the look, and starts the game's process.
4. The client logs in by itself, selects the character and enters the map.
5. When the game closes, the hub returns. When the app is swiped away, the servers stop in order and the save is backed up.

## What must agree

- **Packets.** `PACKETVER` in `scripts/common.sh` is compiled into the servers, and the client's packet tables are dumped from
  them (`scripts/packetdb-dump.sh`).
- **Tables.** Skills, items, jobs and effects are generated from the server's data. `make check-data` fails when they differ,
  `make generate` writes them anew.
- **World.** Renewal or Classic is compiled into the servers: [worlds.md](worlds.md).
- **Ports.** Fixed on the device, so two nostalRE apps cannot run together. The client reads the char and map ports as
  signed 16-bit numbers: they must be below 32768.
- **Names and paths** the app and the scripts both use: the app ID, `files/save/`, the backup folder, the keys of
  `config.json`. `scripts/test-nova.sh` presets some of the app's preferences.
