package io.github.dedon.crazyshifts;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

import java.util.Map;

/**
 * {@code /crazy} (admin, permission level 2):
 * <ul>
 *     <li>{@code /crazy start <interval_seconds> <count> [madness]} — shift on a timer; {@code count} parameters
 *     per shift; madness 1.0 = x0.1..x10, 0.5 = milder, 2.0 = wilder (always inside the safe limits).</li>
 *     <li>{@code /crazy stop} — stop the timer (changes already made stay).</li>
 *     <li>{@code /crazy once [count]} — one shift right now.</li>
 *     <li>{@code /crazy pool <all|attributes|rules|time|blocks>} — what may be shifted: player attributes, game rules,
 *     the tick rate (time speed), block properties, or everything (default).</li>
 *     <li>{@code /crazy mobs <on|off>} — whether attribute shifts also apply to mobs (default on).</li>
 *     <li>{@code /crazy status} — run state and every shifted parameter.</li>
 *     <li>{@code /crazy reset} — emergency: all parameters back to the defaults.</li>
 *     <li>{@code /crazy set interval <seconds>} — set the timer interval (1..86400).</li>
 *     <li>{@code /crazy set count <n>} — set parameters per shift (1..50).</li>
 *     <li>{@code /crazy set madness <x>} — set the madness factor (0.1..3.0).</li>
 *     <li>{@code /crazy settings} — prints every setting and whether the timer runs.</li>
 * </ul>
 */
public final class CrazyCommand {
    private CrazyCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CrazyShifts mod) {
        dispatcher.register(Commands.literal("crazy")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("start")
                        .then(Commands.argument("interval", IntegerArgumentType.integer(1, 86400))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 50))
                                        .executes(ctx -> start(ctx, mod, 1.0))
                                        .then(Commands.argument("madness", DoubleArgumentType.doubleArg(0.1, 3.0))
                                                .executes(ctx -> start(ctx, mod,
                                                        DoubleArgumentType.getDouble(ctx, "madness")))))))
                .then(Commands.literal("stop").executes(ctx -> stop(ctx, mod)))
                .then(Commands.literal("once")
                        .executes(ctx -> once(ctx, mod, 1))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 50))
                                .executes(ctx -> once(ctx, mod, IntegerArgumentType.getInteger(ctx, "count")))))
                .then(Commands.literal("pool")
                        .then(Commands.literal("all").executes(ctx -> pool(ctx, mod, "all")))
                        .then(Commands.literal("attributes").executes(ctx -> pool(ctx, mod, "attributes")))
                        .then(Commands.literal("rules").executes(ctx -> pool(ctx, mod, "rules")))
                        .then(Commands.literal("time").executes(ctx -> pool(ctx, mod, "time")))
                        .then(Commands.literal("blocks").executes(ctx -> pool(ctx, mod, "blocks"))))
                .then(Commands.literal("mobs")
                        .then(Commands.literal("on").executes(ctx -> mobs(ctx, mod, true)))
                        .then(Commands.literal("off").executes(ctx -> mobs(ctx, mod, false))))
                .then(Commands.literal("status").executes(ctx -> status(ctx, mod)))
                .then(Commands.literal("reset").executes(ctx -> reset(ctx, mod)))
                .then(Commands.literal("set")
                        .then(Commands.literal("interval")
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 86400))
                                        .executes(ctx -> setInterval(ctx, mod))))
                        .then(Commands.literal("count")
                                .then(Commands.argument("n", IntegerArgumentType.integer(1, 50))
                                        .executes(ctx -> setCount(ctx, mod))))
                        .then(Commands.literal("madness")
                                .then(Commands.argument("x", DoubleArgumentType.doubleArg(0.1, 3.0))
                                        .executes(ctx -> setMadness(ctx, mod)))))
                .then(Commands.literal("settings").executes(ctx -> settings(ctx, mod))));
    }

    private static int start(CommandContext<CommandSourceStack> ctx, CrazyShifts mod, double madness) {
        int interval = IntegerArgumentType.getInteger(ctx, "interval");
        int count = IntegerArgumentType.getInteger(ctx, "count");
        mod.start(interval, count, madness);
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts started: every " + interval + " s, "
                + count + " parameter(s) at a time, madness " + madness), true);
        return 1;
    }

    private static int stop(CommandContext<CommandSourceStack> ctx, CrazyShifts mod) {
        mod.stop();
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts stopped (the changes stay)."), true);
        return 1;
    }

    private static int once(CommandContext<CommandSourceStack> ctx, CrazyShifts mod, int count) {
        int before = mod.perShift();
        mod.start(1, count, mod.madness());
        mod.stop();
        int n = mod.shiftNow(ctx.getSource().getServer());
        mod.start(Math.max(1, mod.intervalSeconds()), before, mod.madness());
        mod.stop();
        return n;
    }

    private static int pool(CommandContext<CommandSourceStack> ctx, CrazyShifts mod, String pool) {
        mod.setPool(pool);
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts pool: " + pool), true);
        return 1;
    }

    private static int mobs(CommandContext<CommandSourceStack> ctx, CrazyShifts mod, boolean on) {
        mod.setMobs(on, ctx.getSource().getServer());
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts: attribute shifts "
                + (on ? "apply to mobs too" : "apply to players only")), true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx, CrazyShifts mod) {
        CommandSourceStack s = ctx.getSource();
        s.sendSuccess(() -> Component.literal("Crazy Shifts: " + (mod.isRunning()
                ? "running, every " + mod.intervalSeconds() + " s, " + mod.perShift() + " at a time, madness "
                + mod.madness()
                : "stopped") + "; pool: " + mod.pool() + "; mobs: "
                + (mod.mobs() ? "on" : "off") + "; "
                + mod.state().values().size() + " parameter(s) shifted"), false);
        for (Map.Entry<String, Double> e : mod.state().values().entrySet()) {
            s.sendSuccess(() -> Component.literal("  " + CrazyShifts.pretty(e.getKey()) + ": "
                    + CrazyShifts.fmt(e.getKey(), CrazyShifts.defaultOf(e.getKey())) + " -> "
                    + CrazyShifts.fmt(e.getKey(), e.getValue())),
                    false);
        }
        return mod.state().values().size();
    }

    private static int reset(CommandContext<CommandSourceStack> ctx, CrazyShifts mod) {
        mod.stop();
        int n = mod.resetAll(ctx.getSource().getServer());
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts reset: " + n
                + " parameter(s) back to the defaults."), true);
        return n;
    }

    private static int setInterval(CommandContext<CommandSourceStack> ctx, CrazyShifts mod) {
        int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
        Settings s = mod.settings();
        s.intervalSeconds(seconds);
        s.save();
        if (mod.isRunning()) {
            mod.start(seconds, mod.perShift(), mod.madness());
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts interval: " + seconds + " s"), true);
        return 1;
    }

    private static int setCount(CommandContext<CommandSourceStack> ctx, CrazyShifts mod) {
        int count = IntegerArgumentType.getInteger(ctx, "n");
        Settings s = mod.settings();
        s.perShift(count);
        s.save();
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts count per shift: " + count), true);
        return 1;
    }

    private static int setMadness(CommandContext<CommandSourceStack> ctx, CrazyShifts mod) {
        double madness = DoubleArgumentType.getDouble(ctx, "x");
        Settings s = mod.settings();
        s.madness(madness);
        s.save();
        ctx.getSource().sendSuccess(() -> Component.literal("Crazy Shifts madness: " + madness), true);
        return 1;
    }

    private static int settings(CommandContext<CommandSourceStack> ctx, CrazyShifts mod) {
        Settings s = mod.settings();
        CommandSourceStack source = ctx.getSource();
        source.sendSuccess(() -> Component.literal("Crazy Shifts settings:"), false);
        source.sendSuccess(() -> Component.literal("  interval: " + s.intervalSeconds() + " s"), false);
        source.sendSuccess(() -> Component.literal("  count per shift: " + s.perShift()), false);
        source.sendSuccess(() -> Component.literal("  madness: " + s.madness()), false);
        source.sendSuccess(() -> Component.literal("  pool: " + s.pool()), false);
        source.sendSuccess(() -> Component.literal("  mobs: " + (s.mobs() ? "on" : "off")), false);
        source.sendSuccess(() -> Component.literal("  running: " + (s.running() ? "yes" : "no")), false);
        source.sendSuccess(() -> Component.literal("  shifted parameters: " + s.shiftedCount()), false);
        return 1;
    }
}
