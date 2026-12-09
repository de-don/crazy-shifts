package io.github.dedon.crazyshifts.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ClientSettingsTest {

    @Test
    void intervalSecondsToIndexExactMatches() {
        for (int i = 0; i < ClientSettings.INTERVAL_STEPS.length; i++) {
            int seconds = ClientSettings.INTERVAL_STEPS[i];
            assertEquals(i, ClientSettings.intervalSecondsToIndex(seconds), "exact match for " + seconds);
        }
    }

    @Test
    void intervalSecondsToIndexClampsToNearest() {
        // Below minimum -> index 0 (1 second)
        assertEquals(0, ClientSettings.intervalSecondsToIndex(0));
        // Above maximum -> last index (3600 seconds)
        assertEquals(ClientSettings.INTERVAL_STEPS.length - 1, ClientSettings.intervalSecondsToIndex(10000));
        // Between steps -> nearest
        assertEquals(0, ClientSettings.intervalSecondsToIndex(1)); // 1
        assertEquals(1, ClientSettings.intervalSecondsToIndex(2)); // 2
        assertEquals(2, ClientSettings.intervalSecondsToIndex(5)); // 5
        assertEquals(3, ClientSettings.intervalSecondsToIndex(10)); // 10
        assertEquals(4, ClientSettings.intervalSecondsToIndex(15)); // 15
        assertEquals(5, ClientSettings.intervalSecondsToIndex(30)); // 30
        // 20 is closer to 15 (diff 5) than 30 (diff 10)
        assertEquals(4, ClientSettings.intervalSecondsToIndex(20));
        // 25 is closer to 30 (diff 5) than 15 (diff 10)
        assertEquals(5, ClientSettings.intervalSecondsToIndex(25));
        // 40 is closer to 45 (diff 5) than 30 (diff 10)
        assertEquals(6, ClientSettings.intervalSecondsToIndex(40));
    }

    @Test
    void indexToIntervalSecondsRoundTrip() {
        for (int i = 0; i < ClientSettings.INTERVAL_STEPS.length; i++) {
            int seconds = ClientSettings.indexToIntervalSeconds(i);
            int index = ClientSettings.intervalSecondsToIndex(seconds);
            assertEquals(i, index, "round trip for index " + i);
        }
    }

    @Test
    void madnessToIndexExactMatches() {
        for (int i = 0; i < ClientSettings.MADNESS_STEPS.length; i++) {
            double madness = ClientSettings.MADNESS_STEPS[i];
            assertEquals(i, ClientSettings.madnessToIndex(madness), 0.001, "exact match for " + madness);
        }
    }

    @Test
    void madnessToIndexClampsToNearest() {
        // Below minimum -> index 0 (0.1)
        assertEquals(0, ClientSettings.madnessToIndex(0.0));
        // Above maximum -> last index (3.0)
        assertEquals(ClientSettings.MADNESS_STEPS.length - 1, ClientSettings.madnessToIndex(5.0));
        // Between steps -> nearest
        assertEquals(0, ClientSettings.madnessToIndex(0.1)); // 0.1
        assertEquals(4, ClientSettings.madnessToIndex(0.5)); // 0.5
        assertEquals(9, ClientSettings.madnessToIndex(1.0)); // 1.0
        assertEquals(19, ClientSettings.madnessToIndex(2.0)); // 2.0
        assertEquals(29, ClientSettings.madnessToIndex(3.0)); // 3.0
        // 1.35 is exactly halfway between 1.3 (index 12) and 1.4 (index 13); ties go to the first (lower) index
        assertEquals(12, ClientSettings.madnessToIndex(1.35));
        // 1.25 is exactly halfway between 1.2 (index 11) and 1.3 (index 12); ties go to the first (lower) index
        assertEquals(11, ClientSettings.madnessToIndex(1.25));
    }

    @Test
    void indexToMadnessRoundTrip() {
        for (int i = 0; i < ClientSettings.MADNESS_STEPS.length; i++) {
            double madness = ClientSettings.indexToMadness(i);
            int index = ClientSettings.madnessToIndex(madness);
            assertEquals(i, index, "round trip for index " + i);
        }
    }

    @Test
    void formatIntervalSeconds() {
        assertEquals("1 second", ClientSettings.formatInterval(1));
        assertEquals("2 seconds", ClientSettings.formatInterval(2));
        assertEquals("30 seconds", ClientSettings.formatInterval(30));
        assertEquals("59 seconds", ClientSettings.formatInterval(59));
    }

    @Test
    void formatIntervalMinutes() {
        assertEquals("1 minute", ClientSettings.formatInterval(60));
        assertEquals("2 minutes", ClientSettings.formatInterval(120));
        assertEquals("5 minutes", ClientSettings.formatInterval(300));
        assertEquals("15 minutes", ClientSettings.formatInterval(900));
        assertEquals("30 minutes", ClientSettings.formatInterval(1800));
    }

    @Test
    void formatIntervalHours() {
        assertEquals("1 hour", ClientSettings.formatInterval(3600));
    }

    @Test
    void poolValues() {
        List<String> pools = ClientSettings.poolValues();
        assertEquals(5, pools.size());
        assertTrue(pools.contains("all"));
        assertTrue(pools.contains("attributes"));
        assertTrue(pools.contains("rules"));
        assertTrue(pools.contains("time"));
        assertTrue(pools.contains("blocks"));
    }

    @Test
    void poolExplanationKeys() {
        assertEquals("crazyshifts.screen.pool.all", ClientSettings.poolExplanationKey("all"));
        assertEquals("crazyshifts.screen.pool.attributes", ClientSettings.poolExplanationKey("attributes"));
        assertEquals("crazyshifts.screen.pool.rules", ClientSettings.poolExplanationKey("rules"));
        assertEquals("crazyshifts.screen.pool.time", ClientSettings.poolExplanationKey("time"));
        assertEquals("crazyshifts.screen.pool.blocks", ClientSettings.poolExplanationKey("blocks"));
        // Unknown pool defaults to "all"
        assertEquals("crazyshifts.screen.pool.all", ClientSettings.poolExplanationKey("unknown"));
    }
}