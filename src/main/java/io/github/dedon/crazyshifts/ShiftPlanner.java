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
	/** A numeric game parameter that can be shifted. */
	public record Param(String id, double defaultValue, double min, double max) {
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
			double next = newValue(p, madness);
			for (int tries = 0; tries < 8 && next == now; tries++) {
				next = newValue(p, madness); // a shift that changes nothing is a wasted shift
			}
			if (next != now) {
				out.add(new Shift(p.id(), now, next));
			}
		}
		return out;
	}

	/** New value for one parameter (always inside the safe window). */
	public double newValue(Param p, double madness) {
		double[] win = Safety.window(p);
		double base = p.defaultValue();
		if (base == 0.0) {
			// Parameters whose default is 0 (luck, armor, ...): pick a value inside the window directly.
			return round(win[0] + random.nextDouble() * (win[1] - win[0]));
		}
		double maxFactor = Safety.MAX_FACTOR;
		double exp = (random.nextDouble() * 2 - 1) * Math.log(maxFactor) * Math.max(0.0, madness);
		double v = base * Math.exp(exp);
		return round(Math.max(win[0], Math.min(win[1], v)));
	}

	/** Keeps stored numbers short and stable (no 1.0000000000000002). */
	static double round(double v) {
		return Math.rint(v * 1000.0) / 1000.0;
	}
}
