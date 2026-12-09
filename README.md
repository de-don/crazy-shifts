# Crazy Shifts

A Fabric mod for **Minecraft 26.1 - 26.3** (one jar for all). On a timer, random numeric parameters of the game
change **for everyone**: max health 2 or 100, speed, jump height, size, gravity, reach, block destroy time, explosion resistance... Even if it makes the
game unplayable. The changes pile up, nothing rolls back by itself, and the same parameter can be shifted again.

> Status: prototype 0.1, not released. Shifts player attributes, game rules, the tick rate, the weather, and block properties (no world border by design). Works in single player and in multiplayer.

## Multiplayer

Install the mod on the **server** and on **clients**. When both sides have the mod, block property shifts (destroy time, friction, speed factor, jump factor) are synced via a clientbound payload so the client predicts movement and mining speed correctly — no rubber-banding.

Players **without the mod can still join and play**. For them, mining speed and movement properties (destroy time, friction, speed factor, jump factor) will mismatch the server and feel laggy/jerky. Explosion resistance is server-only and always correct.

Admin settings (interval, count, madness, pool, mobs) are stored per world in `crazyshifts_settings.json` and synced to clients that have the mod, so an admin settings screen (planned) can show and change them.

## Commands (operators, permission level 2)

- `/crazy start <seconds> <count> [madness]`: every `<seconds>` shift `<count>` random parameters.
  `madness` 1.0 = from x0.1 to x10 of the default, 0.5 = milder, 2.0 = wilder (always inside safe limits).
- `/crazy pool <all|attributes|rules|time|blocks>`: what may be shifted (default all). The "time" pool includes the tick rate and the weather. The "blocks" pool shifts block properties (destroy time, explosion resistance, friction, speed factor, jump factor).
- `/crazy mobs <on|off>`: attribute shifts also hit mobs, including new spawns (default on).
- `/crazy stop`: stop the timer (the changes stay).
- `/crazy once [count]`: one shift right now.
- `/crazy status`: run state and every shifted parameter.
- `/crazy reset`: emergency exit, all parameters back to the defaults (weather becomes clear, blocks restored).
- `/crazy set interval <seconds>`: set the timer interval (1..86400, default 30).
- `/crazy set count <n>`: set parameters per shift (1..50, default 1).
- `/crazy set madness <x>`: set the madness factor (0.1..3.0, default 1.0).
- `/crazy settings`: prints every setting and whether the timer runs.

Every shift is announced in chat: `Crazy Shifts: max health  20 -> 4`, `Crazy Shifts: weather  clear -> rain`, `Crazy Shifts: block stone destroy time  1.5 -> 0.3`.

## How it works

- Parameters: player attributes (max health, speed, size, ...), game rules (on/off and whole numbers), the tick rate (time speed), the weather (clear, rain, thunderstorm), and block properties (destroy time, explosion resistance, friction, speed factor, jump factor), all read from the live game registries (so the five new attributes in 26.2/26.3 are included; block list adapts to version).
- Values live in `<world>/crazyshifts.json` and are re-applied to every player who joins.
- Admin settings live in `<world>/crazyshifts_settings.json` (separate from the shifts file) and are loaded on world start, saved on every change and on world stop.
- Safe limits keep the game from crashing (health at least 1, size 0.1 - 8, tick rate 2 - 60, weather 0 - 2, block destroy_time 0.05..200, explosion_resistance 0..10000, friction 0.1..1.05, speed_factor 0.1..3, jump_factor 0..3); `/crazy reset` undoes everything.
- Block property shifts use Mixin accessors to modify `final` fields on `BlockBehaviour` and `BlockStateBase`. Defaults are captured once per JVM session (on first `SERVER_STARTED`) and restored on `SERVER_STOPPING`/`SERVER_STOPPED` so shifts don't leak between worlds in the same game session.

## Building

JDK 25. `./gradlew build` (see `docs/decisions.md` for the version matrix and local JDK path).
Decisions and the roadmap: `docs/decisions.md`. License: CC0-1.0.
