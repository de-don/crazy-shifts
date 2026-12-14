package io.github.dedon.crazyshifts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The accumulated shifts of one world: parameter id -> its current value. Global (the same for all players), no
 * rollbacks: a new shift of the same parameter simply overwrites the value. Stored as a tiny JSON object in the
 * world folder so it survives restarts, and so no Minecraft save-data API is touched (that API moved between 26.x
 * versions; a plain file keeps one jar working everywhere).
 *
 * <p>Format: {@code {"minecraft:max_health":4.0,"minecraft:scale":2.5}}. Written atomically (temp file + move).
 */
public final class ShiftState {
	private final Map<String, Double> values = new LinkedHashMap<>();

	public Map<String, Double> values() {
		return java.util.Collections.unmodifiableMap(values);
	}

	public boolean isEmpty() {
		return values.isEmpty();
	}

	/** Current value of a parameter, or {@code def} if it was never shifted. */
	public double get(String id, double def) {
		Double v = values.get(id);
		return v == null ? def : v;
	}

	public void set(String id, double value) {
		values.put(id, value);
	}

	public void remove(String id) {
		values.remove(id);
	}

	public void clear() {
		values.clear();
	}

	public String toJson() {
		StringBuilder sb = new StringBuilder("{");
		boolean first = true;
		for (Map.Entry<String, Double> e : values.entrySet()) {
			if (!first) {
				sb.append(',');
			}
			first = false;
			sb.append('"').append(e.getKey().replace("\\", "\\\\").replace("\"", "\\\"")).append("\":").append(e.getValue());
		}
		return sb.append('}').toString();
	}

	/** Lenient parser for the format above; unknown junk is skipped rather than failing the world load. */
	public static ShiftState fromJson(String json) {
		ShiftState s = new ShiftState();
		if (json == null) {
			return s;
		}
		java.util.regex.Matcher m = java.util.regex.Pattern
				.compile("\"([^\"]+)\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?)").matcher(json);
		while (m.find()) {
			try {
				double v = Double.parseDouble(m.group(2));
				if (!Double.isNaN(v) && !Double.isInfinite(v)) {
					s.values.put(m.group(1), v);
				}
			} catch (NumberFormatException ignored) {
				// skip a damaged entry
			}
		}
		return s;
	}

	public static ShiftState load(Path file) {
		try {
			return Files.exists(file) ? fromJson(Files.readString(file, StandardCharsets.UTF_8)) : new ShiftState();
		} catch (IOException e) {
			return new ShiftState();
		}
	}

	public void save(Path file) throws IOException {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(tmp, toJson(), StandardCharsets.UTF_8);
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
