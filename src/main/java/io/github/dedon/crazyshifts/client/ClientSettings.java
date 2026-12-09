package io.github.dedon.crazyshifts.client;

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
}
