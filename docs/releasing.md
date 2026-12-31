# Releasing

A release is a tag, `nova-vX.Y.Z`. GitHub then runs all of CI, builds the app with both worlds and **drafts** a release.
Nothing is public until you publish the draft.

1. In `android/app/build.gradle.kts` set `versionName` to `X.Y.Z` and raise `versionCode` by one: Android refuses a lower one.
   Date the *Unreleased* part of [CHANGELOG.md](../CHANGELOG.md).
2. `make ci`, then `make test-device` on a Nova. Look at its screenshots.
3. Push `client/` and `server/`, then this repository. CI must be green.
4. Tag and push the tag: `git tag -a nova-vX.Y.Z -m "nostalRE Nova X.Y.Z"`, `git push origin nova-vX.Y.Z`. First the same in
   `client/` and `server/`, at the commits recorded here: their documents send readers to these tags for a release's sources.
5. Read the draft, install its APK over the last version on a device, and publish.

`make release` makes the same files on your machine, in `out/release/`: the APK, `SHA256SUMS`, and notes with the three
commits it was built from. It refuses uncommitted changes. `UNSIGNED=1` lets it go on without the key.

## The signing key

Android updates an app only with one signed by the same key, so every release needs the first one's.

| Secret of the `release` environment | What |
| --- | --- |
| `NOSTALRE_KEYSTORE_BASE64` | The keystore file, in base64 |
| `NOSTALRE_STORE_PASSWORD`, `NOSTALRE_KEY_ALIAS`, `NOSTALRE_KEY_PASSWORD` | As in your `~/.gradle/gradle.properties` |

They are optional. Without them the APK is unsigned, says so in its name and notes, and nobody can install it as it is; you can
also build signed files with `make release` and attach those to the draft yourself, so that the key never leaves your
machine. If you do store them, limit the `release` environment to `nova-v*` tags and require your approval.

## Release and debug builds

`make build` makes a debug build with the same key when it has one: the two can update each other. A release build is not
debuggable, so `make backup-save` cannot read its save and `make install` will not go over it without a backup: export
the save in the app instead.
