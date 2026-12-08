package io.github.dedon.crazyshifts;

import io.github.dedon.crazyshifts.mixin.BlockBehaviourAccessor;
import io.github.dedon.crazyshifts.mixin.BlockStateBaseAccessor;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Handles random shifts of block properties. Every block TYPE (not placed instance) gets its own shifted
 * values, for everybody, until {@code /crazy reset}. All applying code is in this class so step B (client sync)
 * can call it from the client too. In single player the integrated server and client share the same static
 * Block objects, so changing them on the server side is enough there.
 *
 * <p>Properties (5 per block): {@code destroy_time}, {@code explosion_resistance}, {@code friction},
 * {@code speed_factor}, {@code jump_factor}. Parameter id format: {@code "block/<namespace:path>#<prop>"}.
 */
public final class BlockShifts {
	private static final Logger LOGGER = LoggerFactory.getLogger("CrazyShifts/Blocks");
	private static final String PREFIX = "block/";

	/** Captured original defaults: block id -> property -> default value. Survives world changes in the same JVM. */
	private static final Map<String, Map<String, Float>> DEFAULTS = new HashMap<>();

	/** Current shifted values: parameter id (e.g. "block/minecraft:stone#destroy_time") -> value. */
	private static final Map<String, Float> SHIFTED = new HashMap<>();

	/** Whether defaults have been captured in the current JVM session. */
	private static boolean captured = false;

	/** Random for sampling in 'all' pool. */
	private static final Random SAMPLING_RANDOM = new Random();

	private BlockShifts() {
	}

	// --- Defaults capture ------------------------------------------------------------

	/** Captures the original value of every property of every block, once per JVM session. */
	public static void captureDefaults() {
		if (captured) {
			return;
		}
		for (Block block : BuiltInRegistries.BLOCK) {
			if (block.defaultBlockState().isAir()) {
				continue; // skip air
			}
			Map<String, Float> map = new HashMap<>(5);
			float destroyTime = block.defaultDestroyTime();
			if (destroyTime >= 0) { // negative = unbreakable (bedrock)
				map.put("destroy_time", destroyTime);
			}
			map.put("explosion_resistance", ((BlockBehaviourAccessor) block).getExplosionResistance());
			float friction = ((BlockBehaviourAccessor) block).getFriction();
			if (Float.isFinite(friction) && friction > 0) {
				map.put("friction", friction);
			}
			float speedFactor = ((BlockBehaviourAccessor) block).getSpeedFactor();
			if (Float.isFinite(speedFactor) && speedFactor > 0) {
				map.put("speed_factor", speedFactor);
			}
			float jumpFactor = ((BlockBehaviourAccessor) block).getJumpFactor();
			if (Float.isFinite(jumpFactor) && jumpFactor > 0) {
				map.put("jump_factor", jumpFactor);
			}
			if (!map.isEmpty()) {
				DEFAULTS.put(BuiltInRegistries.BLOCK.getKey(block).toString(), map);
			}
		}
		captured = true;
		LOGGER.info("Crazy Shifts: captured defaults for {} block types", DEFAULTS.size());
	}

	/** Returns the captured default for a block property, or null if not captured/skipped. */
	static Float getDefault(String blockId, String prop) {
		Map<String, Float> m = DEFAULTS.get(blockId);
		return m == null ? null : m.get(prop);
	}

	/** Returns all captured defaults (for reset). */
	static Map<String, Map<String, Float>> getAllDefaults() {
		return DEFAULTS;
	}

	// --- ShiftPlanner parameters -----------------------------------------------------

	/** Builds the list of block parameters for the ShiftPlanner from captured defaults. */
	public static List<ShiftPlanner.Param> params() {
		List<ShiftPlanner.Param> out = new ArrayList<>();
		for (Map.Entry<String, Map<String, Float>> e : DEFAULTS.entrySet()) {
			String blockId = e.getKey();
			for (Map.Entry<String, Float> p : e.getValue().entrySet()) {
				String prop = p.getKey();
				float def = p.getValue();
				String id = PREFIX + blockId + "#" + prop;
				double[] win = Safety.window(new ShiftPlanner.Param(id, def, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY));
				out.add(new ShiftPlanner.Param(id, def, win[0], win[1], ShiftPlanner.Kind.DECIMAL));
			}
		}
		return out;
	}

	// --- Applying shifts -------------------------------------------------------------

	/**
	 * Applies a shifted value to a block property.
	 * Must be called on the server thread.
	 *
	 * @param id    parameter id, format "block/<namespace:path>#<prop>"
	 * @param value the new value
	 */
	public static void apply(String id, double value) {
		if (!id.startsWith(PREFIX)) {
			return;
		}
		int hash = id.indexOf('#');
		if (hash <= PREFIX.length()) {
			return;
		}
		String blockId = id.substring(PREFIX.length(), hash);
		String prop = id.substring(hash + 1);
		Identifier key = Identifier.tryParse(blockId);
		if (key == null) {
			return;
		}
		Holder<Block> holder = BuiltInRegistries.BLOCK.get(key).orElse(null);
		if (holder == null) {
			return; // unknown block in this version, skip silently
		}
		Block block = holder.value();
		if (block.defaultBlockState().isAir()) {
			return;
		}
		float f = (float) value;
		switch (prop) {
			case "destroy_time" -> {
				for (BlockState state : block.getStateDefinition().getPossibleStates()) {
					((BlockStateBaseAccessor) state).setDestroySpeed(f);
				}
			}
			case "explosion_resistance" -> ((BlockBehaviourAccessor) block).setExplosionResistance(f);
			case "friction" -> ((BlockBehaviourAccessor) block).setFriction(f);
			case "speed_factor" -> ((BlockBehaviourAccessor) block).setSpeedFactor(f);
			case "jump_factor" -> ((BlockBehaviourAccessor) block).setJumpFactor(f);
			default -> {
				return;
			}
		}
		SHIFTED.put(id, f);
	}

	/**
	 * Applies a complete snapshot of block shifts from the server.
	 * Called on the client thread. Captures defaults first (idempotent), then restores any previously shifted
	 * properties not in the snapshot to their defaults, and applies all values in the snapshot.
	 * Unknown or malformed ids are ignored; NaN/infinite values are ignored.
	 *
	 * @param snapshot map of parameter id -> value (e.g., "block/minecraft:stone#friction" -> 0.6f)
	 */
	public static void applySnapshot(Map<String, Float> snapshot) {
		captureDefaults();
		if (snapshot == null) {
			snapshot = Map.of();
		}
		// Restore defaults for any currently shifted property not in the snapshot
		for (String shiftedId : new ArrayList<>(SHIFTED.keySet())) {
			if (!snapshot.containsKey(shiftedId)) {
				restoreDefault(shiftedId);
			}
		}
		// Apply all values from the snapshot
		for (Map.Entry<String, Float> entry : snapshot.entrySet()) {
			String id = entry.getKey();
			Float value = entry.getValue();
			if (value == null || !Float.isFinite(value)) {
				continue; // ignore NaN/infinite
			}
			applyClamped(id, value);
		}
	}

	/** Restores a single shifted property to its captured default. */
	private static void restoreDefault(String id) {
		if (!id.startsWith(PREFIX)) {
			return;
		}
		int hash = id.indexOf('#');
		if (hash <= PREFIX.length()) {
			return;
		}
		String blockId = id.substring(PREFIX.length(), hash);
		String prop = id.substring(hash + 1);
		Float def = getDefault(blockId, prop);
		if (def == null) {
			SHIFTED.remove(id);
			return;
		}
		apply(id, def);
		SHIFTED.remove(id); // apply() puts it back, but we want it out of SHIFTED since it's at default
	}

	/** Applies a value with safety clamping (same window as server). */
	private static void applyClamped(String id, float value) {
		if (!id.startsWith(PREFIX)) {
			return;
		}
		int hash = id.indexOf('#');
		if (hash <= PREFIX.length()) {
			return;
		}
		String blockId = id.substring(PREFIX.length(), hash);
		String prop = id.substring(hash + 1);
		Identifier key = Identifier.tryParse(blockId);
		if (key == null) {
			return;
		}
		Holder<Block> holder = BuiltInRegistries.BLOCK.get(key).orElse(null);
		if (holder == null) {
			return;
		}
		Block block = holder.value();
		if (block.defaultBlockState().isAir()) {
			return;
		}
		// Get safety window for this property
		double[] win = safetyWindowForProperty(prop);
		float clamped = (float) Math.max(win[0], Math.min(win[1], value));
		switch (prop) {
			case "destroy_time" -> {
				for (BlockState state : block.getStateDefinition().getPossibleStates()) {
					((BlockStateBaseAccessor) state).setDestroySpeed(clamped);
				}
			}
			case "explosion_resistance" -> ((BlockBehaviourAccessor) block).setExplosionResistance(clamped);
			case "friction" -> ((BlockBehaviourAccessor) block).setFriction(clamped);
			case "speed_factor" -> ((BlockBehaviourAccessor) block).setSpeedFactor(clamped);
			case "jump_factor" -> ((BlockBehaviourAccessor) block).setJumpFactor(clamped);
			default -> {
				return;
			}
		}
		SHIFTED.put(id, clamped);
	}

	/** Returns the safety window {min, max} for a block property by name. */
	private static double[] safetyWindowForProperty(String prop) {
		return switch (prop) {
			case "destroy_time" -> new double[] { 0.05, 200.0 };
			case "explosion_resistance" -> new double[] { 0.0, 10000.0 };
			case "friction" -> new double[] { 0.1, 1.05 };
			case "speed_factor" -> new double[] { 0.1, 3.0 };
			case "jump_factor" -> new double[] { 0.0, 3.0 };
			default -> new double[] { -1e4, 1e4 };
		};
	}

	/** Restores all captured defaults for every shifted block property. */
	public static void resetAll() {
		for (Map.Entry<String, Map<String, Float>> e : DEFAULTS.entrySet()) {
			String blockId = e.getKey();
		Identifier key = Identifier.tryParse(blockId);
		if (key == null) {
			continue;
		}
		Holder<Block> holder = BuiltInRegistries.BLOCK.get(key).orElse(null);
		if (holder == null) {
			continue;
		}
			Block block = holder.value();
			if (block.defaultBlockState().isAir()) {
				continue;
			}
			for (Map.Entry<String, Float> p : e.getValue().entrySet()) {
				String prop = p.getKey();
				float def = p.getValue();
				switch (prop) {
					case "destroy_time" -> {
						for (BlockState state : block.getStateDefinition().getPossibleStates()) {
							((BlockStateBaseAccessor) state).setDestroySpeed(def);
						}
					}
					case "explosion_resistance" -> ((BlockBehaviourAccessor) block).setExplosionResistance(def);
					case "friction" -> ((BlockBehaviourAccessor) block).setFriction(def);
					case "speed_factor" -> ((BlockBehaviourAccessor) block).setSpeedFactor(def);
					case "jump_factor" -> ((BlockBehaviourAccessor) block).setJumpFactor(def);
				}
			}
		}
		SHIFTED.clear();
	}

	/** Re-applies all currently stored shifted values (called on world load). */
	public static void reapplyAll() {
		for (Map.Entry<String, Float> e : SHIFTED.entrySet()) {
			apply(e.getKey(), e.getValue());
		}
	}

	/** Returns the current shifted value for a parameter, or null if not shifted. */
	public static Float getShifted(String id) {
		return SHIFTED.get(id);
	}

	/** Returns all currently shifted block parameters. */
	public static Map<String, Float> getAllShifted() {
		return Map.copyOf(SHIFTED);
	}

	// --- Text ------------------------------------------------------------------------

	/** Pretty name for chat: "block stone destroy time". */
	public static String pretty(String id) {
		if (!id.startsWith(PREFIX)) {
			return id;
		}
		int hash = id.indexOf('#');
		if (hash <= PREFIX.length()) {
			return id;
		}
		String blockId = id.substring(PREFIX.length(), hash);
		String prop = id.substring(hash + 1);
		String path = blockId.contains(":") ? blockId.substring(blockId.indexOf(':') + 1) : blockId;
		String propText = switch (prop) {
			case "destroy_time" -> "destroy time";
			case "explosion_resistance" -> "explosion resistance";
			case "speed_factor" -> "speed factor";
			default -> prop.replace('_', ' ');
		};
		return "block " + path.replace('_', ' ') + " " + propText;
	}
}
