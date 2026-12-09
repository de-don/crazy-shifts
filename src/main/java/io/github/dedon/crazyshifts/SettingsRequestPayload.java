package io.github.dedon.crazyshifts;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound play payload requesting the current settings.
 * Empty payload - just a ping to get the settings from the server.
 */
public record SettingsRequestPayload() implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("crazyshifts", "settings_request");
    public static final Type<SettingsRequestPayload> TYPE = new Type<>(ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, SettingsRequestPayload> STREAM_CODEC = StreamCodec.of(
            SettingsRequestPayload::write,
            SettingsRequestPayload::read
    );

    private static void write(RegistryFriendlyByteBuf buf, SettingsRequestPayload payload) {
        // empty payload, nothing to write
    }

    private static SettingsRequestPayload read(RegistryFriendlyByteBuf buf) {
        return new SettingsRequestPayload();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
