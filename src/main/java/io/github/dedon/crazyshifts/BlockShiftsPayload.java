package io.github.dedon.crazyshifts;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Clientbound play payload carrying the complete current block shifts snapshot.
 * Map of parameter id -> value (e.g., "block/minecraft:stone#friction" -> 0.6).
 * An empty map means "every block back to defaults".
 */
public record BlockShiftsPayload(Map<String, Float> shifts) implements CustomPacketPayload {
	public static final Identifier ID = Identifier.fromNamespaceAndPath("crazyshifts", "block_shifts");
	public static final Type<BlockShiftsPayload> TYPE = new Type<>(ID);
	private static final int MAX_ENTRIES = 20000;

	public static final StreamCodec<RegistryFriendlyByteBuf, BlockShiftsPayload> STREAM_CODEC = StreamCodec.of(
			BlockShiftsPayload::write,
			BlockShiftsPayload::read
	);

	private static void write(RegistryFriendlyByteBuf buf, BlockShiftsPayload payload) {
		Map<String, Float> map = payload.shifts();
		buf.writeVarInt(map.size());
		for (Map.Entry<String, Float> entry : map.entrySet()) {
			buf.writeUtf(entry.getKey());
			buf.writeFloat(entry.getValue());
		}
	}

	private static BlockShiftsPayload read(RegistryFriendlyByteBuf buf) {
		int size = buf.readVarInt();
		if (size < 0 || size > MAX_ENTRIES) {
			throw new IllegalArgumentException("BlockShiftsPayload map size " + size + " exceeds limit " + MAX_ENTRIES);
		}
		Map<String, Float> map = new LinkedHashMap<>(size);
		for (int i = 0; i < size; i++) {
			String key = buf.readUtf();
			float value = buf.readFloat();
			map.put(key, value);
		}
		return new BlockShiftsPayload(Map.copyOf(map));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
