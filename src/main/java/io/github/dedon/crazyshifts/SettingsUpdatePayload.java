package io.github.dedon.crazyshifts;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound play payload for updating settings.
 * All fields are validated on the server; invalid values are clamped.
 */
public record SettingsUpdatePayload(int intervalSeconds, int perShift, double madness, String pool, boolean mobs)
        implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("crazyshifts", "settings_update");
    public static final Type<SettingsUpdatePayload> TYPE = new Type<>(ID);
    private static final int MAX_STRING_LENGTH = 32;

    public static final StreamCodec<RegistryFriendlyByteBuf, SettingsUpdatePayload> STREAM_CODEC = StreamCodec.of(
            SettingsUpdatePayload::write,
            SettingsUpdatePayload::read
    );

    private static void write(RegistryFriendlyByteBuf buf, SettingsUpdatePayload payload) {
        buf.writeVarInt(payload.intervalSeconds);
        buf.writeVarInt(payload.perShift);
        buf.writeDouble(payload.madness);
        buf.writeUtf(payload.pool, MAX_STRING_LENGTH);
        buf.writeBoolean(payload.mobs);
    }

    private static SettingsUpdatePayload read(RegistryFriendlyByteBuf buf) {
        int intervalSeconds = buf.readVarInt();
        int perShift = buf.readVarInt();
        double madness = buf.readDouble();
        String pool = buf.readUtf(MAX_STRING_LENGTH);
        boolean mobs = buf.readBoolean();
        return new SettingsUpdatePayload(intervalSeconds, perShift, madness, pool, mobs);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
