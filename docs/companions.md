# Companions

The other adventurers you meet are run by the server. Some will come with you.

- **Invite one:** *Commands* in the menu recruits the player you locked, or one nearby. Or right-click them and invite them, or
  whisper `party` to them; without a party of your own, the whisper makes one. Up to three come along: *Settings*, *AI Players*,
  *Companions* sets 0 to 5.
- **They follow you,** across maps too, and fight, heal and buff as their class does. They stand by role: tanks in front,
  healers and casters behind.
- **EXP:** on *Even Share* their kills count for you, like any party member's. The official level gap for sharing holds.
- **They can die.** Resurrect them, or they get up beside you after a minute, or when you change map.
- **Send one off:** with *Commands* again, or whisper `bye` or `leave`, or expel them from the party.

On some levelling maps AI players camp as a party of their own. Enter the leader's chat room, or whisper `party` to a member,
to be asked in: you get their heals, buffs and songs until you leave the map.

## Not there yet

Companions leave when you log out, do not enter instances and mostly keep away from bosses. Changing these three is planned.

## For developers

They are the Population Engine's shells: `server/src/map/population_engine.cpp`, with battle settings in
`server/conf/battle/population_engine.conf`. `server/NOSTALRE.md` describes the rules in full.
