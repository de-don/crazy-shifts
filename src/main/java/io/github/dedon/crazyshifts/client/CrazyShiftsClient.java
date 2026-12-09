package io.github.dedon.crazyshifts.client;

import io.github.dedon.crazyshifts.ActionPayload;
import io.github.dedon.crazyshifts.BlockShifts;
import io.github.dedon.crazyshifts.BlockShiftsPayload;
import io.github.dedon.crazyshifts.SettingsPayload;
import io.github.dedon.crazyshifts.SettingsRequestPayload;
import io.github.dedon.crazyshifts.SettingsUpdatePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Client-side entrypoint for Crazy Shifts.
 * Receives block shifts snapshots from the server and applies them to the local static Block objects.
 * Receives settings from the server for the admin settings screen.
 * Handles the key binding to open the settings screen.
 * This class is ONLY loaded on the client (registered as "client" entrypoint in fabric.mod.json).
 * A dedicated server never loads this class.
 */
public class CrazyShiftsClient implements ClientModInitializer {
    // Key codes were RENUMBERED in Minecraft 26.3 (K: 75 -> 14), and a game constant is inlined by the compiler, so
    // a literal or InputConstants.KEY_K would be right for only one version in a one-jar mod. The key NAME is stable:
    // resolve the code at run time.
    private static final int KEY_K = InputConstants.getKey("key.keyboard.k").getValue();

    public static final KeyMapping SETTINGS_KEY = new KeyMapping(
            "key.crazyshifts.settings",
            KEY_K,
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("crazyshifts", "crazyshifts"))
    );

    private static boolean openWhenAnswered = false;

    @Override
    public void onInitializeClient() {
        // Register key binding
        KeyMappingHelper.registerKeyMapping(SETTINGS_KEY);

        // Register global receiver for block shifts snapshot from server
        ClientPlayNetworking.registerGlobalReceiver(BlockShiftsPayload.TYPE, (payload, context) -> {
            context.client().execute(() -> BlockShifts.applySnapshot(payload.shifts()));
        });

        // Register global receiver for settings from server
        ClientPlayNetworking.registerGlobalReceiver(SettingsPayload.TYPE, (payload, context) -> {
            context.client().execute(() -> {
                ClientSettings.last = new ClientSettings.SettingsPayload(
                        payload.intervalSeconds(),
                        payload.perShift(),
                        payload.madness(),
                        payload.pool(),
                        payload.mobs(),
                        payload.running(),
                        payload.shiftedCount(),
                        payload.allowed()
                );
                if (openWhenAnswered) {
                    openWhenAnswered = false;
                    Minecraft.getInstance().setScreenAndShow(new SettingsScreen());
                }
            });
        });

        // On disconnect, reset all block shifts so a server's shifts don't leak into single player or another server
        ClientPlayConnectionEvents.DISCONNECT.register((handler, minecraft) -> {
            Minecraft.getInstance().execute(() -> {
                BlockShifts.resetAll();
                ClientSettings.last = null; // the next world or server must not show this one's settings
                openWhenAnswered = false;
            });
        });

        // Poll key binding on client tick
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (SETTINGS_KEY.consumeClick()) {
                if (client.level == null) {
                    return; // no world loaded
                }
                if (SettingsScreen.settingsScreenOpen) {
                    return; // our screen is already open
                }
                // Note: we don't check client.screen (field gone in 26.2/26.3).
                // If another screen is open, its key handler will likely consume the click first.

                // Check if the server has the mod (can send SettingsPayload).
                // In single player (integrated server), the mod is always present if installed on the client.
                if (!client.hasSingleplayerServer() && !ClientPlayNetworking.canSend(SettingsPayload.TYPE)) {
                    client.player.sendSystemMessage(Component.translatable("crazyshifts.screen.not_on_server"));
                    return;
                }

                // Request settings from server
                ClientPlayNetworking.send(new SettingsRequestPayload());
                openWhenAnswered = true;
            }
        });
    }
}
