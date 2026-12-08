package io.github.dedon.crazyshifts;

import java.util.List;
import java.util.Random;

/**
 * Pure logic of one "shift": which parameter to change and to what value. No Minecraft types here, so it is
 * unit-tested without bootstrapping the game and behaves the same on every Minecraft version.
 *
 * <p>A parameter is described by its id, its default value and its allowed range (the game's own limits). The new
 * value is the default times a random factor, drawn log-uniformly so "x0.1" and "x10" are equally likely, scaled by
 * the "madness" setting, and finally clamped into a safe window inside the game's range (see {@link Safety}).
 */
public final class ShiftPlanner {
	/** How a parameter's value is shaped: free number, whole number (int game rule), on/off (boolean game rule). */
	public enum Kind {
		DECIMAL, INTEGER, FLAG
	}

	/** A game parameter that can be shifted. Flags are stored as 0.0 / 1.0. */
	public record Param(String id, double defaultValue, double min, double max, Kind kind) {
		public Param(String id, double defaultValue, double min, double max) {
			this(id, defaultValue, min, max, Kind.DECIMAL);
		}
	}

	/** One decided change. */
	public record Shift(String id, double oldValue, double newValue) {
	}

	private final Random random;

	public ShiftPlanner(Random random) {
		this.random = random;
	}

	/**
	 * Picks {@code count} distinct parameters (fewer if there are not that many) and a new value for each.
	 *
	 * @param params   every shiftable parameter
	 * @param current  current value of a parameter, by id (accumulated shifts), or its default when untouched
	 * @param madness  1.0 = the factor range is [1/maxFactor, maxFactor]; 0.5 halves the exponent, 2.0 doubles it
	 */
	public List<Shift> plan(List<Param> params, java.util.function.ToDoubleFunction<String> current, int count,
			double madness) {
		java.util.ArrayList<Param> pool = new java.util.ArrayList<>(params);
		java.util.Collections.shuffle(pool, random);
		java.util.ArrayList<Shift> out = new java.util.ArrayList<>();
		for (Param p : pool) {
			if (out.size() >= count) {
				break;
			}
			double now = current.applyAsDouble(p.id());
			if (p.kind() == Kind.FLAG && madness > 0.0) {
				out.add(new Shift(p.id(), now, now >= 0.5 ? 0.0 : 1.0)); // an on/off rule simply flips
				continue;
			}
			double next = newValueDifferent(p, madness, now);
			if (next != now) {
				out.add(new Shift(p.id(), now, next));
			}
		}
		return out;
	}

	/** New value for one parameter, guaranteed different from {@code current} when possible. */
	private double newValueDifferent(Param p, double madness, double current) {
		if (p.kind() == Kind.INTEGER) {
			double[] win = Safety.window(p);
			int lo = (int) Math.ceil(win[0]);
			int hi = (int) Math.floor(win[1]);
			if (hi - lo + 1 <= 10) { // small discrete range: pick uniformly from the other values
				java.util.ArrayList<Integer> choices = new java.util.ArrayList<>();
				for (int v = lo; v <= hi; v++) {
					if (v != Math.rint(current)) {
						choices.add(v);
					}
				}
				if (!choices.isEmpty()) {
					return shape(p, choices.get(random.nextInt(choices.size())));
				}
			}
		}
		// Fallback: random with retries (original behavior)
		double next = newValue(p, madness);
		for (int tries = 0; tries < 8 && next == current; tries++) {
			next = newValue(p, madness);
		}
		return next;
	}

	/** New value for one parameter (always inside the safe window). */
	public double newValue(Param p, double madness) {
		double[] win = Safety.window(p);
		double base = p.defaultValue();
		if (p.kind() == Kind.FLAG) {
			// On/off: madness 0 keeps the default, otherwise a coin flip (the planner retries until it differs).
			return madness <= 0.0 ? base : (random.nextBoolean() ? 1.0 : 0.0);
		}
		if (base == 0.0) {
			// Parameters whose default is 0 (luck, armor, ...): pick a value inside the window directly.
			return shape(p, win[0] + random.nextDouble() * (win[1] - win[0]));
		}
		double maxFactor = Safety.MAX_FACTOR;
		double exp = (random.nextDouble() * 2 - 1) * Math.log(maxFactor) * Math.max(0.0, madness);
		double v = base * Math.exp(exp);
		return shape(p, Math.max(win[0], Math.min(win[1], v)));
	}

	/** Whole numbers for int game rules, short decimals for the rest. */
	private static double shape(Param p, double v) {
		return p.kind() == Kind.INTEGER ? Math.rint(v) : round(v);
	}

	/** Keeps stored numbers short and stable (no 1.0000000000000002). */
	static double round(double v) {
		return Math.rint(v * 1000.0) / 1000.0;
	}
}
