package io.github.dedon.crazyshifts;

/**
 * Safe windows: how far a parameter may go. The mod is allowed to be crazy, but not to crash the game or soft-lock
 * the world in a way a command cannot undo. A window is the game's own range intersected with a hand-picked
 * "playable" limit for the few parameters where the game range is huge or unusable.
 */
public final class Safety {
	/** The widest multiplier (up or down) applied to a parameter's default at madness 1.0. */
	public static final double MAX_FACTOR = 10.0;

	private Safety() {
	}

	/**
	 * Parameters that need a tighter window than the game's own range, by id suffix (the part after the namespace).
	 * Values are {min, max}. Everything not listed uses the game's range (clamped to +-1e4 so no value is absurd).
	 */
	private static final java.util.Map<String, double[]> LIMITS = java.util.Map.ofEntries(
			// Health below 1 kills instantly and never recovers: keep at least a half heart.
			java.util.Map.entry("max_health", new double[] { 1.0, 50.0 }),
			// Size: 0.0625..16 is the game's range, but past 0.1..8 the camera and collisions break down.
			java.util.Map.entry("scale", new double[] { 0.1, 8.0 }),
			java.util.Map.entry("gravity", new double[] { 0.005, 0.5 }),
			// Floors that keep the player able to act, so a shift never soft-locks the world: jump (0.2 clears a slab),
			// walk, step up a slab (step height 0.3) and reach the block / mob in front of them (2 blocks).
			java.util.Map.entry("jump_strength", new double[] { 0.2, 3.0 }),
			java.util.Map.entry("movement_speed", new double[] { 0.03, 2.0 }),
			java.util.Map.entry("step_height", new double[] { 0.3, 10.0 }),
			java.util.Map.entry("block_interaction_range", new double[] { 2.0, 64.0 }),
			java.util.Map.entry("entity_interaction_range", new double[] { 2.0, 64.0 }),
			java.util.Map.entry("camera_distance", new double[] { 0.0, 32.0 }),
			// Time: ticks per second (20 = normal). Below 2 the world crawls, above 60 a weak PC cannot keep up.
			java.util.Map.entry("world/tick_rate", new double[] { 2.0, 60.0 }),
			// Weather: 0 = clear, 1 = rain, 2 = thunderstorm.
			java.util.Map.entry("world/weather", new double[] { 0.0, 2.0 }),
			// Integer game rules (found by the id after the namespace).
			java.util.Map.entry("max_entity_cramming", new double[] { 0.0, 100.0 }),
			java.util.Map.entry("max_minecart_speed", new double[] { 1.0, 50.0 }),
			java.util.Map.entry("max_snow_accumulation_height", new double[] { 1.0, 8.0 }),
			java.util.Map.entry("fire_spread_radius_around_player", new double[] { 0.0, 256.0 }),
			java.util.Map.entry("players_sleeping_percentage", new double[] { 0.0, 100.0 }),
			java.util.Map.entry("players_nether_portal_default_delay", new double[] { 0.0, 400.0 }),
			java.util.Map.entry("players_nether_portal_creative_delay", new double[] { 0.0, 400.0 }),
			java.util.Map.entry("random_tick_speed", new double[] { 0.0, 200.0 }),
			java.util.Map.entry("respawn_radius", new double[] { 0.0, 64.0 }),
			// Parameters that default to 0 and have a +-1024 game range: crazy, but not absurd.
			java.util.Map.entry("luck", new double[] { -50.0, 50.0 }),
			java.util.Map.entry("armor", new double[] { 0.0, 30.0 }),
			java.util.Map.entry("armor_toughness", new double[] { 0.0, 40.0 }),
			java.util.Map.entry("max_absorption", new double[] { 0.0, 60.0 }),
			java.util.Map.entry("mining_efficiency", new double[] { 0.0, 100.0 }),
			java.util.Map.entry("submerged_mining_speed", new double[] { 0.0, 20.0 }),
			java.util.Map.entry("block_break_speed", new double[] { 0.0, 100.0 }),
			// Damage dealt (players and, by factor, mobs): at most x10 of the default (a zombie hits for 3, so up to 30).
			java.util.Map.entry("attack_damage", new double[] { 0.25, 10.0 }),
			java.util.Map.entry("attack_knockback", new double[] { 0.0, 10.0 }),
			java.util.Map.entry("safe_fall_distance", new double[] { 0.0, 200.0 }),
			java.util.Map.entry("waypoint_transmit_range", new double[] { 0.0, 1000.0 }),
			java.util.Map.entry("waypoint_receive_range", new double[] { 0.0, 1000.0 }),
			java.util.Map.entry("follow_range", new double[] { 0.0, 256.0 }),
			java.util.Map.entry("flying_speed", new double[] { 0.0, 2.0 }),
			java.util.Map.entry("sneaking_speed", new double[] { 0.0, 1.0 }),
			java.util.Map.entry("name_tag_distance", new double[] { 0.0, 256.0 }),
			java.util.Map.entry("below_name_distance", new double[] { 0.0, 256.0 }),
		// Block properties (key is the property name after '#')
			java.util.Map.entry("destroy_time", new double[] { 0.05, 200.0 }),
			java.util.Map.entry("explosion_resistance", new double[] { 0.0, 10000.0 }),
			java.util.Map.entry("friction", new double[] { 0.1, 1.05 }),
			java.util.Map.entry("speed_factor", new double[] { 0.1, 3.0 }),
			java.util.Map.entry("jump_factor", new double[] { 0.0, 3.0 }));

	/** {min, max} window for a parameter. */
	public static double[] window(ShiftPlanner.Param p) {
		String key;
		if (p.id().startsWith("block/")) {
			int hash = p.id().indexOf('#');
			key = hash > 0 ? p.id().substring(hash + 1) : p.id();
		} else if (p.id().contains(":")) {
			key = p.id().substring(p.id().indexOf(':') + 1);
		} else {
			key = p.id();
		}
		double[] own = LIMITS.get(key);
		double lo = Math.max(p.min(), -1e4), hi = Math.min(p.max(), 1e4);
		if (own != null) {
			lo = Math.max(lo, own[0]);
			hi = Math.min(hi, own[1]);
		}
		if (lo > hi) { // tight game range wins over our limit
			lo = Math.max(p.min(), -1e4);
			hi = Math.min(p.max(), 1e4);
		}
		return new double[] { lo, hi };
	}
}
