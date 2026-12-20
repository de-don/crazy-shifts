# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.3.1] - 2026-12-20

### Changed
- Playability floors: a shift can no longer take the player below a jump strength of 0.2, a movement speed of 0.03, a step height of 0.3 or a block and entity reach of 2 blocks. Before, the player could get stuck in a pit (no jump, no step), unable to mine or hit anything, or nearly unable to move. A stored value below a floor is raised when it is applied (old saves).

## [0.3.0] - 2026-12-17

### Changed
- Drops are never shifted: `mob_drops`, `block_drops`, `entity_drops` (no drops means no blaze rods or ender pearls). Five more rules can still be shifted, but only for 3 shifts, then they are set back to the default and the chat says so: `spawn_mobs`, `spawn_monsters`, `spawner_blocks_work`, `limited_crafting`, `allow_entering_nether_using_portals`. Values left by an older version are set back to the default on world start.
- Limits: max health 1..50 (was 200), armor 0..30, attack damage 0.25..10 (at most x10 of the default, mobs get the same factor).
- A stored attribute value is kept inside the safe window when it is applied (old or hand-edited save files).

### Fixed
- The default of an attribute is now what a fresh player really has (movement speed 0.1, not the registry's 0.7), so shifts, the chat log and the mob factors are relative to the real start value.
- A shift that lands back on the default value removes the entry (no more "x -> x" lines in `/crazy status`).

## [0.2.0] - 2026-12-09

### Added
- **Settings persistence**: New `Settings` class with validation, JSON serialization, and atomic file persistence to `<world>/crazyshifts_settings.json` (separate from `crazyshifts.json`).
- **Admin settings screen backend**: Serverbound payloads `SettingsRequestPayload`, `SettingsUpdatePayload`, `ActionPayload` and clientbound `SettingsPayload`.
- **Admin settings screen (client)**: `SettingsScreen` with interval slider (1..3600 s in stepped values), changes-per-shift slider (1..50), madness slider (0.1x..3.0x), pool cycle button (all/attributes/rules/time/blocks), mobs toggle, Start/Stop, Shift once, Reset everything (with confirmation), and Close. Key binding `K` (default, unbound in vanilla) registered via Fabric's `KeyMappingHelper`, category "Crazy Shifts".
- **Network synchronization**: Settings are synced to all online admins when changed via commands or network payloads.
- **New commands**:
  - `/crazy set interval <seconds>` — set timer interval (1..86400)
  - `/crazy set count <n>` — set parameters per shift (1..50)
  - `/crazy set madness <x>` — set madness factor (0.1..3.0)
  - `/crazy settings` — print all settings and timer state
- **Permission enforcement**: Every serverbound payload re-checks operator level 2 (gamemaster) on the server using `Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack())`.
- **Rate limiting**: Server ignores more than 20 serverbound payloads per second per player.
- **Client receiver**: `CrazyShiftsClient` now receives `SettingsPayload` and stores it in `ClientSettings.last` for the settings screen.
- **Unit tests**: Comprehensive tests for `Settings` class (clamping, validation, JSON round-trip, lenient parsing, file persistence); `ClientSettings` helpers (interval/madness mapping, formatting, round-trip); language files (en_us.json and ru_ru.json have identical keys, all used keys present).
- **Game tests**: Tests for new commands, payload handlers (admin vs non-admin), actions (start/stop/once/reset), rate limiting, and permissions.

### Changed
- **Refactored `CrazyShifts`**: All run settings (interval, count, madness, pool, mobs, running, shiftedCount) now go through a single `Settings` instance instead of loose fields. Behavior is identical.
- **`/crazy start`**: Now also stores the provided values in `Settings` so they persist.
- **`/crazy pool` and `/crazy mobs`**: Now persist their values to `crazyshifts_settings.json`.

### Fixed
- Settings file is now written atomically (temp file + move) like the shifts file.
- Settings loaded on `SERVER_STARTED`, saved on every change and on `SERVER_STOPPING`.
- Settings file: numbers are written with a dot in every language (`%.3f` used the system locale: a Russian or German game wrote `1,500` and lost the value on load).
- Settings screen, found by a real client test: sliders now send their value on mouse release (and at once for keyboard changes); all widgets fit a 854x480 window; the pool button shows a short name; centred status lines; the not-an-operator view shows two readable lines and a Close button; the 'screen open' flag is cleared whenever the screen is replaced; the previous world's settings are no longer shown in the next world.
- The default key `K` works on Minecraft 26.3 (key codes were renumbered; the code is now resolved by key name at run time).

### Tested
- Client gametest (`./gradlew runClientGameTest`): real game window, real mouse drags and key presses, screenshots in `docs/screenshots`; passes on 26.1.2, 26.2 and 26.3.
- Binary check of the one jar against 26.1, 26.1.2, 26.2, 26.3: 0 missing members (`docs/check_binary_compat.py`).

## [0.1.0] - 2026-12-08

### Added
- Initial release: global random shifts of player attributes, game rules, tick rate, weather, and block properties.
- Commands: `/crazy start`, `/crazy stop`, `/crazy once`, `/crazy pool`, `/crazy mobs`, `/crazy status`, `/crazy reset`.
- Block property shifts with Mixin accessors (destroy time, explosion resistance, friction, speed factor, jump factor).
- Mob attribute shifts via permanent modifiers, reconciled on entity load.
- Client sync for block property shifts via `BlockShiftsPayload`.
- Persistent state in `<world>/crazyshifts.json`.
- Safe limits for all parameter types.
- Game tests for all major functionality.
