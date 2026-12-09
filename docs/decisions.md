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
- Player attributes, game rules (bool + int), the tick rate, weather, and **block properties** (2026-12-08). Not yet: item/loot properties. World border: deliberately NOT planned (user decision 2026-12-08).
- Single player AND multiplayer: everything runs on the logical server (integrated server in single player), no client code, no packets; `/tick rate` itself syncs the clients. Do not add client-only code without a sync plan. **Block property changes apply to static Block objects shared by integrated server and client in single player; step B (client sync packet) will call the same BlockShifts.apply().**
- Game rules: `GameRules`, `GameRule`, `GameRuleMap`, `TickRateManager`, `WorldBorder` are identical on 26.1-26.3 (javap). Some rules are feature-gated (`max_minecart_speed` throws "invalid game rule" without the minecart experiment): filter with `server.getGameRules().availableRules()`, never assume the registry list is usable. Gamerules are the server's own, tick rate is NOT persisted by the game, so the mod re-applies it on start.
- Parameter ids: `minecraft:max_health` (attribute), `rule/minecraft:fall_damage` (game rule), `world/tick_rate` (time), `block/minecraft:stone#destroy_time` (block property). Old saved files stay valid; unknown block ids in another version are skipped silently.
- The state lives in `<world>/crazyshifts.json` (plain `parameter -> value`), written atomically. A plain file, not
  the Minecraft save-data API, because that API moved between 26.x versions; a file keeps one jar working.
- On join a player gets every stored value (they may have been offline); `setBaseValue` also persists in the
  player's own save, so the file mostly matters for players who join later.
- Safety (`Safety.java`): the mod may be crazy but not crash the game or soft-lock the world. Health >= 1, size
  0.1..8, gravity, jump, speed, reach have tighter limits than the game's own ranges; everything else is clamped to
  the game range and +-1e4. Block properties: destroy_time 0.05..200, explosion_resistance 0..10000, friction 0.1..1.05, speed_factor 0.1..3, jump_factor 0..3. `/crazy reset` is the admin's emergency exit.

## Mobs (2026-12-08)
- Players: `setBaseValue(absolute)`. Mobs: permanent `AttributeModifier` with id `crazyshifts:shift` (ADD_MULTIPLIED_TOTAL = value/default-1, or ADD_VALUE when the default is 0), because every mob type has its own base. Reconciled on `ServerEntityEvents.ENTITY_LOAD` (new spawns, chunk loads; also removes stale modifiers when the state is empty) and for all loaded mobs after a shift/reset/`/crazy mobs`. `AttributeModifier`, `AttributeInstance`, `Operation` identical on 26.1-26.3.
- Not done: per-mob-type shifts, mob-only attributes (follow_range is shifted like the rest), a mob-specific safe window (the game's own attribute range clamps).

## Block properties (2026-12-08, Step A)
- **Why Mixin accessors**: `BlockBehaviour` fields (`explosionResistance`, `friction`, `speedFactor`, `jumpFactor`) and `BlockStateBase.destroySpeed` are `final`. Mixin `@Mutable @Accessor` setters are the cleanest way to modify them without `@Inject`/`@Overwrite`. Verified identical on 26.1/26.2/26.3 via `javap -p`.
- **Why defaults captured once**: `Block` objects are static singletons. Their original values must be saved before the first shift, so we can restore them on `/crazy reset` and on world stop. Captured on first `SERVER_STARTED` if not yet captured; the static `DEFAULTS` map survives world changes in the same JVM.
- **Why static state restored on stop**: In single player, the same JVM loads multiple worlds sequentially. If we don't restore defaults on `SERVER_STOPPING`/`SERVER_STOPPED`, a shift from world A would leak into world B. `BlockShifts.resetAll()` is called on stop to prevent this.
- **Pool "blocks" and "all" sampling**: ~5000 block parameters vs ~100 others. The "all" pool includes all non-block params + a random sample of at most 8 block params per shift, so blocks don't drown everything.
- **Applying**: `BlockShifts.apply(id, value)` sets the property on the Block (all states for destroy_time). Works on server thread. `/crazy reset` restores captured defaults. Re-applied on `SERVER_STARTED` (`applyWorld`). All applying code in `BlockShifts` so step B can call it from client too.

## Block properties (2026-12-08, Step B: Client Sync)
- **Why a full snapshot instead of deltas**: The snapshot is tiny (at most ~5000 entries × ~50 bytes = ~250 KB, usually far fewer), idempotent (applying the same snapshot twice is a no-op), and survives reconnects cleanly — a joining player gets the exact current state without needing to track history. Deltas would require sequence numbers, acknowledgments, and recovery logic for lost packets.
- **Why defaults are captured on the client too**: `BlockShifts.applySnapshot()` calls `captureDefaults()` first (idempotent). This handles the case where a client joins a server with active shifts but never ran a server itself (no `SERVER_STARTED` event on the client). Without captured defaults, dropped shifts couldn't be restored to their original values.
- **Why the 20000 entry cap on decode**: A hostile or buggy server could send an arbitrarily large map to exhaust client memory. The cap (20000 entries, well above the ~5000 possible block parameters) bounds allocation while allowing future growth. Excess entries cause a decode exception and the payload is discarded.
- **Why clients without the mod can join**: The payload is registered via `PayloadTypeRegistry.clientboundPlay()` but `ServerPlayNetworking.canSend(player, TYPE)` checks if the client announced support during login. Players without the mod simply don't receive the snapshot; their local blocks stay at defaults, causing prediction mismatches (rubber-banding on mining/movement) but the server's authority on explosion resistance and other server-only properties remains correct.
- **Why `ClientPlayConnectionEvents.DISCONNECT` resets blocks**: When a player leaves a server with active shifts, the static `Block` objects must not keep those shifts for the next single-player world or another server. `BlockShifts.resetAll()` on disconnect (run on the client thread) cleans this up. In single player, the integrated server stop also calls `resetAll()`; calling it twice is harmless.

## Next (not built)
1. Day time / weather (optional), `/crazy pool` presets in the settings screen.
2. Per-player mode (the user chose global for now).
3. Items, loot.
4. Settings screen (Cloth Config as in the older mods) and the shift log.
5. Release: Modrinth page, per-version file decisions as in `~/.hermes/skills/software-development/fabric-mod-release`.

## Settings screen — server side (Step C, 2026-12-09)
- **Why a separate settings file (`crazyshifts_settings.json`)**: The shifts file (`crazyshifts.json`) is owned by `ShiftState` and stores the accumulated parameter values. Mixing run configuration (interval, count, madness, pool, mobs) with shift data would make the file format less clear and couple two different concerns. A separate file lets us evolve the settings schema independently, and the settings are small enough that a plain JSON file is trivial to manage.
- **Why the server re-checks permissions on every payload**: The commands already require permission level 2 (gamemaster) via `Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)`. A network payload could be sent by a modded/hacked client that bypasses the command parser, so the server must verify `Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack())` for every serverbound payload (`SettingsRequestPayload`, `SettingsUpdatePayload`, `ActionPayload`). Non-admins get a `SettingsPayload` with `allowed=false` and no state changes. This check is identical on 26.1, 26.2, and 26.3 (verified with `javap` on `ServerPlayer.createCommandSourceStack()` and `Commands.LEVEL_GAMEMASTERS`).
- **Why a rate limit (20 payloads/second/player)**: A modded client could flood the server with `SettingsUpdatePayload` or `ActionPayload` packets, causing CPU waste or state thrashing. A simple per-player counter (reset every second) bounds the impact. The limit is generous for legitimate use (a settings screen might send a few updates per second) but stops abuse. The counter is in-memory only; no persistence needed.
- **Why `Settings` is plain Java with no Minecraft types**: Unit testable without bootstrapping the game. The same class is used on the server and (via `ClientSettings`) on the client. Validation clamps or ignores bad input instead of throwing, so a corrupted file or a malformed packet never crashes the server.
- **Why `running` and `shiftedCount` are runtime-only in `Settings`**: `running` (the timer) is started/stopped by an admin each session; it should not auto-resume on world load. `shiftedCount` is a session statistic for the UI. Neither belongs in the persisted config.
- **Why `pool` and `mobs` commands now persist**: Previously they were runtime-only. Making them persist means an admin's preferred pool and mobs setting survives a server restart, which is the expected behavior for a "settings" screen.

## Settings screen — client side (Step D, 2026-12-09)
- **Why a `Screen` over server payloads with server-side permission re-check**: The screen is a client-side GUI that sends `SettingsUpdatePayload`/`ActionPayload` and receives `SettingsPayload`. The server already re-checks permissions on every payload (Step C), so the client screen doesn't need its own permission logic — it just shows the `allowed=false` message if the server denies access. This keeps the server authoritative and the client dumb.
- **Why `setScreenAndShow` instead of `setScreen`**: `Minecraft.setScreen(Screen)` and the field `Minecraft.screen` are gone/changed in 26.2 and 26.3. `Minecraft.setScreenAndShow(Screen)` exists in all three versions (26.1, 26.2, 26.3) — verified with `javap` on the merged jars. Using only `setScreenAndShow` ensures the one jar works across all versions.
- **Why `isPauseScreen = false`**: The screen must not pause the game in single player so the admin sees shifts happen live (health changing, blocks updating, etc.). `isPauseScreen()` is identical on 26.1-26.3 (verified with `javap`).
- **Why key `K` (unbound by default)**: `GLFW.GLFW_KEY_K` is not bound by default in vanilla Minecraft 26.x (checked against default keybinds). Avoided common keys like `G`, `H`, `J`, `L`, `P`, `C`, `V`, `B`, `N`, `M` which have default bindings. The key is registered via Fabric's `KeyMappingHelper.registerKeyMapping()` with a custom category `crazyshifts:crazyshifts` (translation key `key.category.crazyshifts`), verified identical on all three versions and Fabric API 0.155.3+/0.161.0+/0.167.0+.
- **Why own `settingsScreenOpen` flag instead of `Minecraft.screen`**: `Minecraft.screen` field is gone in 26.2/26.3. The static flag `SettingsScreen.settingsScreenOpen` is set in `init()` and cleared in `onClose()`/`removed()`, giving reliable screen state tracking without relying on changed internals.
- **Why sliders send on release, not on drag**: `AbstractSliderButton.applyValue()` is called only when the mouse is released (or keyboard interaction ends). The screen overrides `applyValue()` to send `SettingsUpdatePayload` only then, avoiding packet spam during drag. The server still receives all current values in each payload (not deltas), so it stays the source of truth.
- **Why `ClientSettings` helpers are pure Java**: `intervalSecondsToIndex`, `madnessToIndex`, `formatInterval`, etc. are in `ClientSettings` (common code, no Minecraft imports) so they are unit-testable without bootstrapping the game. Round-trip and clamping tests verify correctness.
- **Why language files tested**: Unit test `LanguageFilesTest` reads `en_us.json` and `ru_ru.json` from classpath resources, parses keys with a simple regex (no JSON library), and asserts both files have identical keys and that every key used in `SettingsScreen`/`CrazyShiftsClient` appears in both. The author is Russian, so `ru_ru.json` is maintained alongside `en_us.json`.

## Building locally
JDK 25: `~/.hermes/tools/jdk25/jdk-25.0.5.1+2/Contents/Home` (no system Java on this Mac).
`export JAVA_HOME=...; ./gradlew build --no-daemon`; other versions:
`./gradlew build -Pminecraft_version=26.2 -Pfabric_api_version=0.161.0+26.2 --no-daemon`.

## Cross-version lessons from the client gametest (2026-12-09)
- **Run the client test, it finds what reviews cannot**: `./gradlew runClientGameTest` (also with `-Pminecraft_version=26.3 -Pfabric_api_version=0.167.0+26.3` and 26.2 / 0.161.0+26.2) opens a real game window, creates a single-player world, presses K, drags the sliders with simulated mouse input, clicks the buttons and takes screenshots (`build/run/clientGameTest/screenshots`, copies in `docs/screenshots`). It found: sliders that never sent anything, widgets off screen, a truncated message, a stale 'screen open' flag, and the two renumbering bugs below. A test that calls `setSliderValue`/`applyValue` by reflection proves nothing: drive everything through `TestInput`.
- **Minecraft 26.3 renumbered mouse buttons and key codes** (`InputConstants.MOUSE_BUTTON_LEFT` 0 -> 1, `KEY_K` 75 -> 14, `KEY_RIGHT` 262 -> 79). A game constant is inlined by javac, so a number written in the mod, or `InputConstants.KEY_K` in a one-jar mod, is right for ONE version only. In the mod resolve by NAME at run time (`InputConstants.getKey("key.keyboard.k").getValue()`); in the gametest use the constants (compiled against each version). `TestInput.setCursorPos` takes WINDOW PIXELS = GUI units * `Window.getGuiScale()`.
- A slider moves by 1/(width-8) of its range per arrow key press: a keyboard test needs many presses.
- `StringWidget` has no alignment on 26.x and cuts a too-long text with an ellipsis (no wrapping): size the box to the text and centre it, keep lines short.
- **Binary check for the one-jar rule**: a source build per version recompiles against the new jar and cannot show a missing method. `docs/check_binary_compat.py <mod.jar> <minecraft-merged.jar>...` lists every game member the jar references that the other version's jar lacks (0 missing on 26.1, 26.1.2, 26.2, 26.3 for the 26.1.2 build; its positive control is `Minecraft.setScreen`, which 26.2/26.3 removed). It cannot see changed CONSTANTS or behaviour: the gametests cover those.
- Never rely on `Minecraft.screen` / `Minecraft.setScreen` (gone in 26.2/26.3): open screens with `setScreenAndShow`, keep your own 'open' flag and clear it in `removed()`, not only `onClose()`.
- Stale client state: `ClientSettings.last` is cleared on disconnect, otherwise the next world briefly shows the previous world's settings.
