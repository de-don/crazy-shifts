# Crazy Shifts: decisions

## What it is
A Fabric mod for Minecraft 26.1 - 26.3. Random, GLOBAL shifts of the game's numeric parameters: max health, speed,
jump height, size, gravity, reach and more. An admin starts a series (`/crazy start <seconds> <count>`), every shift
changes `count` random parameters for ALL players, nothing rolls back by itself, the same parameter can be shifted
again. Idea and requirements: `~/Projects/minecraft-mod-ideas/crazy-shifts.md`.

## One jar for every version (decision of 2026-12-08)
- One jar for 26.1, 26.1.1, 26.1.2, 26.2 and 26.3 (`"minecraft": ["~26.1","~26.2","~26.3"]`), built on 26.1.2, like
  damageblockswap. CI builds and runs ALL tests and gametests on every version of the matrix; a version stays in
  `fabric.mod.json` only while that matrix is green (a new Minecraft = a new row, then widen the range).
- Why it can work: the attribute classes (`Attribute`, `RangedAttribute`, `AttributeInstance`, `AttributeMap`) have
  identical signatures in 26.1, 26.2 and 26.3 (checked with javap on the loom jars). `LivingEntity`, `ServerPlayer`,
  `MinecraftServer` and `BuiltInRegistries` DO change between versions (bed sleeping, item drop, server publishing,
  worldgen registries); the mod uses none of the changed members. Keep it that way: before using a new game API,
  diff its signature across 26.1/26.2/26.3 first (`javap -cp ~/.gradle/caches/fabric-loom/<v>/minecraft-merged.jar`).
- The set of parameters is read from `BuiltInRegistries.ATTRIBUTE` at run time, NOT from the `Attributes` constants:
  26.2 and 26.3 add five attributes (bounciness, friction_modifier, air_drag_modifier, name_tag_distance,
  below_name_distance) that the same jar then shifts without a code change; a stored value for an attribute that the
  running game does not have is simply skipped.

## Scope of 0.1 (user: "do it simply first, then extend")
- Player attributes, game rules (bool + int) and the tick rate (2026-12-08). Not yet: block/item properties, loot. World border: deliberately NOT planned (user decision 2026-12-08).
- Single player AND multiplayer: everything runs on the logical server (integrated server in single player), no client code, no packets; `/tick rate` itself syncs the clients. Do not add client-only code without a sync plan.
- Game rules: `GameRules`, `GameRule`, `GameRuleMap`, `TickRateManager`, `WorldBorder` are identical on 26.1-26.3 (javap). Some rules are feature-gated (`max_minecart_speed` throws "invalid game rule" without the minecart experiment): filter with `server.getGameRules().availableRules()`, never assume the registry list is usable. Gamerules are the server's own, tick rate is NOT persisted by the game, so the mod re-applies it on start.
- Parameter ids: `minecraft:max_health` (attribute), `rule/minecraft:fall_damage` (game rule), `world/tick_rate` (time). Old saved files stay valid.
- The state lives in `<world>/crazyshifts.json` (plain `parameter -> value`), written atomically. A plain file, not
  the Minecraft save-data API, because that API moved between 26.x versions; a file keeps one jar working.
- On join a player gets every stored value (they may have been offline); `setBaseValue` also persists in the
  player's own save, so the file mostly matters for players who join later.
- Safety (`Safety.java`): the mod may be crazy but not crash the game or soft-lock the world. Health >= 1, size
  0.1..8, gravity, jump, speed, reach have tighter limits than the game's own ranges; everything else is clamped to
  the game range and +-1e4. `/crazy reset` is the admin's emergency exit.

## Mobs (2026-12-08)
- Players: `setBaseValue(absolute)`. Mobs: permanent `AttributeModifier` with id `crazyshifts:shift` (ADD_MULTIPLIED_TOTAL = value/default-1, or ADD_VALUE when the default is 0), because every mob type has its own base. Reconciled on `ServerEntityEvents.ENTITY_LOAD` (new spawns, chunk loads; also removes stale modifiers when the state is empty) and for all loaded mobs after a shift/reset/`/crazy mobs`. `AttributeModifier`, `AttributeInstance`, `Operation` identical on 26.1-26.3.
- Not done: per-mob-type shifts, mob-only attributes (follow_range is shifted like the rest), a mob-specific safe window (the game's own attribute range clamps).

## Next (not built)
1. Day time / weather (optional), `/crazy pool` presets in the settings screen.
2. Per-player mode (the user chose global for now).
3. Block properties (needs a client mod and a sync packet), then items, loot.
4. Settings screen (Cloth Config as in the older mods) and the shift log.
5. Release: Modrinth page, per-version file decisions as in `~/.hermes/skills/software-development/fabric-mod-release`.

## Building locally
JDK 25: `~/.hermes/tools/jdk25/jdk-25.0.5.1+2/Contents/Home` (no system Java on this Mac).
`export JAVA_HOME=...; ./gradlew build --no-daemon`; other versions:
`./gradlew build -Pminecraft_version=26.2 -Pfabric_api_version=0.161.0+26.2 --no-daemon`.
