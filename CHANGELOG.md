# Changelog

What this fork changes for players and builders, newest first. The original project's changes are in
[its releases](https://github.com/si-klyde/nostalre-launcher/releases).

## 1.2.0 (2026-12-31)

### For players

#### Added

- **A Game Master page** in the menu, under *Commands*, when the account is set to GM in the app's settings: give yourself any
  item, gear or card, set what you wear to any +level, enchant it with INT+3 and the like, warp to any map, bring any monster
  to you, and gain base and job levels. Everything can be searched by name, and items are sorted: weapons into daggers, katars
  and so on, gear and cards by where they are worn, consumables by what they do. At first it shows what your class can use at
  your level and what has a picture; Y shows more.

#### Fixed

- **Retry after a failed download of the English text** no longer runs beside what was left of the failed one, which could
  write the same files and put the download's progress back over the message.

## 1.1.0 (2026-12-31)

### For players

#### Added

- **Dwarven Forge,** a new look in black iron and embers for the menu, the HUD, the shops, the talks and every other
  window, and for the app: your characters, the creation of a new one, the settings and the loading screen. The windows that
  are still the original game's become old paper in an iron frame. The game and the app now start in it, after an update
  too. For the look of before, choose *Plain* in the game's *Settings*, *Display*, *Window look*; the app follows when you
  come back to it.
- In that look an item's details are a large window that shows the cards in an item by name, scrolls with the right
  stick and closes with B.
- **An HD-2D look:** the world as a miniature, sharp around your character and softly blurred nearer and farther, with warmer
  light, deeper shadows and darker corners. Off until you turn it on in the game's *Settings*, *Graphics*, *HD-2D look*, with
  *Depth blur* for how soft it gets. It needs *HD graphics*, which the *Enhanced* look turns on.

#### Changed

- **One loading screen,** in the look of the menus, from the start of the app through *Play* to every new map, in place of the
  original game's pictures and the app's plain messages.

#### Fixed

- The controller's wheel lies over the skill rows and the "up" buttons, which hid the names of some of its entries.
- The question before a save is replaced scrolls when it names many characters: *Cancel* could be pushed off the screen.
- In the storage and the cart, Select + B no longer opens an item's details over the question of how many to move.
- A card's window closes with the others when the connection is lost.
- The game's settings survive when Android ends the app while it is writing them.

## 1.0.0 (2026-12-30)

### For players

#### Added

- **Saves:** automatic backups in the shared storage, export, import, and going back to a backup. The servers save every
  minute, stop in order, and are started again when one crashes.
- **Settings in tabs,** many of them new, with three play styles to start from: Classic feel, Solo Adventure, Weekend Hero.
  An *Adventurer* account may use the commands that suit playing alone.
- **Classic,** the pre-renewal game, as a second world with characters of its own (in builds made with `make build-classic`).
- **The controller,** mostly by alvarodms: a skill bar that shows its buttons, remapping, a quick wheel, and quests, party,
  selection boxes, upgrades, death and teleport menus without touch.
- **Target lock:** the D-pad chooses whom to fight without attacking, and the back buttons and D-pad take a job of your choice.
- **A third-person camera,** low behind your character, on M2 or in *Settings*, *Gameplay*, *Camera*. It turns with you as you
  walk, and stays out of the ground and the walls.
- **The mouse cursor on a button:** M1, or Select + R3, shows and hides it, for the windows that are still the old ones. It
  comes by itself for trading, stocking a shop, the mailbox and skills that need a place.
- **Touch controls** can be turned off, in the hub (*Settings*, *Look*) and in the game (*Settings*, *Display*).
- **Buttons drawn where they are:** X on top and A right as on the Nova, or the Xbox way, in *Settings*, *Controller*.
- **Put it down:** when the game leaves the screen your character is saved and monsters leave it alone until you are back.
  When the connection is lost, the game goes back in by itself.
- **Instances for one:** every instance lets a player in alone.
- **Auto-fight,** after Eppy-xDYS: off until you allow it, and it stops before harm.
- **A Commands page** in the menu: recruit a companion, emotes, chat lines and `@go` without a keyboard.
- **AI players,** mostly by alvarodms: they join your party, camp in parties you can join, keep shops in towns, and take
  their level from the map. Also the Booster Event, a pickup area, and a pillar of light over rare drops.
- **Companions** of up to five, set in the app. They are back when you log in, go into instances and fight MVPs, and tanks
  draw the monsters. The Recruiter in Prontera has one for you when nobody is near.
- **More NPCs** to switch on: Explorer Warper, MVP Room, MVP Arena, MVP Ladder, Bank, and seasonal events by date.
- **Looks:** Original, Enhanced and Battery, and 30, 60 or 120 frames a second. *Continue at once* skips the hub.
- **Your own server files:** scripts, items and settings in `server_override/` of the game folder.
- A help page, and logs you can export from the app.
- The English text covers the whole quest log, map banners, special pop-ups, achievements and titles.
- Maps without a picture in the archives get a minimap drawn from the map itself, also when you walk into them.
- A Friends page in the menu: whisper, add and remove without the old window.

#### Changed

- **The right stick turns and tilts the camera,** no longer the cursor. Without a cursor, A acts on the locked target or on the
  nearest item, NPC or monster, and B closes or lets go. Select + B is the menu of a locked player.
- **M1 and M2 have new jobs:** the mouse cursor and the camera. Slot 1 is still on L1 + Y, and sitting on L3. A button you had
  given another job keeps it; one you had set to its old default (slot 1 on M1, sitting on M2) moves too. Set it again in
  *Settings*, *Controller*.
- The app has its own ID, `com.nostalre.nova`, and installs beside the original.
- Sleep no longer ends the session, and tapping the icon returns to a running game.
- The cart is a panel like the storage, and a finger drags lists.
- The death menu, questions and messages are dark panels with a marked choice and the buttons that press it.
- The world map fills the screen, frames the map you are on (in a dungeon, the one you came in from) and names the one you
  point at.
- *Companions* in the menu is now *Pet & Helpers*. The companions you recruit are under *Party*.
- Dialogs, menus and touch controls are laid out for a narrow 4:3 screen.
- Frames come at an even pace, and music is decoded beside the game rather than in it.

#### Fixed

- Game folders whose archives are all in the older 0x200 format are accepted, and encrypted entries are read.
- NPC portraits and login pictures that were there but not found.
- The left stick walks the way it is pushed. Before, it kept to eight directions, seldom the right one with the camera turned.
- B cancels a companion's skill that waits for a target.
- Buttons that stayed pressed after a loading screen, and a wheel left open by a warp.
- Announcements, chat and names no longer show over or through the full-screen menu; announcements wait until it closes.
- The game starts with the controller's hints when Play was pressed with one, and shows no mouse cursor until it is moved.
- Putting a skill or an item on the skill bar with a controller shows its three sets and their buttons, not a keyboard's keys.
- The sticks and triggers bring the controller's hints back after a touch, as the buttons do.
- The D-pad alone locks only enemies, players only with Select, and a locked player's name shows.
- The chat line and other text fields are no longer hidden by the on-screen keyboard.
- The buttons for new status and skill points no longer cover the menu, the chat or *Start Menu*, and go away with the last point.
- The list of what attacks you, the party and the chat each have their own place.
- Closing the storage also closes the inventory window that opened with it, and it no longer shows behind the storage's page.
- The mouse cursor, the green cell under it and what it lights up go away while you play with the controller, after typing or
  a touch too. A second slot no longer lights up when you put a skill on the skill bar.
- On the world map the D-pad starts from the map you are on.
- Announcements have a place of their own on a dark plate, between the party and the minimap, and long ones are wrapped. At
  the 200% interface scale there is no room between the two: they go over the minimap.
- The chat over the on-screen keyboard no longer covers the party, nor a long map name the buttons beside the minimap.
- The hub shows the whole name of the map a character is on.
- A never answers a party invitation and the dialog under it at once.
- A session that ended with the app swiped away is backed up at the next start: launchers that kill the app left it without one.
- The hub shows map names in English as soon as the English text is installed.
- When the device is full and a save fails, all of it is saved again as soon as there is room. Before, an item put into the
  storage could be lost, one taken out could be there twice, and quest steps and achievements could go back.
- Companions come back with the name they had, AI players wear only clothes colours that exist, and one carried off by a
  Snatch is no longer replaced by somebody else.
- Logging in shows no version or welcome lines of the server software, and the Academy's tips name the sticks and triggers.

### For builders

#### Added

- `make` as the one way in, with a VS Code menu and tasks for the same commands, and CI on GitHub that runs them.
- Tests at every level, up to a run on the Nova in a separate test app.
- `make install` backs the save up before it updates the app; `make backup-save` does only that.
- `make release` and a workflow that drafts releases from tags; `make upstream` and a weekly report of what is new there.
- Guides for people and for Claude, with agents and skills for the common jobs.
- An interactive overview of the three repositories in one offline file, `docs/nostalre-nova-v1.0.0.html`.

#### Changed

- The scripts run on macOS as it comes, with bash 3.2.
- rAthena's own workflows no longer run in the server fork.

### Not finished

- Classic has not been played through, and Renewal still needs long play.
- Trading, catching pets, companion skills and refining have not been tried on the device with the buttons alone.
