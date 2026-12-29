# Your own NPCs

rAthena's NPCs are text files in its script language
([documentation](https://github.com/rathena/rathena/blob/master/doc/script_commands.txt), also in `server/doc/`).

## On the device

Make a folder `server_override` in your game folder, laid out as in rAthena:

```text
server_override/
├── npc/            scripts: every new .txt in here is loaded
├── db/import/      items, monsters, skills: rAthena's import tables
└── conf/import/    settings
```

Before every start the app copies these files over the servers' own, and takes them back out when they are gone from the
folder. Updates do not touch the folder. Where a file and a setting in the app disagree, the setting wins. Names may have
plain letters, digits, spaces and `_ - + . ( )`.

*Settings*, *Server files* turns them on and off, lists the files in use, and shows what the server said is wrong in them. If a
file keeps the game server from starting, the app offers to start without them.

## Try one on the computer

1. Write it, for example `hello.txt` in `server/npc/custom/`. Fields are separated by tabs:

   ```text
   prontera,150,180,4	script	Hello	100,{
   	mes "[Hello]";
   	mes "Nice to see you, " + strcharinfo(0) + ".";
   	close;
   }
   ```

2. Load it: add `npc: npc/custom/hello.txt` to `server/npc/scripts_custom.conf`.
3. `make run`, log in as `tester`, and type `@warp prontera 150 177`. After an edit, `@reloadnpcfile npc/custom/hello.txt` loads it
   again without a restart.
4. Copy the file to `server_override/npc/` on the device, or, to keep it in a build of yours, leave it here. Then
   `make test-component TESTS=tests.component.test_servers` loads everything once in both worlds and fails
   on any script error.

An NPC that uses Renewal's items or maps belongs in `server/npc/re/`, loaded by `server/npc/re/scripts_main.conf`, or the
Classic server complains about them.

## Ship it as a setting

NPCs that players switch on and off are one line each in the app: `Npc( "name", ... )` in `ServerSettings.kt`, for the file
`npc/custom/name.txt`. The `add-server-setting` skill has the steps.
