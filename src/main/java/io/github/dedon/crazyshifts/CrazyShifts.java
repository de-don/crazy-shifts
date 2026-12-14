package io.github.dedon.crazyshifts;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.entity.EntityTypeTest;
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
 * <p>It shifts four groups of parameters: the <b>attributes</b> of every player (max health, speed, size, jump,
 * gravity, reach...), the <b>game rules</b> (on/off and whole-number rules), the <b>time</b> (tick rate and
 * weather), and <b>block properties</b> (destroy time, explosion resistance, friction, speed factor, jump factor).
 * The lists are read from the game's registries at run time, never from hard-coded constants, so the same jar picks
 * up what a newer Minecraft adds (26.2 and 26.3 add five attributes).
 *
 * <p><b>Mobs</b> get the same attribute shifts, including mobs spawned later, so a "x0.2 size, x5 speed" world means
 * the zombies too. Players get the absolute value (their base is set); a mob has its own base (a cow has 10 health,
 * a zombie 20), so a mob gets a permanent modifier of the same <i>factor</i> (value / default), or the same added
 * amount for parameters whose default is 0. {@code /crazy mobs off} limits the shifts to players.
 *
 * <p>Everything runs on the logical server, so it works the same in single player (the built-in server) and on a
 * dedicated server; clients do not need the mod. Parameter ids: plain {@code minecraft:max_health} for an
 * attribute, {@code rule/minecraft:fall_damage} for a game rule, {@code world/tick_rate} for the time,
 * {@code block/minecraft:stone#destroy_time} for a block property.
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
    private Settings settings = new Settings();
    private MinecraftServer serverInstance;

    /** Static random for 'all' pool sampling (independent of the planner's random). */
    private static final Random SAMPLING_RANDOM = new Random();

    static final Identifier MOB_MODIFIER = Identifier.fromNamespaceAndPath(MOD_ID, "shift");
    static CrazyShifts instance;

    @Override
    public void onInitialize() {
        instance = this;
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
                CrazyCommand.register(dispatcher, this));

        // Register the block shifts payload for client sync (runs on both sides, but server sends, client receives)
        PayloadTypeRegistry.clientboundPlay().register(BlockShiftsPayload.TYPE, BlockShiftsPayload.STREAM_CODEC);

        // Register settings payloads
        PayloadTypeRegistry.serverboundPlay().register(SettingsRequestPayload.TYPE, SettingsRequestPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SettingsUpdatePayload.TYPE, SettingsUpdatePayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ActionPayload.TYPE, ActionPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SettingsPayload.TYPE, SettingsPayload.STREAM_CODEC);

        // Serverbound handlers
        ServerPlayNetworking.registerGlobalReceiver(SettingsRequestPayload.TYPE, this::handleSettingsRequest);
        ServerPlayNetworking.registerGlobalReceiver(SettingsUpdatePayload.TYPE, this::handleSettingsUpdate);
        ServerPlayNetworking.registerGlobalReceiver(ActionPayload.TYPE, this::handleAction);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            this.serverInstance = server;
            availableRules = server.getGameRules().availableRules().collect(java.util.stream.Collectors.toSet());
            stateFile = server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
            state = ShiftState.load(stateFile);
            temporaryAge.clear();
            for (String name : java.util.stream.Stream.concat(ALWAYS_ON_RULES.stream(), TEMPORARY_RULES.stream()).toList()) {
                String ruleId = RULE_PREFIX + "minecraft:" + name;
                if (state.values().containsKey(ruleId)) {
                    state.remove(ruleId);
                    applyEverywhere(server, ruleId, defaultOf(ruleId));
                    LOGGER.info("Crazy Shifts: game rule {} is set back to its default (always-on or temporary rule)", name);
                }
            }
            Path settingsFile = server.getWorldPath(LevelResource.ROOT).resolve(Settings.fileName());
            settings = Settings.load(settingsFile);
            running(false);
            BlockShifts.captureDefaults();
            applyWorld(server);
            LOGGER.info("Crazy Shifts: {} saved shift(s) loaded", state.values().size());
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            save();
            settings.save();
            BlockShifts.resetAll();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> BlockShifts.resetAll());

        // Every mob that enters a world (new spawn or loaded chunk) gets the current shifts, or has stale ones removed.
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof LivingEntity living && !(entity instanceof Player)) {
                applyToMob(living);
            }
        });

        // A joining player gets the accumulated values (they may have been offline for several shifts).
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            applyTo(handler.player);
            sendBlockShiftsSnapshot(handler.player);
            sendSettings(handler.player);
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!settings.running() || server.getPlayerList().getPlayers().isEmpty()) {
                return;
            }
            if (--ticksToNext <= 0) {
                ticksToNext = settings.intervalSeconds() * 20;
                shiftNow(server);
            }
        });
    }

    private int ticksToNext = 0;

    // --- Parameters (read from the live registry) -------------------------------------------------------

    /** Every attribute the game currently has, as plain parameters. */
    static List<ShiftPlanner.Param> params() {
        List<ShiftPlanner.Param> out = attributeParams();
        out.addAll(ruleParams());
        out.addAll(BlockShifts.params());
        out.add(new ShiftPlanner.Param(TICK_RATE, 20.0, 1.0, 10000.0));
        out.add(new ShiftPlanner.Param(WEATHER, 0.0, 0.0, 2.0, ShiftPlanner.Kind.INTEGER));
        return out;
    }

    static final String TICK_RATE = "world/tick_rate";
    static final String WEATHER = "world/weather";
    static final String RULE_PREFIX = "rule/";
    /** Game rules that only manage commands or chat output: shifting them is pointless or hides the shifts. */
    private static final java.util.Set<String> SKIPPED_RULES = java.util.Set.of("log_admin_commands",
            "command_block_output", "send_command_feedback", "max_command_forks", "max_command_sequence_length",
            "max_block_modifications");

    /** Game rules that are never shifted: drops must always fall, or the End (blaze rods, ender pearls) is out of reach. */
    static final java.util.Set<String> ALWAYS_ON_RULES = java.util.Set.of("mob_drops", "block_drops", "entity_drops");

    /**
     * Game rules that may be shifted, but a non-default value only lasts {@link #TEMPORARY_SHIFTS} shifts and is then set
     * back to the default (announced in chat): they can make the game hard for a while, never unbeatable.
     */
    static final java.util.Set<String> TEMPORARY_RULES = java.util.Set.of("spawn_mobs", "spawn_monsters",
            "spawner_blocks_work", "limited_crafting", "allow_entering_nether_using_portals");

    /** How many shifts a temporary rule keeps its changed value. */
    static final int TEMPORARY_SHIFTS = 3;

    /** Shifts since each temporary rule left its default (in memory: after a restart they are all back at the default). */
    private final java.util.Map<String, Integer> temporaryAge = new java.util.HashMap<>();

    /** Game rules usable in this world: some belong to an experiment that is not enabled (null = not known yet). */
    private static volatile java.util.Set<GameRule<?>> availableRules;

    /** Boolean and whole-number game rules, from the live registry. */
    static List<ShiftPlanner.Param> ruleParams() {
        List<ShiftPlanner.Param> out = new ArrayList<>();
        for (GameRule<?> rule : BuiltInRegistries.GAME_RULE) {
            Identifier key = BuiltInRegistries.GAME_RULE.getKey(rule);
            java.util.Set<GameRule<?>> usable = availableRules;
            if (key == null || SKIPPED_RULES.contains(key.getPath()) || ALWAYS_ON_RULES.contains(key.getPath()) || (usable != null && !usable.contains(rule))) {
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

    /**
     * What a fresh player has for an attribute (movement speed is 0.1 for a player, 0.7 in the registry), so factors,
     * the "default" in the log and the mob modifiers are relative to the value the player really starts with.
     */
    @SuppressWarnings("unchecked")
    static double baseDefault(Holder<Attribute> h) {
        try {
            // The player entity type is looked up by id: the EntityType.PLAYER constant is not in every 26.x version.
            Identifier playerId = Identifier.tryParse("minecraft:player");
            EntityType<? extends LivingEntity> player = playerId == null ? null
                    : (EntityType<? extends LivingEntity>) BuiltInRegistries.ENTITY_TYPE.get(playerId)
                            .map(ref -> (EntityType<?>) ref.value()).orElse(null);
            if (player != null) {
                var supplier = net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(player);
                if (supplier.hasAttribute(h)) {
                    return supplier.getBaseValue(h);
                }
            }
        } catch (RuntimeException e) {
            // no supplier: the registry default below
        }
        return h.value().getDefaultValue();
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
            Holder<Attribute> holder = holder(id.toString());
            out.add(new ShiftPlanner.Param(id.toString(), holder == null ? a.getDefaultValue() : baseDefault(holder), min, max));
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

    /** A stored attribute value kept inside the safe window (an old file may hold a value the limits no longer allow). */
    static double safeValue(String id, double value) {
        Holder<Attribute> h = holder(id);
        if (h == null) {
            return value;
        }
        double min = Double.NEGATIVE_INFINITY, max = Double.POSITIVE_INFINITY;
        if (h.value() instanceof RangedAttribute ranged) {
            min = ranged.getMinValue();
            max = ranged.getMaxValue();
        }
        double[] w = Safety.window(new ShiftPlanner.Param(id, baseDefault(h), min, max));
        return Math.max(w[0], Math.min(w[1], value));
    }

    private static void applyOne(ServerPlayer player, String id, double value) {
        Holder<Attribute> h = holder(id);
        if (h == null) {
            return; // an attribute of a newer game version, or a damaged entry: skip it
        }
        AttributeInstance inst = player.getAttribute(h);
        if (inst != null) {
            value = safeValue(id, value);
            inst.setBaseValue(value);
            // Max health: keep current health inside the new maximum so the player does not sit above it.
            if (id.endsWith(":max_health") && player.getHealth() > value) {
                player.setHealth((float) value);
            }
        }
    }

    /** One shift now: plans changes, stores them, applies them to every online player and tells everyone. */
    int shiftNow(MinecraftServer server) {
        restoreExpiredTemporaryRules(server);
        List<ShiftPlanner.Shift> shifts = planner.plan(poolParams(), id -> state.get(id, defaultOf(id)), settings.perShift(),
                settings.madness());
        boolean blockShifted = false;
        for (ShiftPlanner.Shift s : shifts) {
            if (Math.abs(s.newValue() - defaultOf(s.id())) < 1e-9) {
                state.remove(s.id());
            } else {
                state.set(s.id(), s.newValue());
            }
            applyEverywhere(server, s.id(), s.newValue());
            if (isTemporaryRule(s.id())) {
                if (state.values().containsKey(s.id())) {
                    temporaryAge.put(s.id(), 0);
                } else {
                    temporaryAge.remove(s.id());
                }
            }
            if (s.id().startsWith("block/")) {
                blockShifted = true;
            }
            server.getPlayerList().broadcastSystemMessage(Component.literal("Crazy Shifts: " + pretty(s.id()) + "  "
                    + fmt(s.id(), s.oldValue()) + " -> " + fmt(s.id(), s.newValue())), false);
        }
        save();
        settings.shiftedCount(settings.shiftedCount() + shifts.size());
        if (blockShifted) {
            sendBlockShiftsSnapshotToAll(server);
        }
        broadcastSettingsToAdmins(server);
        return shifts.size();
    }

    private static boolean isTemporaryRule(String id) {
        return id.startsWith(RULE_PREFIX) && TEMPORARY_RULES.contains(id.substring(id.indexOf(':') + 1));
    }

    /** Ages the temporary rules by one shift and puts those that reached the limit back to the default. */
    private void restoreExpiredTemporaryRules(MinecraftServer server) {
        for (var it = temporaryAge.entrySet().iterator(); it.hasNext();) {
            var e = it.next();
            int age = e.getValue() + 1;
            if (age < TEMPORARY_SHIFTS) {
                e.setValue(age);
                continue;
            }
            String id = e.getKey();
            double old = state.get(id, defaultOf(id));
            state.remove(id);
            double def = defaultOf(id);
            applyEverywhere(server, id, def);
            server.getPlayerList().broadcastSystemMessage(Component.literal("Crazy Shifts: " + pretty(id) + "  "
                    + fmt(id, old) + " -> " + fmt(id, def) + " (back to normal)"), false);
            it.remove();
        }
    }

    /** The parameters the current pool allows. */
    private List<ShiftPlanner.Param> poolParams() {
        if ("all".equals(settings.pool())) {
            return sampleAllPool(params());
        }
        return params().stream().filter(p -> inPool(settings.pool(), p.id())).toList();
    }

    /**
     * Samples parameters for the 'all' pool: all non-block params + at most 8 random block params.
     * This prevents ~5000 block parameters from drowning the ~100 other parameters.
     */
    private static List<ShiftPlanner.Param> sampleAllPool(List<ShiftPlanner.Param> all) {
        List<ShiftPlanner.Param> nonBlock = new ArrayList<>();
        List<ShiftPlanner.Param> block = new ArrayList<>();
        for (ShiftPlanner.Param p : all) {
            if (p.id().startsWith("block/")) {
                block.add(p);
            } else {
                nonBlock.add(p);
            }
        }
        java.util.Collections.shuffle(nonBlock, SAMPLING_RANDOM);
        java.util.Collections.shuffle(block, SAMPLING_RANDOM);
        List<ShiftPlanner.Param> result = new ArrayList<>(nonBlock);
        int maxBlock = Math.min(8, block.size());
        for (int i = 0; i < maxBlock; i++) {
            result.add(block.get(i));
        }
        java.util.Collections.shuffle(result, SAMPLING_RANDOM);
        return result;
    }

    static boolean inPool(String pool, String id) {
        return switch (pool) {
            case "attributes" -> !id.contains("/");
            case "rules" -> id.startsWith(RULE_PREFIX);
            case "time" -> id.equals(TICK_RATE) || id.equals(WEATHER);
            case "blocks" -> id.startsWith("block/");
            default -> true;
        };
    }

    static double defaultOf(String id) {
        if (id.equals(TICK_RATE)) {
            return 20.0;
        }
        if (id.equals(WEATHER)) {
            return 0.0;
        }
        if (id.startsWith("block/")) {
            int hash = id.indexOf('#');
            if (hash > 0) {
                String blockId = id.substring("block/".length(), hash);
                String prop = id.substring(hash + 1);
                Float def = BlockShifts.getDefault(blockId, prop);
                return def == null ? 0.0 : def;
            }
            return 0.0;
        }
        GameRule<?> r = rule(id);
        if (r != null) {
            return r.defaultValue() instanceof Boolean b ? (b ? 1.0 : 0.0) : ((Number) r.defaultValue()).doubleValue();
        }
        Holder<Attribute> h = holder(id);
        return h == null ? 0.0 : baseDefault(h);
    }

    /** Applies one value: to every online player for an attribute, to the server for a game rule, the time, the weather, or blocks. */
    private static void applyEverywhere(MinecraftServer server, String id, double value) {
        if (id.equals(TICK_RATE) || id.startsWith(RULE_PREFIX) || id.equals(WEATHER)) {
            applyWorldOne(server, id, value);
        } else if (id.startsWith("block/")) {
            BlockShifts.apply(id, value);
        } else {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                applyOne(p, id, value);
            }
            if (instance != null) {
                instance.applyToAllMobs(server);
            }
        }
    }

    /** Reconciles every loaded mob with the current state (used after a shift, a reset or {@code /crazy mobs}). */
    void applyToAllMobs(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (LivingEntity e : level.getEntities(EntityTypeTest.forClass(LivingEntity.class), x -> true)) {
                if (!(e instanceof Player)) {
                    applyToMob(e);
                }
            }
        }
    }

    /** Gives one mob its modifiers: the factor (or added amount) of every shifted attribute; removes the rest. */
    void applyToMob(LivingEntity mob) {
        float healthBefore = mob.getHealth(), maxBefore = mob.getMaxHealth();
        for (ShiftPlanner.Param p : attributeParams()) {
            Holder<Attribute> h = holder(p.id());
            AttributeInstance inst = h == null ? null : mob.getAttribute(h);
            if (inst == null) {
                continue;
            }
            if (!settings.mobs() || !state.values().containsKey(p.id())) {
                inst.removeModifier(MOB_MODIFIER);
                continue;
            }
            double value = safeValue(p.id(), state.get(p.id(), p.defaultValue()));
            AttributeModifier mod = p.defaultValue() == 0.0
                    ? new AttributeModifier(MOB_MODIFIER, value, AttributeModifier.Operation.ADD_VALUE)
                    : new AttributeModifier(MOB_MODIFIER, value / p.defaultValue() - 1.0,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            AttributeModifier old = inst.getModifier(MOB_MODIFIER);
            if (old == null || old.amount() != mod.amount()) {
                inst.addOrReplacePermanentModifier(mod);
            }
        }
        // Max health moved: keep the same share of health (a mob at full health stays at full health).
        float maxNow = mob.getMaxHealth();
        if (maxNow != maxBefore && maxBefore > 0) {
            mob.setHealth(Math.min(maxNow, healthBefore * maxNow / maxBefore));
        }
    }

    /** Re-applies every stored game rule, the tick rate and the weather (the tick rate and weather are not kept by the game across restarts). */
    void applyWorld(MinecraftServer server) {
        state.values().forEach((id, value) -> {
            if (id.equals(TICK_RATE) || id.startsWith(RULE_PREFIX) || id.equals(WEATHER)) {
                applyWorldOne(server, id, value);
            } else if (id.startsWith("block/")) {
                BlockShifts.apply(id, value); // saved block shifts come back after a restart (the file is the truth)
            }
        });
    }

    /** Sends the current block shifts snapshot to a specific player if they have the mod. */
    private static void sendBlockShiftsSnapshot(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, BlockShiftsPayload.TYPE)) {
            ServerPlayNetworking.send(player, new BlockShiftsPayload(BlockShifts.getAllShifted()));
        }
    }

    /** Sends the current block shifts snapshot to all online players who have the mod. */
    private static void sendBlockShiftsSnapshotToAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sendBlockShiftsSnapshot(player);
        }
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void applyWorldOne(MinecraftServer server, String id, double value) {
        if (id.equals(TICK_RATE)) {
            server.tickRateManager().setTickRate((float) value);
            return;
        }
        if (id.equals(WEATHER)) {
            int weather = (int) Math.round(value);
            boolean raining = weather >= 1;
            boolean thundering = weather == 2;
            server.setWeatherParameters(6000, 12000, raining, thundering);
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
        temporaryAge.clear();
        BlockShifts.resetAll();
        save();
        settings.shiftedCount(0);
        applyToAllMobs(server);
        sendBlockShiftsSnapshotToAll(server);
        broadcastSettingsToAdmins(server);
        return n;
    }

    // --- Run control (used by the command) -------------------------------------------------------------

    void start(int intervalSeconds, int count, double madnessFactor) {
        settings.intervalSeconds(intervalSeconds);
        settings.perShift(count);
        settings.madness(madnessFactor);
        this.ticksToNext = settings.intervalSeconds() * 20;
        running(true);
        settings.save();
    }

    void running(boolean value) {
        settings.running(value);
    }

    void setMobs(boolean on, MinecraftServer server) {
        settings.mobs(on);
        applyToAllMobs(server);
        settings.save();
        broadcastSettingsToAdmins(server);
    }

    boolean mobs() {
        return settings.mobs();
    }

    void setPool(String pool) {
        settings.pool(pool);
        settings.save();
    }

    String pool() {
        return settings.pool();
    }

    void stop() {
        running(false);
        broadcastSettingsToAdmins(instance.getServer());
    }

    boolean isRunning() {
        return settings.running();
    }

    int intervalSeconds() {
        return settings.intervalSeconds();
    }

    int perShift() {
        return settings.perShift();
    }

    double madness() {
        return settings.madness();
    }

    ShiftState state() {
        return state;
    }

    Settings settings() {
        return settings;
    }

    MinecraftServer getServer() {
        return serverInstance;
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

    // --- Network handlers ------------------------------------------------------------------------------

    private static final java.util.Map<java.util.UUID, Integer> payloadRateLimit = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, Long> payloadRateLimitWindow = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int MAX_PAYLOADS_PER_SECOND = 20;

    private boolean checkRateLimit(java.util.UUID playerId) {
        long now = System.currentTimeMillis();
        long windowStart = payloadRateLimitWindow.getOrDefault(playerId, now);
        int count = payloadRateLimit.getOrDefault(playerId, 0);

        if (now - windowStart >= 1000) {
            windowStart = now;
            count = 0;
        }

        if (count >= MAX_PAYLOADS_PER_SECOND) {
            return false;
        }

        payloadRateLimit.put(playerId, count + 1);
        payloadRateLimitWindow.put(playerId, windowStart);
        return true;
    }

    private boolean isAdmin(ServerPlayer player) {
        return net.minecraft.commands.Commands.hasPermission(net.minecraft.commands.Commands.LEVEL_GAMEMASTERS)
                .test(player.createCommandSourceStack());
    }

    private void sendSettings(ServerPlayer player) {
        boolean allowed = isAdmin(player);
        SettingsPayload payload = new SettingsPayload(
                settings.intervalSeconds(),
                settings.perShift(),
                settings.madness(),
                settings.pool(),
                settings.mobs(),
                settings.running(),
                settings.shiftedCount(),
                allowed
        );
        ServerPlayNetworking.send(player, payload);
    }

    private void broadcastSettingsToAdmins(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isAdmin(player)) {
                sendSettings(player);
            }
        }
    }

    private void handleSettingsRequest(SettingsRequestPayload payload, ServerPlayNetworking.Context context) {
        ServerPlayer player = context.player();
        if (!checkRateLimit(player.getUUID())) {
            return;
        }
        context.server().execute(() -> sendSettings(player));
    }

    private void handleSettingsUpdate(SettingsUpdatePayload payload, ServerPlayNetworking.Context context) {
        ServerPlayer player = context.player();
        if (!checkRateLimit(player.getUUID())) {
            return;
        }
        context.server().execute(() -> {
            boolean admin = isAdmin(player);
            handleSettingsUpdateCore(payload, admin, p -> ServerPlayNetworking.send(player, p));
            if (admin) {
                broadcastSettingsToAdmins(context.server());
            }
        });
    }

    private void handleAction(ActionPayload payload, ServerPlayNetworking.Context context) {
        ServerPlayer player = context.player();
        if (!checkRateLimit(player.getUUID())) {
            return;
        }
        context.server().execute(() -> {
            boolean admin = isAdmin(player);
            handleActionCore(payload, admin, p -> ServerPlayNetworking.send(player, p), context.server());
            if (admin) {
                broadcastSettingsToAdmins(context.server());
            }
        });
    }

    /** Testable core of settings update: applies changes if admin, replies via callback. */
    void handleSettingsUpdateCore(SettingsUpdatePayload payload, boolean isAdmin,
                                  java.util.function.Consumer<SettingsPayload> reply) {
        if (!isAdmin) {
            reply.accept(new SettingsPayload(
                    settings.intervalSeconds(), settings.perShift(), settings.madness(),
                    settings.pool(), settings.mobs(), settings.running(), settings.shiftedCount(), false));
            return;
        }
        settings.intervalSeconds(payload.intervalSeconds());
        settings.perShift(payload.perShift());
        settings.madness(payload.madness());
        settings.pool(payload.pool());
        settings.mobs(payload.mobs());
        settings.save();
        ticksToNext = settings.intervalSeconds() * 20;
        reply.accept(new SettingsPayload(
                settings.intervalSeconds(), settings.perShift(), settings.madness(),
                settings.pool(), settings.mobs(), settings.running(), settings.shiftedCount(), true));
    }

    /** Testable core of action: performs action if admin, replies via callback. */
    void handleActionCore(ActionPayload payload, boolean isAdmin,
                          java.util.function.Consumer<SettingsPayload> reply, MinecraftServer server) {
        if (!isAdmin) {
            reply.accept(new SettingsPayload(
                    settings.intervalSeconds(), settings.perShift(), settings.madness(),
                    settings.pool(), settings.mobs(), settings.running(), settings.shiftedCount(), false));
            return;
        }
        switch (payload.action()) {
            case "start" -> {
                if (!settings.running()) {
                    ticksToNext = settings.intervalSeconds() * 20;
                    running(true);
                }
            }
            case "stop" -> running(false);
            case "once" -> shiftNow(server);
            case "reset" -> {
                running(false);
                resetAll(server);
            }
        }
        reply.accept(new SettingsPayload(
                settings.intervalSeconds(), settings.perShift(), settings.madness(),
                settings.pool(), settings.mobs(), settings.running(), settings.shiftedCount(), true));
    }

    // --- Text -----------------------------------------------------------------------------------------

    static String pretty(String id) {
        if (id.equals(TICK_RATE)) {
            return "tick rate (time speed)";
        }
        if (id.equals(WEATHER)) {
            return "weather";
        }
        if (id.startsWith("block/")) {
            return BlockShifts.pretty(id);
        }
        String s = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        return (id.startsWith(RULE_PREFIX) ? "gamerule " : "") + s.replace('_', ' ');
    }

    /** A value for chat: on/off for boolean game rules, clear/rain/thunderstorm for weather, a plain number otherwise. */
    static String fmt(String id, double v) {
        if (id.equals(WEATHER)) {
            int w = (int) Math.round(v);
            return switch (w) {
                case 1 -> "rain";
                case 2 -> "thunderstorm";
                default -> "clear";
            };
        }
        GameRule<?> r = rule(id);
        if (r != null && r.defaultValue() instanceof Boolean) {
            return v >= 0.5 ? "on" : "off";
        }
        return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(Math.rint(v * 1000.0) / 1000.0);
    }
}
