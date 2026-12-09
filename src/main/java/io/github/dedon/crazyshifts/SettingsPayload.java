package io.github.dedon.crazyshifts;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Clientbound play payload carrying the current settings.
 * If {@code allowed} is false, the other fields are ignored and the client should show
 * that the user doesn't have permission to view/change settings.
 */
public record SettingsPayload(int intervalSeconds, int perShift, double madness, String pool, boolean mobs,
                              boolean running, int shiftedCount, boolean allowed) implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("crazyshifts", "settings");
    public static final Type<SettingsPayload> TYPE = new Type<>(ID);
    private static final int MAX_STRING_LENGTH = 32;

    public static final StreamCodec<RegistryFriendlyByteBuf, SettingsPayload> STREAM_CODEC = StreamCodec.of(
            SettingsPayload::write,
            SettingsPayload::read
    );

    private static void write(RegistryFriendlyByteBuf buf, SettingsPayload payload) {
        buf.writeVarInt(payload.intervalSeconds);
        buf.writeVarInt(payload.perShift);
        buf.writeDouble(payload.madness);
        buf.writeUtf(payload.pool, MAX_STRING_LENGTH);
        buf.writeBoolean(payload.mobs);
        buf.writeBoolean(payload.running);
        buf.writeVarInt(payload.shiftedCount);
        buf.writeBoolean(payload.allowed);
    }

    private static SettingsPayload read(RegistryFriendlyByteBuf buf) {
        int intervalSeconds = buf.readVarInt();
        int perShift = buf.readVarInt();
        double madness = buf.readDouble();
        String pool = buf.readUtf(MAX_STRING_LENGTH);
        boolean mobs = buf.readBoolean();
        boolean running = buf.readBoolean();
        int shiftedCount = buf.readVarInt();
        boolean allowed = buf.readBoolean();
        return new SettingsPayload(intervalSeconds, perShift, madness, pool, mobs, running, shiftedCount, allowed);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
