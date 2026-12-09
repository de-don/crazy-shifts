package io.github.dedon.crazyshifts.client;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class LanguageFilesTest {

    private static final Pattern KEY_PATTERN = Pattern.compile("\"([^\"]+)\"\\s*:");

    @Test
    void languageFilesHaveSameKeys() throws Exception {
        Set<String> enKeys = extractKeys("assets/crazyshifts/lang/en_us.json");
        Set<String> ruKeys = extractKeys("assets/crazyshifts/lang/ru_ru.json");

        assertEquals(enKeys, ruKeys, "Language files must have exactly the same keys");
    }

    @Test
    void allUsedTranslationKeysExistInLanguageFiles() throws Exception {
        Set<String> enKeys = extractKeys("assets/crazyshifts/lang/en_us.json");
        Set<String> ruKeys = extractKeys("assets/crazyshifts/lang/ru_ru.json");

        // Keys used in SettingsScreen and CrazyShiftsClient
        Set<String> usedKeys = Set.of(
                "key.crazyshifts.settings",
                "key.category.crazyshifts",
                "crazyshifts.screen.title",
                "crazyshifts.screen.status.loading",
                "crazyshifts.screen.status.running",
                "crazyshifts.screen.status.stopped",
                "crazyshifts.screen.interval",
                "crazyshifts.screen.per_shift",
                "crazyshifts.screen.madness",
                "crazyshifts.screen.pool.label",
                "crazyshifts.screen.pool.display.all",
                "crazyshifts.screen.pool.display.attributes",
                "crazyshifts.screen.pool.display.rules",
                "crazyshifts.screen.pool.display.time",
                "crazyshifts.screen.pool.display.blocks",
                "crazyshifts.screen.pool.desc.all",
                "crazyshifts.screen.pool.desc.attributes",
                "crazyshifts.screen.pool.desc.rules",
                "crazyshifts.screen.pool.desc.time",
                "crazyshifts.screen.pool.desc.blocks",
                "crazyshifts.screen.mobs",
                "crazyshifts.screen.start",
                "crazyshifts.screen.stop",
                "crazyshifts.screen.once",
                "crazyshifts.screen.reset",
                "crazyshifts.screen.reset_confirm",
                "crazyshifts.screen.close",
                "crazyshifts.screen.not_allowed",
                "crazyshifts.screen.not_allowed_hint",
                "crazyshifts.screen.not_on_server"
        );

        for (String key : usedKeys) {
            assertTrue(enKeys.contains(key), "Missing key in en_us.json: " + key);
            assertTrue(ruKeys.contains(key), "Missing key in ru_ru.json: " + key);
        }
    }

    private Set<String> extractKeys(String resourcePath) throws Exception {
        Set<String> keys = new HashSet<>();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(is, "Resource not found: " + resourcePath);
            String content = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            Matcher m = KEY_PATTERN.matcher(content);
            while (m.find()) {
                keys.add(m.group(1));
            }
        }
        return keys;
    }
}