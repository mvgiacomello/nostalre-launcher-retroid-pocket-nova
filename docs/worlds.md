# Worlds: Renewal and Classic

Renewal is the game as it is today. Classic (pre-renewal) is the game before 2010: level 99, transcendent jobs, the old
damage and monsters. rAthena decides between them when it is compiled, so Classic is a second set of servers with a save of
its own, not a setting. **Characters cannot move between the two.**

With both in the app, L2 in the hub or *Settings*, *World* goes to the other one. Each has its own characters, settings,
account and backups; Renewal is the one you start in. The game must be closed to switch. An app built without the Classic
servers shows no trace of it, and its characters wait for one that has them.

Classic leaves out Dorams, the fourth jobs, the Booster Event and the seasonal events but Valentine: its servers have no items
or monsters for them. The client is made for Renewal, so expect rough edges: nobody has played through Classic yet.

## For builders

| | Renewal | Classic |
| --- | --- | --- |
| Build for this machine | `scripts/build-server.sh host` | `scripts/build-server.sh host classic` |
| Programs | `out/host/bin` | `out/host/bin-classic` |
| Desktop database | `out/db/ragnarok.db` | `out/db-classic/ragnarok.db` |
| Run | `make run` | `make run ERA=classic` |
| In the APK | `libmapserver.so`, ... | `libmapserverclassic.so`, ... |
| Save | `files/save/ragnarok.db` | `files/save/classic/ragnarok.db` |

`make build-classic` packs both. Later builds keep packing Classic, rebuilt, until you pass `--no-classic` to
`scripts/build-apk.sh`.

The client learns the era from `era` in its `config.json`; the scripts and the app write it. Both use the same packet
version. The component and integration tests run every check in both.
