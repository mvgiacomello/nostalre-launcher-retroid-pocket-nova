# Saves

Your characters, storage and everything the servers remember are in one SQLite database inside the app. Uninstalling the
app deletes it. Updating does not.

| World | In the app's private storage |
| --- | --- |
| Renewal | `files/save/ragnarok.db` |
| Classic ([worlds](worlds.md)) | `files/save/classic/ragnarok.db` |

Characters cannot move between the two worlds.

## Backups

- **By the app:** it backs up by itself after a session (at the next start, if Android ended the app before it could), every
  half hour of play, before an update and before an import, into `nostalRE Nova/saves` in the shared storage
  (`saves-classic` for Classic), which stays if the app is uninstalled. It keeps the newest six, the last one of each of the
  last seven days you played, and the last four from before an update or import.
- **By you:** *Settings*, *Save*, *Export* writes the characters and server settings of every world into one file, to keep or to
  take to another device. The controller layout, the camera, the touch controls, the look and `server_override/`
  stay on this one. *Import* reads it back, and *Backups* goes back to an automatic one.
- **By this repository:** `make backup-save` copies the save of both worlds and the client's settings to `backups/` on your
  computer, and checks every database. `make install` does this before each update and stops if it fails.

Copy `backups/` somewhere else now and then: it is ignored by git, so nothing else keeps it.

## Go back to a backup

Use the app: *Settings*, *Save*, *Backups* for its own. For one made with `make backup-save`, copy its `ragnarok.db` to the
device and choose it with *Settings*, *Save*, *Import*. The app backs up the current save first.

Do not write the database into the app with adb while it runs: SQLite's `-wal` file beside it belongs to the old one, and
mixing the two damages the save.
