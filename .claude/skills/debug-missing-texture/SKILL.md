---
name: debug-missing-texture
description: Find out why something in nostalRE is invisible, black, white or drawn as the wrong thing (a monster, NPC, item icon, costume, map object, effect or minimap) and fix it at its cause. Use for "textures not rendering", invisible sprites or missing icons.
---

# Something is not drawn

1. **Get the client's log** and list what it could not load:
   `python3 tests/device/check_log.py <client.log>`. (Debug build: `adb exec-out run-as com.nostalre.nova cat files/client.log`;
   it only reads.) It leaves out files that kRO itself lacks, `tests/device/known-missing.txt`.
2. **Sort each file by cause:**

   | What you see | Cause | Fix |
   | --- | --- | --- |
   | Many monsters, NPCs and items from other regions | `official_data.grf` absent, or not in `DATA.INI` | The player's folder; the app warns about it |
   | The name in the log is garbled | CP949 read as another encoding | The code that made the path |
   | The file is in the archives under another name | A wrong table: job, item or effect to file | The generator in `scripts/`, then `make generate` |
   | `No sprite path for id` | The server knows an ID that the client's tables lack | The same tables, or the English import (`english/`) |
   | In no archive at all | Missing from kRO's data | A fallback in the client; then `known-missing.txt`, with the reason |
   | Nothing in the log | Loaded, but drawn wrongly: format, alpha, depth, order | `client/lib/renderer/`, `client/lib/formats/` |

3. **Is it in the archives?** With game files in `game-data/`, `client/tools/grf-editor` lists and opens them. Never copy
   anything from them into the repository.
4. **Reproduce** on the computer: `make run-script SCRIPT=<file>` with a warp to the place and a screenshot. If only the
   device shows it, suspect the GPU: the Nova's Adreno driver differs from the desktop's.
5. **Test** the cause with a made-up file or table row, at the lowest level, and only then fix it.
