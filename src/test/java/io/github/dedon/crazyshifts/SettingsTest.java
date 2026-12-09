package io.github.dedon.crazyshifts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {

    @Test
    void defaults() {
        Settings s = new Settings();
        assertEquals(30, s.intervalSeconds());
        assertEquals(1, s.perShift());
        assertEquals(1.0, s.madness(), 0.001);
        assertEquals("all", s.pool());
        assertTrue(s.mobs());
        assertFalse(s.running());
        assertEquals(0, s.shiftedCount());
    }

    @Test
    void intervalSecondsClamping() {
        Settings s = new Settings();
        s.intervalSeconds(0);
        assertEquals(1, s.intervalSeconds());
        s.intervalSeconds(86401);
        assertEquals(86400, s.intervalSeconds());
        s.intervalSeconds(120);
        assertEquals(120, s.intervalSeconds());
    }

    @Test
    void perShiftClamping() {
        Settings s = new Settings();
        s.perShift(0);
        assertEquals(1, s.perShift());
        s.perShift(51);
        assertEquals(50, s.perShift());
        s.perShift(25);
        assertEquals(25, s.perShift());
    }

    @Test
    void madnessClamping() {
        Settings s = new Settings();
        s.madness(0.0);
        assertEquals(0.1, s.madness(), 0.001);
        s.madness(3.5);
        assertEquals(3.0, s.madness(), 0.001);
        s.madness(1.5);
        assertEquals(1.5, s.madness(), 0.001);
    }

    @Test
    void poolValidation() {
        Settings s = new Settings();
        s.pool("attributes");
        assertEquals("attributes", s.pool());
        s.pool("rules");
        assertEquals("rules", s.pool());
        s.pool("time");
        assertEquals("time", s.pool());
        s.pool("blocks");
        assertEquals("blocks", s.pool());
        s.pool("all");
        assertEquals("all", s.pool());
        // Invalid pool should be ignored
        s.pool("invalid");
        assertEquals("all", s.pool());
        s.pool(null);
        assertEquals("all", s.pool());
    }

    @Test
    void mobsSetter() {
        Settings s = new Settings();
        s.mobs(false);
        assertFalse(s.mobs());
        s.mobs(true);
        assertTrue(s.mobs());
    }

    @Test
    void jsonRoundTrip() {
        Settings s = new Settings();
        s.intervalSeconds(60).perShift(5).madness(2.0).pool("blocks").mobs(false);
        String json = s.toJson();
        Settings s2 = Settings.fromJson(json);
        assertEquals(60, s2.intervalSeconds());
        assertEquals(5, s2.perShift());
        assertEquals(2.0, s2.madness(), 0.001);
        assertEquals("blocks", s2.pool());
        assertFalse(s2.mobs());
    }

    @Test
    void jsonLenientParse() {
        // Missing keys -> defaults
        Settings s = Settings.fromJson("{}");
        assertEquals(30, s.intervalSeconds());
        assertEquals(1, s.perShift());
        assertEquals(1.0, s.madness(), 0.001);
        assertEquals("all", s.pool());
        assertTrue(s.mobs());
    }

    @Test
    void jsonBadValuesIgnored() {
        // Non-numeric intervalSeconds -> default
        Settings s = Settings.fromJson("{\"intervalSeconds\":\"oops\"}");
        assertEquals(30, s.intervalSeconds());
        // Out of range -> clamped
        s = Settings.fromJson("{\"intervalSeconds\":999999}");
        assertEquals(86400, s.intervalSeconds());
        // Bad madness -> default
        s = Settings.fromJson("{\"madness\":\"high\"}");
        assertEquals(1.0, s.madness(), 0.001);
        // Bad pool -> default
        s = Settings.fromJson("{\"pool\":\"weird\"}");
        assertEquals("all", s.pool());
        // Bad mobs -> default
        s = Settings.fromJson("{\"mobs\":\"maybe\"}");
        assertTrue(s.mobs());
    }

    @Test
    void jsonUnknownKeysIgnored() {
        Settings s = Settings.fromJson("{\"intervalSeconds\":45,\"unknownKey\":123,\"perShift\":3}");
        assertEquals(45, s.intervalSeconds());
        assertEquals(3, s.perShift());
    }

    @Test
    void filePersistence(@TempDir Path tempDir) throws IOException {
        Path worldRoot = tempDir.resolve("world");
        Files.createDirectories(worldRoot);

        Settings s = new Settings();
        s.intervalSeconds(45).perShift(10).madness(1.5).pool("rules").mobs(false);
        s.setSettingsFile(worldRoot.resolve(Settings.fileName()));
        s.save();

        // Verify file exists and has correct content
        Path file = worldRoot.resolve(Settings.fileName());
        assertTrue(Files.exists(file));
        String content = Files.readString(file);
        assertTrue(content.contains("\"intervalSeconds\":45"));
        assertTrue(content.contains("\"perShift\":10"));
        assertTrue(content.contains("\"madness\":1.500"));
        assertTrue(content.contains("\"pool\":\"rules\""));
        assertTrue(content.contains("\"mobs\":false"));

        // Load and verify
        Settings loaded = Settings.load(file);
        assertEquals(45, loaded.intervalSeconds());
        assertEquals(10, loaded.perShift());
        assertEquals(1.5, loaded.madness(), 0.001);
        assertEquals("rules", loaded.pool());
        assertFalse(loaded.mobs());
    }

    @Test
    void fileLoadMissingFileReturnsDefaults(@TempDir Path tempDir) {
        Path worldRoot = tempDir.resolve("empty_world");
        Path file = worldRoot.resolve(Settings.fileName());
        Settings loaded = Settings.load(file);
        assertEquals(30, loaded.intervalSeconds());
        assertEquals(1, loaded.perShift());
        assertEquals(1.0, loaded.madness(), 0.001);
        assertEquals("all", loaded.pool());
        assertTrue(loaded.mobs());
    }

    @Test
    void fileLoadCorruptedFileReturnsDefaults(@TempDir Path tempDir) throws IOException {
        Path worldRoot = tempDir.resolve("corrupt_world");
        Files.createDirectories(worldRoot);
        Path file = worldRoot.resolve(Settings.fileName());
        Files.writeString(file, "{ not valid json }");

        Settings loaded = Settings.load(file);
        assertEquals(30, loaded.intervalSeconds());
        assertEquals(1, loaded.perShift());
        assertEquals(1.0, loaded.madness(), 0.001);
        assertEquals("all", loaded.pool());
        assertTrue(loaded.mobs());
    }

    @Test
    void atomicWriteUsesTempFile(@TempDir Path tempDir) throws IOException {
        Path worldRoot = tempDir.resolve("atomic_world");
        Files.createDirectories(worldRoot);

        Settings s = new Settings();
        s.intervalSeconds(100);
        s.setSettingsFile(worldRoot.resolve(Settings.fileName()));
        s.save();

        // No .tmp file should remain
        assertFalse(Files.exists(worldRoot.resolve(Settings.fileName() + ".tmp")));
    }

    @Test
    void shiftedCountClamping() {
        Settings s = new Settings();
        s.shiftedCount(-5);
        assertEquals(0, s.shiftedCount());
        s.shiftedCount(100);
        assertEquals(100, s.shiftedCount());
    }

    @Test
    void runningSetter() {
        Settings s = new Settings();
        assertFalse(s.running());
        s.running(true);
        assertTrue(s.running());
        s.running(false);
        assertFalse(s.running());
    }

	@org.junit.jupiter.api.Test
	void jsonUsesADotEvenInACommaLocale() {
		java.util.Locale old = java.util.Locale.getDefault();
		try {
			java.util.Locale.setDefault(java.util.Locale.GERMANY); // decimal comma: "1,500" would break the file
			Settings s = new Settings().madness(1.5);
			org.junit.jupiter.api.Assertions.assertTrue(s.toJson().contains("\"madness\":1.500"), s.toJson());
			org.junit.jupiter.api.Assertions.assertEquals(1.5, Settings.fromJson(s.toJson()).madness(), 1e-9);
		} finally {
			java.util.Locale.setDefault(old);
		}
	}
}
