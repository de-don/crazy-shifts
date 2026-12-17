# Crazy Shifts

Random, **global** shifts of the game's numbers. On a timer, a few parameters change for **everyone**: max health 2 or 100, speed, jump height, player size, gravity, reach, block destroy time, explosion resistance, friction, even the tick rate and the weather. Nothing rolls back by itself, the same parameter can be shifted again, and the chaos piles up until somebody wins or the world is unplayable.

## Features
- Player attributes (health, speed, jump, size, gravity, reach and more), also for **mobs**
- Game rules (on/off and whole numbers), tick rate, weather
- Block properties: destroy time, explosion resistance, friction, speed and jump factor (synced to clients that have the mod)
- Safe limits so the game never crashes; `/crazy reset` is the emergency exit
- **Admin settings screen** (default key `K`): interval, changes per shift, madness, pool, mobs, start/stop, shift once, reset
- Works in single player and on servers; players without the mod can still join
- Every shift is announced in chat: `Crazy Shifts: max health 20 -> 4`

![Admin settings screen](https://raw.githubusercontent.com/de-don/crazy-shifts/main/docs/screenshots/settings_open.png)

## Commands (operators)
`/crazy start <seconds> <count> [madness]`, `/crazy stop`, `/crazy once [count]`, `/crazy status`, `/crazy reset`, `/crazy pool <all|attributes|rules|time|blocks>`, `/crazy mobs <on|off>`, `/crazy set interval|count|madness`, `/crazy settings`

## Install
One jar for **Minecraft 26.1, 26.1.1, 26.1.2, 26.2 and 26.3**. Requires Fabric Loader 0.19.3+, Fabric API and Java 25. Put it on the server (and on clients for the settings screen and smooth block shifts).

## Links
Source and issues: https://github.com/de-don/crazy-shifts (CC0-1.0)
