package io.github.dedon.crazyshifts.client;

import io.github.dedon.crazyshifts.BlockShifts;
import io.github.dedon.crazyshifts.BlockShiftsPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

/**
 * Client-side entrypoint for Crazy Shifts.
 * Receives block shifts snapshots from the server and applies them to the local static Block objects.
 * This class is ONLY loaded on the client (registered as "client" entrypoint in fabric.mod.json).
 * A dedicated server never loads this class.
 */
public class CrazyShiftsClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// Register global receiver for block shifts snapshot from server
		ClientPlayNetworking.registerGlobalReceiver(BlockShiftsPayload.TYPE, (payload, context) -> {
			// Run on the client thread to safely access static Block objects
			context.client().execute(() -> {
				BlockShifts.applySnapshot(payload.shifts());
			});
		});

		// On disconnect, reset all block shifts so a server's shifts don't leak into single player or another server
		ClientPlayConnectionEvents.DISCONNECT.register((handler, minecraft) -> {
			Minecraft.getInstance().execute(() -> BlockShifts.resetAll());
		});
	}
}
