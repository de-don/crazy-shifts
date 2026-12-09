package io.github.dedon.crazyshifts.client;

import java.util.Arrays;
import java.util.List;

/**
 * Holds the last settings payload received from the server.
 * Plain Java, no client-only imports, so it can be used from common code for testing.
 */
public final class ClientSettings {
    public static SettingsPayload last = null;

    private ClientSettings() {
    }

    /** Settings payload record for client-side storage (matches server's SettingsPayload). */
    public record SettingsPayload(int intervalSeconds, int perShift, double madness, String pool, boolean mobs,
                                  boolean running, int shiftedCount, boolean allowed) {
    }

    // --- Helper methods for SettingsScreen (pure Java, unit-testable) ---

    public static final int[] INTERVAL_STEPS = {1, 2, 5, 10, 15, 30, 45, 60, 90, 120, 180, 300, 600, 900, 1800, 3600};
    public static final double[] MADNESS_STEPS;

    static {
        MADNESS_STEPS = new double[30];
        for (int i = 0; i < 30; i++) {
            MADNESS_STEPS[i] = 0.1 + i * 0.1;
        }
    }

    /** Converts interval seconds to the nearest slider step index. */
    public static int intervalSecondsToIndex(int seconds) {
        int bestIdx = 0;
        int bestDiff = Integer.MAX_VALUE;
        for (int i = 0; i < INTERVAL_STEPS.length; i++) {
            int diff = Math.abs(INTERVAL_STEPS[i] - seconds);
            if (diff < bestDiff) {
                bestDiff = diff;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    /** Converts slider step index to interval seconds. */
    public static int indexToIntervalSeconds(int index) {
        index = Math.max(0, Math.min(INTERVAL_STEPS.length - 1, index));
        return INTERVAL_STEPS[index];
    }

    /** Converts madness value to the nearest slider step index. */
    public static int madnessToIndex(double madness) {
        int bestIdx = 0;
        double bestDiff = Double.MAX_VALUE;
        for (int i = 0; i < MADNESS_STEPS.length; i++) {
            double diff = Math.abs(MADNESS_STEPS[i] - madness);
            if (diff < bestDiff) {
                bestDiff = diff;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    /** Converts slider step index to madness value. */
    public static double indexToMadness(int index) {
        index = Math.max(0, Math.min(MADNESS_STEPS.length - 1, index));
        return MADNESS_STEPS[index];
    }

    /** Formats interval seconds as a human-readable string (e.g., "30 s", "5 min", "1 hour"). */
    public static String formatInterval(int seconds) {
        if (seconds >= 60 && seconds % 60 == 0) {
            int minutes = seconds / 60;
            if (minutes >= 60 && minutes % 60 == 0) {
                int hours = minutes / 60;
                return hours + (hours == 1 ? " hour" : " hours");
            }
            return minutes + (minutes == 1 ? " minute" : " minutes");
        }
        return seconds + (seconds == 1 ? " second" : " seconds");
    }

    /** Returns the list of valid pool values. */
    public static List<String> poolValues() {
        return List.of("all", "attributes", "rules", "time", "blocks");
    }

    /** Returns the translation key for a pool explanation. */
    public static String poolExplanationKey(String pool) {
        return switch (pool) {
            case "attributes" -> "crazyshifts.screen.pool.attributes";
            case "rules" -> "crazyshifts.screen.pool.rules";
            case "time" -> "crazyshifts.screen.pool.time";
            case "blocks" -> "crazyshifts.screen.pool.blocks";
            default -> "crazyshifts.screen.pool.all";
        };
    }
}
