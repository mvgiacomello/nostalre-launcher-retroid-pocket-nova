---
name: add-server-setting
description: Add a setting to the app's settings screen that changes the rAthena servers (a rate, a battle option, or an NPC switched on and off), with its test. Use when asked for a new server option, rate, toggle or helper NPC in the hub.
---

# A new server setting

Everything about a setting is one entry in `android/app/src/main/java/io/github/siklyde/nostalre/ServerSettings.kt`: name,
help, choices, default, where it is saved, what it writes. The screen, saving and exports follow from it.

1. **Find the server's side.** `grep -rn "<option>" server/conf/battle server/src/map/battle.cpp` gives the option's name,
   range and default. If the server cannot do it yet, that is a change in `server/` first, with its own test.
2. **Declare it** like its neighbours: `Toggle` (on or off), `Step` (a list of values) or `Npc` (a script of
   `server/npc/custom/`; its last argument is whether the server's `scripts_custom.conf` loads it already). Add it to a
   category in `categories`. The default must behave as before for players who never touch it.
3. **Never change a `store` or `key`** that has shipped: players' picks are saved under it.
4. **Classic:** if pre-renewal has no such thing, pass `renewalOnly = true`.
5. **Help text:** one or two short sentences saying what the player will notice.
6. **Test** in `ServerConfTest.kt`: what it writes when picked, and nothing new by default. The general tests there already
   check real key names, unique keys and valid defaults.
7. `make test-unit-kotlin`; for an NPC also `make test-component TESTS=tests.component.test_servers`.
8. Update the table in `docs/settings.md` and `CHANGELOG.md`.
