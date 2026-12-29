# Changelog

What this fork changes for players and builders, newest first. The original project's changes are in
[its releases](https://github.com/si-klyde/nostalre-launcher/releases).

## Unreleased

### Added

- `make` as the one way in, a VS Code menu with the same commands, and CI on GitHub.
- Tests at every level, up to a run on the Nova in a separate test app.
- `make install` backs the save up before it updates the app; `make backup-save` does only that.
- Pre-renewal (Classic) servers can be built, run on a computer and packed into the app.
- Documentation for development, tests, saves, architecture and following upstream.

### Changed

- The app has its own ID, `com.nostalre.nova`, and installs beside the original.
- The scripts run on macOS as it comes, with bash 3.2.

### Fixed

- The app accepts game folders whose archives are all in the older 0x200 format, and the bridge reads encrypted entries.
