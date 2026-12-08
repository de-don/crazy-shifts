package io.github.dedon.crazyshifts;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Crazy Shifts: global random shifts of the game's numeric parameters.
 *
 * <p>It shifts three groups of parameters: the <b>attributes</b> of every player (max health, speed, size, jump,
 * gravity, reach...), the <b>game rules</b> (on/off and whole-number rules) and the <b>time</b> (tick rate). The
 * lists are read from the game's registries at run time, never from hard-coded constants, so the same jar picks up
 * what a newer Minecraft adds (26.2 and 26.3 add five attributes).
 *
 * <p>Everything runs on the logical server, so it works the same in single player (the built-in server) and on a
 * dedicated server; clients do not need the mod. Parameter ids: plain {@code minecraft:max_health} for an
 * attribute, {@code rule/minecraft:fall_damage} for a game rule, {@code world/tick_rate} for the time.
 *
 * <p>Shifts accumulate and are never rolled back automatically; the same parameter can be shifted again. The state
 * is kept in {@code crazyshifts.json} in the world folder and re-applied to every player who joins, so a
 * parameter keeps its value after a restart and for players who were offline.
 */
public class CrazyShifts implements ModInitializer {
	public static final String MOD_ID = "crazyshifts";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	static final String FILE_NAME = "crazyshifts.json";

	private final ShiftPlanner planner = new ShiftPlanner(new Random());
	private ShiftState state = new ShiftState();
	private Path stateFile;

	// Run settings (not persisted: a series is started by an admin each time).
	private boolean running;
	private int intervalTicks = 20 * 30;
	private int perShift = 1;
	private double madness = 1.0;
	private String pool = "all"; // all | attributes | rules | time
	private int ticksToNext;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				CrazyCommand.register(dispatcher, this));

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			availableRules = server.getGameRules().availableRules().collect(java.util.stream.Collectors.toSet());
			stateFile = server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
			state = ShiftState.load(stateFile);
			running = false;
			applyWorld(server);
			LOGGER.info("Crazy Shifts: {} saved shift(s) loaded", state.values().size());
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> save());

		// A joining player gets the accumulated values (they may have been offline for several shifts).
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> applyTo(handler.player));

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (!running || server.getPlayerList().getPlayers().isEmpty()) {
				return;
			}
			if (--ticksToNext <= 0) {
				ticksToNext = intervalTicks;
				shiftNow(server);
			}
		});
	}

	// --- Parameters (read from the live registry) -------------------------------------------------------

	/** Every attribute the game currently has, as plain parameters. */
	static List<ShiftPlanner.Param> params() {
		List<ShiftPlanner.Param> out = attributeParams();
		out.addAll(ruleParams());
		out.add(new ShiftPlanner.Param(TICK_RATE, 20.0, 1.0, 10000.0));
		return out;
	}

	static final String TICK_RATE = "world/tick_rate";
	static final String RULE_PREFIX = "rule/";
	/** Game rules that only manage commands or chat output: shifting them is pointless or hides the shifts. */
	private static final java.util.Set<String> SKIPPED_RULES = java.util.Set.of("log_admin_commands",
			"command_block_output", "send_command_feedback", "max_command_forks", "max_command_sequence_length",
			"max_block_modifications");

	/** Game rules usable in this world: some belong to an experiment that is not enabled (null = not known yet). */
	private static volatile java.util.Set<GameRule<?>> availableRules;

	/** Boolean and whole-number game rules, from the live registry. */
	static List<ShiftPlanner.Param> ruleParams() {
		List<ShiftPlanner.Param> out = new ArrayList<>();
		for (GameRule<?> rule : BuiltInRegistries.GAME_RULE) {
			Identifier key = BuiltInRegistries.GAME_RULE.getKey(rule);
			java.util.Set<GameRule<?>> usable = availableRules;
			if (key == null || SKIPPED_RULES.contains(key.getPath()) || (usable != null && !usable.contains(rule))) {
				continue;
			}
			Object def = rule.defaultValue();
			if (def instanceof Boolean b) {
				out.add(new ShiftPlanner.Param(RULE_PREFIX + key, b ? 1 : 0, 0, 1, ShiftPlanner.Kind.FLAG));
			} else if (def instanceof Integer i) {
				out.add(new ShiftPlanner.Param(RULE_PREFIX + key, i, 0, Math.max(10, i * 10L),
						ShiftPlanner.Kind.INTEGER));
			}
		}
		return out;
	}

	static GameRule<?> rule(String id) {
		Identifier key = id.startsWith(RULE_PREFIX) ? Identifier.tryParse(id.substring(RULE_PREFIX.length())) : null;
		return key == null ? null : BuiltInRegistries.GAME_RULE.get(key).map(h -> (GameRule<?>) h.value()).orElse(null);
	}

	static List<ShiftPlanner.Param> attributeParams() {
		List<ShiftPlanner.Param> out = new ArrayList<>();
		for (Attribute a : BuiltInRegistries.ATTRIBUTE) {
			Identifier id = BuiltInRegistries.ATTRIBUTE.getKey(a);
			if (id == null) {
				continue;
			}
			double min = Double.NEGATIVE_INFINITY, max = Double.POSITIVE_INFINITY;
			if (a instanceof RangedAttribute ranged) {
				min = ranged.getMinValue();
				max = ranged.getMaxValue();
			}
			out.add(new ShiftPlanner.Param(id.toString(), a.getDefaultValue(), min, max));
		}
		return out;
	}

	static Holder<Attribute> holder(String id) {
		Identifier key = Identifier.tryParse(id);
		if (key == null) {
			return null;
		}
		return BuiltInRegistries.ATTRIBUTE.get(key).map(h -> (Holder<Attribute>) h).orElse(null);
	}

	// --- Applying -------------------------------------------------------------------------------------

	/** Sets every stored value on one player. */
	void applyTo(ServerPlayer player) {
		state.values().forEach((id, value) -> applyOne(player, id, value));
	}

	private static void applyOne(ServerPlayer player, String id, double value) {
		Holder<Attribute> h = holder(id);
		if (h == null) {
			return; // an attribute of a newer game version, or a damaged entry: skip it
		}
		AttributeInstance inst = player.getAttribute(h);
		if (inst != null) {
			inst.setBaseValue(value);
			// Max health: keep current health inside the new maximum so the player does not sit above it.
			if (id.endsWith(":max_health") && player.getHealth() > value) {
				player.setHealth((float) value);
			}
		}
	}

	/** One shift now: plans changes, stores them, applies them to every online player and tells everyone. */
	int shiftNow(MinecraftServer server) {
		List<ShiftPlanner.Shift> shifts = planner.plan(poolParams(), id -> state.get(id, defaultOf(id)), perShift,
				madness);
		for (ShiftPlanner.Shift s : shifts) {
			state.set(s.id(), s.newValue());
			applyEverywhere(server, s.id(), s.newValue());
			server.getPlayerList().broadcastSystemMessage(Component.literal("Crazy Shifts: " + pretty(s.id()) + "  "
					+ fmt(s.id(), s.oldValue()) + " -> " + fmt(s.id(), s.newValue())), false);
		}
		save();
		return shifts.size();
	}

	/** The parameters the current pool allows. */
	private List<ShiftPlanner.Param> poolParams() {
		return params().stream().filter(p -> inPool(pool, p.id())).toList();
	}

	static boolean inPool(String pool, String id) {
		return switch (pool) {
			case "attributes" -> !id.contains("/");
			case "rules" -> id.startsWith(RULE_PREFIX);
			case "time" -> id.equals(TICK_RATE);
			default -> true;
		};
	}

	static double defaultOf(String id) {
		if (id.equals(TICK_RATE)) {
			return 20.0;
		}
		GameRule<?> r = rule(id);
		if (r != null) {
			return r.defaultValue() instanceof Boolean b ? (b ? 1.0 : 0.0) : ((Number) r.defaultValue()).doubleValue();
		}
		Holder<Attribute> h = holder(id);
		return h == null ? 0.0 : h.value().getDefaultValue();
	}

	/** Applies one value: to every online player for an attribute, to the server for a game rule or the time. */
	private static void applyEverywhere(MinecraftServer server, String id, double value) {
		if (id.equals(TICK_RATE) || id.startsWith(RULE_PREFIX)) {
			applyWorldOne(server, id, value);
		} else {
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				applyOne(p, id, value);
			}
		}
	}

	/** Re-applies every stored game rule and the tick rate (the tick rate is not kept by the game across restarts). */
	void applyWorld(MinecraftServer server) {
		state.values().forEach((id, value) -> {
			if (id.equals(TICK_RATE) || id.startsWith(RULE_PREFIX)) {
				applyWorldOne(server, id, value);
			}
		});
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static void applyWorldOne(MinecraftServer server, String id, double value) {
		if (id.equals(TICK_RATE)) {
			server.tickRateManager().setTickRate((float) value);
			return;
		}
		GameRule rule = rule(id);
		if (rule == null) {
			return; // a rule of another game version, or a damaged entry
		}
		Object v = rule.defaultValue() instanceof Boolean ? (Object) (value >= 0.5) : (Object) (int) Math.round(value);
		try {
			server.getGameRules().set(rule, v, server);
		} catch (RuntimeException e) {
			LOGGER.debug("Crazy Shifts: rule {} is not available in this world: {}", id, e.toString());
		}
	}

	/** Resets every shifted attribute to its default, on every online player, and clears the stored state. */
	int resetAll(MinecraftServer server) {
		int n = state.values().size();
		for (String id : new ArrayList<>(state.values().keySet())) {
			applyEverywhere(server, id, defaultOf(id));
		}
		state.clear();
		save();
		return n;
	}

	// --- Run control (used by the command) -------------------------------------------------------------

	void start(int intervalSeconds, int count, double madnessFactor) {
		this.intervalTicks = Math.max(1, intervalSeconds) * 20;
		this.perShift = Math.max(1, count);
		this.madness = madnessFactor;
		this.ticksToNext = intervalTicks;
		this.running = true;
	}

	void setPool(String pool) {
		this.pool = pool;
	}

	String pool() {
		return pool;
	}

	void stop() {
		running = false;
	}

	boolean isRunning() {
		return running;
	}

	int intervalSeconds() {
		return intervalTicks / 20;
	}

	int perShift() {
		return perShift;
	}

	double madness() {
		return madness;
	}

	ShiftState state() {
		return state;
	}

	private void save() {
		if (stateFile == null) {
			return;
		}
		try {
			state.save(stateFile);
		} catch (IOException e) {
			LOGGER.warn("Crazy Shifts: could not save {}: {}", stateFile, e.toString());
		}
	}

	// --- Text -----------------------------------------------------------------------------------------

	static String pretty(String id) {
		if (id.equals(TICK_RATE)) {
			return "tick rate (time speed)";
		}
		String s = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
		return (id.startsWith(RULE_PREFIX) ? "gamerule " : "") + s.replace('_', ' ');
	}

	/** A value for chat: on/off for boolean game rules, a plain number otherwise. */
	static String fmt(String id, double v) {
		GameRule<?> r = rule(id);
		if (r != null && r.defaultValue() instanceof Boolean) {
			return v >= 0.5 ? "on" : "off";
		}
		return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
	}
}
