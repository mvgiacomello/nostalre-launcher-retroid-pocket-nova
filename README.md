<div align="center">
  <img src="docs/images/logo.png" alt="nostalRE" width="96" height="96">
  <h1>nostalRE Nova</h1>
  <p>Ragnarok Online, alone and offline, on the Retroid Pocket Nova.</p>
  <p><a href="https://giacomello.me/nostalre-launcher-retroid-pocket-nova/">Website</a></p>

[![CI](https://github.com/mvgiacomello/nostalre-launcher-retroid-pocket-nova/actions/workflows/ci.yml/badge.svg?branch=nova)](https://github.com/mvgiacomello/nostalre-launcher-retroid-pocket-nova/actions/workflows/ci.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
</div>

One Android app holds the game, its servers and a world of AI players. No computer, no network and no account: your
characters live on the device. This is a fork of [nostalRE](https://github.com/si-klyde/nostalre-launcher) by
[si-klyde](https://github.com/si-klyde), who built the client, the app and the offline servers. It adds what a 4:3 handheld
with a controller and a single player ask for, and carries work by [alvarodms](https://github.com/alvarodms/nostalre).

It is a personal project, made for and tried on a Retroid Pocket Nova. [Download the app](https://github.com/mvgiacomello/nostalre-launcher-retroid-pocket-nova/releases/latest).
It is not affiliated with Gravity or Retroid, and **no game files are included**: you bring your own.

| | |
| --- | --- |
| ![The three play styles offered at the first start](docs/images/play-style.png) | ![The settings of the AI players](docs/images/settings.png) |

## What this fork adds

- **Your save is protected.** Automatic backups in the shared storage, export, import and going back to one; servers that
  stop in order; a save every minute. [Saves and backups](docs/saves.md)
- **It is played with the pad.** A skill bar that shows its buttons, remapping, a quick wheel, dialogs, shops and storage
  without touch, and menus laid out for the 4:3 screen. [Controls](docs/controls.md)
- **It has two cameras.** The classic view from above, and a third-person one behind your character; one button switches, the
  right stick turns either. [Camera](docs/controls.md#camera)
- **It is made for one.** Three play styles, more than fifty settings, AI players who join your party, optional NPCs and seasonal
  events. [Settings](docs/settings.md), [companions](docs/companions.md)
- **It holds two games.** Classic (pre-renewal) beside Renewal, each with its own characters. [Worlds](docs/worlds.md)
- **It survives being put down.** Sleep no longer ends the session, monsters leave you alone while the game is off the
  screen, tapping the icon returns to it, and after a server crash the game goes back in by itself.
- **It lives beside the original.** Its own app ID (`com.nostalre.nova`), data and signing key.

[CHANGELOG.md](CHANGELOG.md) has the whole list, with what is not finished yet.

## Install

You need an Android 11 or later device with a 64-bit ARM processor and about 5 GB free. Only the Retroid Pocket Nova is
targeted; other handhelds may work.

1. **Get the kRO client.** [WARP0716](https://github.com/CrazyBebop/WARP0716), *Getting the Client*: its WARPGATE
   downloader, on Windows or Wine, fetches kRO's 2025-07-16 full client into a folder.
2. **Add `official_data.grf`** from ROenglishRE's
   [custom officials](https://llchrisll.github.io/ROTPDocs/misc/custom_officials/) page, next to `data.grf`.
3. **Copy that folder to the device,** or to its microSD card. The `.exe` and `.dll` files are not needed.
4. **Install the app:** open the `.apk` of the [latest release](https://github.com/mvgiacomello/nostalre-launcher-retroid-pocket-nova/releases/latest)
   on the device, or [build it yourself](#build).
5. **Open it:** allow access to files, choose the folder, pick a username and a play style, install the English text when it
   offers to, and make a character.

The app only reads the game folder. Updates install over the old version. **Never uninstall to update:** that deletes your
characters.

<details>
<summary>What the game folder holds, and what is lost without each part</summary>

| What | Needed? | Without it |
| --- | --- | --- |
| `data.grf` (kRO 2025-07-16 exactly) | Required | Nothing runs: the client speaks that version's protocol |
| `official_data.grf` (ROenglishRE) | Strongly recommended | About 400 monsters, NPCs and items the servers use are invisible |
| English text (installed by the app into its own storage) | Strongly recommended | Korean text, and many newer items without a name or a look |
| `System/`, `SystemEN/`, `data/` | Recommended | No map title cards, special pop-ups, title names or damage skins |
| `BGM/` | Optional | No music |

`DATA.INI` is optional: the app reads the archives it lists in order, the first one with a file wins, and adds
`official_data.grf` when it is there but not named. Without one it reads `data.grf`, then `official_data.grf`. Files in the
folder's own `data/` win over everything, the installed English text included.

</details>

## Build

On macOS or Linux, with the Android SDK and NDK 30, rustup, CMake, Ninja, SQLite 3, Python 3 and a JDK:

```sh
git clone --recurse-submodules --branch nova https://github.com/mvgiacomello/nostalre-launcher-retroid-pocket-nova.git
cd nostalre-launcher-retroid-pocket-nova
make setup      # prepares the checkout and says what this machine lacks
make build      # out/nostalre.apk
make install    # on the Nova over USB: backs the save up, then updates the app in place
```

The clone downloads about 400 MB, nearly all of it rAthena's history. `make help` lists everything else, and VS Code's *Run and Debug* menu has the same commands.
[Development](docs/development.md) covers signing, partial builds and settings.

To play on the computer instead, put your game files in `game-data/` ([its layout](game-data/README.md)) and run `make run`.
The first run builds the servers and makes a test account, `tester` / `tester`.

## Test

```sh
make test       # units, single programs, and a real login: needs no game files and no device
make ci         # all that GitHub runs, the app's build included
make test-device    # end to end on the Nova, in a separate test app
```

[Testing](docs/testing.md) explains the levels and where a new test belongs.

## Questions

<details>
<summary><b>Can I move my character from the original app?</b></summary>

Yes, if you can get its `ragnarok.db`: *Settings*, *Save*, *Import* takes a bare database as well as an exported save. The
original app has no export of its own, and Android lets nobody read its storage unless the build is a debug one.
</details>

<details>
<summary><b>Characters or monsters are drawn as nothing, or a texture is missing.</b></summary>

Usually `official_data.grf` is missing, or a `DATA.INI` lists it before `data.grf`. Some files are missing from kRO's own data.
If it is neither, export the logs (hub, *Help*, X) and open an issue.
</details>

<details>
<summary><b>The text is Korean.</b></summary>

*Settings*, *Game text*, *Install*. It downloads the [ROenglishRE](https://github.com/llchrisll/ROenglishRE) translation,
about 100 MB, and converts it on the device. This is the only thing the app downloads.
</details>

<details>
<summary><b>Which game is it, Renewal or Classic?</b></summary>

Both, if you build it with `make build-classic`: L2 in the hub changes world. They share nothing, and Renewal is the one that
is played and tested; Classic is new and nobody has played through it yet. [Worlds](docs/worlds.md) has the details.
</details>

<details>
<summary><b>"Another app uses the game server's port"</b></summary>

Another copy of nostalRE is running. They use the same ports, so only one can play at a time: close the other one.
</details>

## Documentation

| For players | For developers |
| --- | --- |
| [Controls](docs/controls.md) | [Development](docs/development.md), [testing](docs/testing.md) |
| [Settings and play styles](docs/settings.md) | [Architecture](docs/architecture.md) |
| [Companions](docs/companions.md) | [Following upstream](docs/upstreams.md) |
| [Saves and backups](docs/saves.md) | [Releasing](docs/releasing.md) |
| [Renewal and Classic](docs/worlds.md) | [Working with Claude](CLAUDE.md) |
| [Your own NPCs](docs/custom-npcs.md) | [Game files and the law](docs/legal.md) |

## Contributing

Contributions are welcome: [CONTRIBUTING.md](CONTRIBUTING.md) says where a change belongs and how to test it, and the
[code of conduct](CODE_OF_CONDUCT.md) how we treat each other. Report vulnerabilities [privately](SECURITY.md).

## Credits

- [nostalRE](https://github.com/si-klyde/nostalre-launcher) by si-klyde: this project, before it was a fork. If you enjoy
  it, [support its author](https://ko-fi.com/siklyde)
- [alvarodms](https://github.com/alvarodms/nostalre): most of the controller work, and the AI players' parties, shops and
  personalities
- [Eppy-xDYS](https://github.com/Eppy-xDYS): auto-fight, and AI players whose level suits their map
- [nostalro-client](https://github.com/nmeylan/nostalro-client) and [rust-ro](https://github.com/nmeylan/rust-ro) by Nicolas
  Meylan, which the client grew from
- [rAthena](https://github.com/rathena/rathena), the servers, and Louis T Steinhil's
  [Population Engine](https://github.com/YlenXWalker/Population-Engine), the AI players
- [roBrowserLegacy](https://github.com/MrAntares/roBrowserLegacy), whose sprite reading and file protocol the hub follows
- [ROenglishRE](https://github.com/llchrisll/ROenglishRE) by llchrisll: the English translation and `official_data.grf`
- [Noto Sans](https://fonts.google.com/noto/specimen/Noto+Sans), the hub's font

AI tools help to write, test and review this project, as they do nostalRE.

## License

GNU General Public License, version 3: [LICENSE](LICENSE). The client is under the Apache License 2.0 with parts under other
licences, and rAthena under the GPL; [NOTICE](NOTICE) lists it all. The licences cover this code, not the game:
[game files and the law](docs/legal.md).
