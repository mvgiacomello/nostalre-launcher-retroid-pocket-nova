---
name: release
description: Prepare a nostalRE Nova release (version, changelog, checks, signed files and checksums) up to the point where the user pushes the tag. Use when asked to release, tag or publish a version, or to make an APK to share.
---

# Prepare a release

`docs/releasing.md` has the steps and what the signing secrets are.

1. Check that nothing is uncommitted here, in `client/` and in `server/`, and that the pointers here name their latest `nova`.
2. In `android/app/build.gradle.kts` raise `versionCode` by one and set `versionName`. In `CHANGELOG.md` give *Unreleased*
   the version and date; compare it with `git log` since the last tag and leave out what players and builders won't notice.
3. `make ci`. Then the `test-nova` skill, if a Nova is there; if not, say that the release was not tried on a device.
4. Commit, then `make release TAG=nova-v<version>`. It refuses uncommitted changes and a tag that does not match.
5. Show the files in `out/release/`, the notes, and the exact commands to push and tag. **The user pushes, tags and
   publishes.** Never print or copy the signing key or its passwords.
