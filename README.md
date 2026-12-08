# Crazy Shifts

A Fabric mod for **Minecraft 26.1 - 26.3** (one jar for all). On a timer, random numeric parameters of the game
change **for everyone**: max health 2 or 100, speed, jump height, size, gravity, reach... Even if it makes the
game unplayable. The changes pile up, nothing rolls back by itself, and the same parameter can be shifted again.

> Status: prototype 0.1, not released. Shifts player attributes, game rules and the tick rate; blocks and items come later (no world border by design). Works in single player and in multiplayer (server-side only: players do not need the mod).

## Commands (operators, permission level 2)

- `/crazy start <seconds> <count> [madness]`: every `<seconds>` shift `<count>` random parameters.
  `madness` 1.0 = from x0.1 to x10 of the default, 0.5 = milder, 2.0 = wilder (always inside safe limits).
- `/crazy pool <all|attributes|rules|time>`: what may be shifted (default all).
- `/crazy mobs <on|off>`: attribute shifts also hit mobs, including new spawns (default on).
- `/crazy stop`: stop the timer (the changes stay).
- `/crazy once [count]`: one shift right now.
- `/crazy status`: run state and every shifted parameter.
- `/crazy reset`: emergency exit, all parameters back to the defaults.

Every shift is announced in chat: `Crazy Shifts: max health  20 -> 4`.

## How it works

- Parameters: player attributes (max health, speed, size, ...), game rules (on/off and whole numbers) and the tick rate (time speed), all read from the live game registries (so the five new attributes in 26.2/26.3 are included).
- Values live in `<world>/crazyshifts.json` and are re-applied to every player who joins.
- Safe limits keep the game from crashing (health at least 1, size 0.1 - 8, ...); `/crazy reset` undoes everything.

## Building

JDK 25. `./gradlew build` (see `docs/decisions.md` for the version matrix and local JDK path).
Decisions and the roadmap: `docs/decisions.md`. License: CC0-1.0.
