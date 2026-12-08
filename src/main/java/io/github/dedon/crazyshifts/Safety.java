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
			java.util.Map.entry("max_health", new double[] { 1.0, 200.0 }),
			// Size: 0.0625..16 is the game's range, but past 0.1..8 the camera and collisions break down.
			java.util.Map.entry("scale", new double[] { 0.1, 8.0 }),
			java.util.Map.entry("gravity", new double[] { 0.005, 0.5 }),
			java.util.Map.entry("jump_strength", new double[] { 0.0, 3.0 }),
			java.util.Map.entry("movement_speed", new double[] { 0.01, 1.0 }),
			java.util.Map.entry("step_height", new double[] { 0.0, 10.0 }),
			java.util.Map.entry("block_interaction_range", new double[] { 0.5, 64.0 }),
			java.util.Map.entry("entity_interaction_range", new double[] { 0.5, 64.0 }),
			java.util.Map.entry("camera_distance", new double[] { 0.0, 32.0 }));

	/** {min, max} window for a parameter. */
	public static double[] window(ShiftPlanner.Param p) {
		String key = p.id().contains(":") ? p.id().substring(p.id().indexOf(':') + 1) : p.id();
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
