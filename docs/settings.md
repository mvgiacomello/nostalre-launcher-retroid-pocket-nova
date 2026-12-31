# Settings and play styles

*Start* in the hub opens the settings, in tabs: L1 and R1 change tab, the D-pad moves and changes, Y puts a tab back to its
defaults, X leaves without saving. The servers restart with the new settings when you leave the screen; characters keep
everything. Each world has its own.

## Play styles

Asked at the first start, changed at any time. A style only sets these values; change any of them afterwards.

| | Classic feel | Solo Adventure (recommended) | Weekend Hero |
| --- | --- | --- | --- |
| Base and job EXP | 1x | 5x | 25x |
| Quest EXP | 1x | 3x | 10x |
| Item drops / cards | 1x / 1x | 3x / 5x | 10x / 25x |
| EXP lost by dying | 1% | none | none |
| Bosses come back | official | 2x as fast | 5x as fast |
| Travel | Warpras take you only where you have been | Warper, everywhere | Warper, everywhere |
| MVP Room | off | off | on |

## Tabs

| Tab | Settings |
| --- | --- |
| Rates | Base EXP, Job EXP, Quest EXP, Item drops, Card drops, Multi level-up, Party EXP bonus |
| Monsters | Monsters (how many), Respawn speed, Boss respawn |
| AI Players | AI players, Max AI players, How busy, Companions, Smart skills, AI parties, Transcendent, Daily routine, AI chat, AI replies |
| AI Shops | AI shops, Shops per town, Shops in, Shop prices, Shops move, Sell loot, Sell supplies, Sell gear, Cards in shops |
| Character | Death penalty, HP/SP regen, Autoloot, Pickup area, Quick Teleport Lv 1, Starter wings |
| NPCs | On at first: Job Master, Warper, Healer, Stylist, Reset Girl, Arena Manager. Off at first: Platinum Skills, Mount Rental, Shop Street, Card Remover, Item Signer, Booster Event |
| Extras | Seasonal event, Explorer Warper, MVP Room, MVP Arena, MVP Ladder, Bank |
| World | Renewal or Classic, when the app has both: [worlds](worlds.md) |
| Look | Original, Enhanced (lighting, bloom, grass, shadows) or Battery (30 frames a second), the frame rate: 30, 60 or 120 ([measured](#look-and-frame-rate)), and whether the game has [touch controls](controls.md#touch). The windows have a look of their own, Dwarven Forge or Plain: in the game, *Settings*, *Display*, *Window look* |
| Account | Which `@commands` you may type: Player, Adventurer (the ones that suit playing alone: `@go`, `@autoloot`, `@whodrops`, `@mobinfo`) or GM (all, and a *Game Master* page in the game's menu: [controls](controls.md#the-game-master-page)). And *Continue at once*, which skips the hub |
| Game text | The English text: install, update, remove |
| Server files | Scripts, items and settings of your own for the servers: [your own NPCs](custom-npcs.md) |
| Save | Export, import and automatic backups: [saves](saves.md) |
| Storage | The room everything takes, and another game folder |

The selected row explains itself at the bottom of the screen.

## Where they go

The app writes them as rAthena settings into the servers' `conf/import/` at every start, never into the shipped files. What
the game itself offers (sound, graphics, windows, controller, [camera](controls.md#camera)) is in the client's `config.json`;
every key is described in `client/docs/configuration.md`. Look and *Touch controls* are in both: a choice in the hub goes to
the next game once, and what you then change in the game stays. To add a setting, see the `add-server-setting` skill in
`.claude/skills/`.

## Look and frame rate

Measured on a Retroid Pocket Nova while walking through a town full of AI players, for about ten seconds each. The charger
was connected, so this says nothing about how long the battery lasts.

| Look | Frame rate set | Frames a second | One CPU core used by the game | GPU |
| --- | --- | --- | --- | --- |
| Original | 60 | 60 | 33% | 38 °C |
| Original | 120 | 120 | 38% | 40 °C |
| Enhanced | 60 | 60 | not measured | 39 °C |
| Enhanced | 120 | 81 to 95 | not measured | 42 °C |
| Battery | 30 | 30 | 15% | 37 °C |

The third-person camera holds the same 60 frames a second at the 60 setting, in Original and Enhanced: measured in Prontera and in
the tall grass of a field. The first seconds after a map change can dip, into the fifties in Enhanced.

The HD-2D look, in the game's *Settings*, *Graphics*, holds 60 at the 60 setting too, for 19 to 27 % more work for the graphics
chip in Enhanced. Its battery use and heat were not measured, nor the 120 setting.
