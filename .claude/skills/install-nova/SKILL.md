---
name: install-nova
description: Build nostalRE Nova and update it on the connected Retroid Pocket Nova without risking the characters on it. Use when asked to install, deploy, update or put the app on the Nova or the device.
---

# Install on the Nova

1. Look at what changed since the last build and pick the smallest one: `make build-fast` (Kotlin, scripts, server data),
   `make build-client`, `make build-server`, `make build-bridge`, `make build-english`, else `make build`.
2. Have the `gate-runner` agent check the change. Do not install something that fails.
3. `make install-only` (or `make install`, which builds everything first). It waits for the servers to stop, backs the save
   up into `backups/`, checks package, signer and version, and installs over the app.
4. Report the version, the backup's folder and the characters it lists.

If it refuses, pass its reason on. **Never** uninstall, clear the app's data, skip the backup (`--no-backup`) or force-stop
a running game to get past a refusal: ask. A different signer means that the build has the wrong key, not that the app
should go.
