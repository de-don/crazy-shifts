package io.github.dedon.crazyshifts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Admin settings for Crazy Shifts. Plain Java, no Minecraft types, unit-testable.
 * Persisted in {@code <world>/crazyshifts_settings.json} (separate from {@code crazyshifts.json}).
 */
public final class Settings {
    private static final String FILE_NAME = "crazyshifts_settings.json";

    private static final int MIN_INTERVAL = 1;
    private static final int MAX_INTERVAL = 86400;
    private static final int DEFAULT_INTERVAL = 30;

    private static final int MIN_PER_SHIFT = 1;
    private static final int MAX_PER_SHIFT = 50;
    private static final int DEFAULT_PER_SHIFT = 1;

    private static final double MIN_MADNESS = 0.1;
    private static final double MAX_MADNESS = 3.0;
    private static final double DEFAULT_MADNESS = 1.0;

    private static final java.util.Set<String> VALID_POOLS = java.util.Set.of("all", "attributes", "rules", "time", "blocks");
    private static final String DEFAULT_POOL = "all";

    private static final boolean DEFAULT_MOBS = true;

    private int intervalSeconds = DEFAULT_INTERVAL;
    private int perShift = DEFAULT_PER_SHIFT;
    private double madness = DEFAULT_MADNESS;
    private String pool = DEFAULT_POOL;
    private boolean mobs = DEFAULT_MOBS;

    private boolean running = false;
    private int shiftedCount = 0;

    private transient Path settingsFile;

    public Settings() {
    }

    public int intervalSeconds() {
        return intervalSeconds;
    }

    public Settings intervalSeconds(int value) {
        this.intervalSeconds = clamp(value, MIN_INTERVAL, MAX_INTERVAL);
        return this;
    }

    public int perShift() {
        return perShift;
    }

    public Settings perShift(int value) {
        this.perShift = clamp(value, MIN_PER_SHIFT, MAX_PER_SHIFT);
        return this;
    }

    public double madness() {
        return madness;
    }

    public Settings madness(double value) {
        this.madness = clamp(value, MIN_MADNESS, MAX_MADNESS);
        return this;
    }

    public String pool() {
        return pool;
    }

    public Settings pool(String value) {
        if (value != null && VALID_POOLS.contains(value)) {
            this.pool = value;
        }
        return this;
    }

    public boolean mobs() {
        return mobs;
    }

    public Settings mobs(boolean value) {
        this.mobs = value;
        return this;
    }

    public boolean running() {
        return running;
    }

    public Settings running(boolean value) {
        this.running = value;
        return this;
    }

    public int shiftedCount() {
        return shiftedCount;
    }

    public Settings shiftedCount(int value) {
        this.shiftedCount = Math.max(0, value);
        return this;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public String toJson() {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"intervalSeconds\":").append(intervalSeconds).append(',');
        sb.append("\"perShift\":").append(perShift).append(',');
        sb.append("\"madness\":").append(String.format(java.util.Locale.ROOT, "%.3f", madness)).append(',');
        sb.append("\"pool\":\"").append(escape(pool)).append("\"").append(',');
        sb.append("\"mobs\":").append(mobs);
        sb.append('}');
        return sb.toString();
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public static Settings fromJson(String json) {
        Settings s = new Settings();
        if (json == null || json.isBlank()) {
            return s;
        }
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"([^\"]+)\"\\s*:\\s*([^,}]+)").matcher(json);
            while (m.find()) {
                String key = m.group(1);
                String val = m.group(2).trim();
                switch (key) {
                    case "intervalSeconds" -> {
                        try {
                            int v = Integer.parseInt(val);
                            s.intervalSeconds = clamp(v, MIN_INTERVAL, MAX_INTERVAL);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    case "perShift" -> {
                        try {
                            int v = Integer.parseInt(val);
                            s.perShift = clamp(v, MIN_PER_SHIFT, MAX_PER_SHIFT);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    case "madness" -> {
                        try {
                            double v = Double.parseDouble(val);
                            s.madness = clamp(v, MIN_MADNESS, MAX_MADNESS);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    case "pool" -> {
                        String v = val.replace("\"", "");
                        if (VALID_POOLS.contains(v)) {
                            s.pool = v;
                        }
                    }
                    case "mobs" -> {
                        if (val.equalsIgnoreCase("true") || val.equals("1")) {
                            s.mobs = true;
                        } else if (val.equalsIgnoreCase("false") || val.equals("0")) {
                            s.mobs = false;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return s;
    }

    public static Settings load(Path file) {
        try {
            if (Files.exists(file)) {
                String json = Files.readString(file, StandardCharsets.UTF_8);
                Settings s = fromJson(json);
                s.settingsFile = file;
                return s;
            }
        } catch (IOException ignored) {
        }
        Settings s = new Settings();
        s.settingsFile = file;
        return s;
    }

    public void save() {
        if (settingsFile == null) {
            return;
        }
        try {
            Path tmp = settingsFile.resolveSibling(settingsFile.getFileName() + ".tmp");
            Files.writeString(tmp, toJson(), StandardCharsets.UTF_8);
            Files.move(tmp, settingsFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            CrazyShifts.LOGGER.warn("Crazy Shifts: could not save settings to {}: {}", settingsFile, e.toString());
        }
    }

    void setSettingsFile(Path file) {
        this.settingsFile = file;
    }

    public static String fileName() {
        return FILE_NAME;
    }
}
