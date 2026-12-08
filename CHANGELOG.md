# Changelog

## 0.1.0 (local, not released)
First prototype. One jar for Minecraft 26.1 - 26.3, works in single player and on a dedicated server (all logic runs
on the logical server; clients do not need the mod).

### Added
- `/crazy start <seconds> <count> [madness]`, `stop`, `once [count]`, `status`, `reset`, `pool <all|attributes|rules|time>`, `mobs <on|off>`
  (operators, permission level 2). `reset` is the emergency exit: every shifted parameter back to its default.
- **Player attributes**: max health, movement speed, size, jump strength, gravity, step height, reach, attack damage,
  armor, luck, and the rest of the game's attribute list, read from the registry at run time (26.2/26.3 add five
  attributes, picked up without a code change). Applied to every online player and re-applied on join.
- **Game rules**: every on/off and whole-number rule (fall damage, mob griefing, keep inventory, PvP, spawn mobs,
  random tick speed, ...). Rules of a disabled experiment (e.g. minecart speed) are skipped. Command-only rules
  (`log_admin_commands`, `send_command_feedback`, ...) are never shifted.
- **Time**: the tick rate (time speed, 20 = normal), kept between 2 and 60. Re-applied after a restart because the
  game itself does not keep it.
- **Weather**: the overworld weather (clear, rain, thunderstorm), part of the "time" pool. Applied via the server's
  weather API with a long duration (6000..12000 ticks). `/crazy reset` sets clear weather.
- **Mobs**: the attribute shifts also apply to every mob, including mobs that spawn or load later. A mob keeps its own
  base (cow 10 health, zombie 20), so it gets the same factor as the players (permanent modifier, value / default; added
  amount for parameters whose default is 0). Max health keeps the mob's share of health. `/crazy mobs <on|off>`
  (default on); `reset` removes the modifiers from loaded mobs and from mobs loaded later.
- Shifts are global, cumulative, never rolled back by themselves, the same parameter can be shifted again; a shift
  never leaves a value unchanged. Every shift is announced in chat (`Crazy Shifts: gamerule fall damage on -> off`,
  `Crazy Shifts: weather clear -> rain`).
- State in `<world>/crazyshifts.json`, written atomically; a damaged file never breaks a world load.
- Safe limits: health at least 1, size 0.1 - 8, tick rate 2 - 60, weather 0 - 2, tamed ranges for zero-default parameters.

### Tested
- 10+ unit tests, 9 server gametests on 26.1, 26.1.1, 26.1.2, 26.2, 26.3; the 26.1.2 jar runs on real dedicated
  servers of 26.1, 26.1.2, 26.2, 26.3 (`docs/smoke_servers.sh`).

### Not yet
Per-mob-type shifts, block / item / loot properties, a settings screen, a per-player mode, a Modrinth release.
