package io.github.dedon.crazyshifts;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Serverbound play payload for triggering actions (start, stop, once, reset).
 */
public record ActionPayload(String action) implements CustomPacketPayload {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("crazyshifts", "action");
    public static final Type<ActionPayload> TYPE = new Type<>(ID);
    private static final int MAX_STRING_LENGTH = 16;
    private static final java.util.Set<String> VALID_ACTIONS = java.util.Set.of("start", "stop", "once", "reset");

    public static final StreamCodec<RegistryFriendlyByteBuf, ActionPayload> STREAM_CODEC = StreamCodec.of(
            ActionPayload::write,
            ActionPayload::read
    );

    private static void write(RegistryFriendlyByteBuf buf, ActionPayload payload) {
        buf.writeUtf(payload.action, MAX_STRING_LENGTH);
    }

    private static ActionPayload read(RegistryFriendlyByteBuf buf) {
        String action = buf.readUtf(MAX_STRING_LENGTH);
        if (!VALID_ACTIONS.contains(action)) {
            action = "stop"; // default to safe action
        }
        return new ActionPayload(action);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
