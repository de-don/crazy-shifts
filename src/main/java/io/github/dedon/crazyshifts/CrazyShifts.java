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
 * <p>Version 0.1 shifts the <b>attributes</b> of every player (max health, speed, size, jump, gravity, reach...).
 * The list of shiftable attributes is read from the game's attribute registry at run time, never from hard-coded
 * constants, so the same jar picks up the attributes a newer Minecraft adds (26.2 and 26.3 add five).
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
	private int ticksToNext;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
				CrazyCommand.register(dispatcher, this));

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			stateFile = server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
			state = ShiftState.load(stateFile);
			running = false;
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
		List<ShiftPlanner.Shift> shifts = planner.plan(params(), id -> state.get(id, defaultOf(id)), perShift, madness);
		for (ShiftPlanner.Shift s : shifts) {
			state.set(s.id(), s.newValue());
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				applyOne(p, s.id(), s.newValue());
			}
			server.getPlayerList().broadcastSystemMessage(Component.literal(
					"Crazy Shifts: " + pretty(s.id()) + "  " + fmt(s.oldValue()) + " -> " + fmt(s.newValue())), false);
		}
		save();
		return shifts.size();
	}

	static double defaultOf(String id) {
		Holder<Attribute> h = holder(id);
		return h == null ? 0.0 : h.value().getDefaultValue();
	}

	/** Resets every shifted attribute to its default, on every online player, and clears the stored state. */
	int resetAll(MinecraftServer server) {
		int n = state.values().size();
		for (String id : new ArrayList<>(state.values().keySet())) {
			double def = defaultOf(id);
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				applyOne(p, id, def);
			}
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
		String s = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
		return s.replace('_', ' ');
	}

	static String fmt(double v) {
		return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
	}
}
