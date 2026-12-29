# Classic (pre-renewal)

rAthena decides between Renewal and pre-renewal when it is compiled (`PRERE`), so Classic is a second set of servers with
a database of its own, not a setting.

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
version. The component and integration tests run every check in both eras.
