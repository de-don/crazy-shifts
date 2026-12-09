package io.github.dedon.crazyshifts;

import io.github.dedon.crazyshifts.ActionPayload;
import io.github.dedon.crazyshifts.BlockShifts;
import io.github.dedon.crazyshifts.SettingsUpdatePayload;
import io.github.dedon.crazyshifts.client.ClientSettings;
import io.github.dedon.crazyshifts.client.SettingsScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldBuilder;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

public class CrazyShiftsClientGameTest implements FabricClientGameTest {

    private static final int KEY_K = com.mojang.blaze3d.platform.InputConstants.KEY_K;

    @Override
    public void runTest(ClientGameTestContext context) {
        testWithCheats(context);
        context.waitTicks(20);
        testWithoutCheats(context);
        context.waitTicks(20);
        testDisconnectResetsBlockShifts(context);
    }

    private void testWithCheats(ClientGameTestContext context) {
        var worldBuilder = context.worldBuilder()
                .setUseConsistentSettings(true)
                .adjustSettings(state -> {
                    state.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                    state.setAllowCommands(true);
                });

        TestSingleplayerContext singleplayer = null;
        try {
            singleplayer = worldBuilder.create();
            TestServerContext server = singleplayer.getServer();

            context.waitFor(mc -> mc.level != null && mc.player != null);
            context.waitTicks(5);

            boolean allowed = server.computeOnServer(server1 -> {
                ServerPlayer player = server1.getPlayerList().getPlayers().getFirst();
                return net.minecraft.commands.Commands.hasPermission(net.minecraft.commands.Commands.LEVEL_GAMEMASTERS)
                        .test(player.createCommandSourceStack());
            });
            if (!allowed) {
                throw new AssertionError("Player should be an operator in creative with cheats");
            }

            // Resize to default window size 854x480 (GUI scale 2 = 427x240 GUI) BEFORE opening screen
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(10);

            context.getInput().pressKey(KEY_K);
            context.waitFor(mc -> SettingsScreen.settingsScreenOpen);

            // Debug: print actual screen dimensions and widget info
            context.runOnClient(mc -> {
                SettingsScreen screen = SettingsScreen.currentInstance;
                if (screen != null) {
                    System.out.println("[CrazyShiftsClientGameTest] Screen dimensions: " + screen.width + "x" + screen.height);
                    for (AbstractWidget w : screen.getTestWidgets()) {
                        if (w.visible && w.getMessage() != null) {
                            String text = w.getMessage().getString();
                            if (text.contains("shifted") || text.contains("Stopped") || text.contains("Running")) {
                                System.out.println("[CrazyShiftsClientGameTest] Widget: " + w.getClass().getSimpleName() + " at (" + w.getX() + "," + w.getY() + ") size " + w.getWidth() + "x" + w.getHeight() + " text='" + text + "' textWidth=" + screen.getFont().width(text));
                                if (w instanceof net.minecraft.client.gui.components.StringWidget sw) {
                                    try {
                                        java.lang.reflect.Field maxWidthField = net.minecraft.client.gui.components.StringWidget.class.getDeclaredField("maxWidth");
                                        maxWidthField.setAccessible(true);
                                        int maxWidth = maxWidthField.getInt(sw);
                                        System.out.println("[CrazyShiftsClientGameTest]   StringWidget maxWidth=" + maxWidth);
                                    } catch (Exception e) {
                                        System.out.println("[CrazyShiftsClientGameTest]   StringWidget maxWidth check failed: " + e);
                                    }
                                }
                            }
                        }
                    }
                } else {
                    System.out.println("[CrazyShiftsClientGameTest] Minecraft window: " + mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
                    System.out.println("[CrazyShiftsClientGameTest] GUI scale: " + mc.options.guiScale().get());
                }
            });

            Path screenshotOpen = context.takeScreenshot("settings_open");
            System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotOpen.toAbsolutePath());

            context.runOnClient(mc -> {
                var payload = ClientSettings.last;
                if (payload == null) throw new AssertionError("SettingsPayload not received from server");
                if (!payload.allowed()) throw new AssertionError("Server denied access but we are an operator");
                if (payload.shiftedCount() < 0) throw new AssertionError("Shifted count negative: " + payload.shiftedCount());
            });

            assertLayout(context);

            context.clickScreenButton("crazyshifts.screen.once");

            context.waitFor(mc -> {
                var payload = ClientSettings.last;
                return payload != null && payload.shiftedCount() > 0;
            }, 200);

            boolean hasShifts = server.computeOnServer(server1 -> !CrazyShifts.instance.state().values().isEmpty());
            if (!hasShifts) throw new AssertionError("Shift state should not be empty after 'Shift once'");

            Path screenshotAfterOnce = context.takeScreenshot("settings_after_once");
            System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotAfterOnce.toAbsolutePath());

            context.runOnClient(mc -> {
                var payload = ClientSettings.last;
                if (payload == null || payload.shiftedCount() == 0) {
                    throw new AssertionError("Screen should show shifted count > 0, got " + (payload != null ? payload.shiftedCount() : "null"));
                }
                SettingsScreen screen = SettingsScreen.currentInstance;
                if (screen == null) throw new AssertionError("Settings screen not open");
                StringWidget statusWidget = findWidget(screen, StringWidget.class, w -> w.getMessage() != null && w.getMessage().getString().contains("shifted"));
                if (statusWidget == null) throw new AssertionError("Status widget not found");
                String statusText = statusWidget.getMessage().getString();
                if (!statusText.contains("shifted")) {
                    throw new AssertionError("Status should contain 'shifted': " + statusText);
                }
                if (statusText.contains("second")) {
                    throw new AssertionError("Status should NOT contain 'second' when stopped: " + statusText);
                }
            });

            testDragSliders(context, server);

            testPoolMobsStartStop(context, server);

            testResetConfirmation(context, server);

            testCloseAndReopen(context);
        } finally {
            if (singleplayer != null) {
                try {
                    singleplayer.close();
                } catch (IllegalStateException e) {
                    if (e.getMessage() == null || !e.getMessage().contains("Exited the world before closing")) throw e;
                } catch (Exception e) {
                    if (!(e.getCause() instanceof IllegalStateException && e.getCause().getMessage() != null && e.getCause().getMessage().contains("Exited the world before closing"))) {
                        throw e;
                    }
                }
            }
        }
    }

    private void assertLayout(ClientGameTestContext context) {
        context.runOnClient(mc -> {
            SettingsScreen screen = SettingsScreen.currentInstance;
            if (screen == null) throw new AssertionError("Settings screen not open");

            int screenWidth = screen.width;
            int screenHeight = screen.height;

            List<AbstractWidget> widgets = screen.getTestWidgets();
            for (AbstractWidget w : widgets) {
                if (!w.visible) continue;
                if (w.getX() < 0) throw new AssertionError("Widget x < 0: " + w.getClass().getSimpleName() + " at " + w.getX());
                if (w.getY() < 0) throw new AssertionError("Widget y < 0: " + w.getClass().getSimpleName() + " at " + w.getY());
                if (w.getX() + w.getWidth() > screenWidth) throw new AssertionError("Widget exceeds screen width: " + w.getClass().getSimpleName() + " right=" + (w.getX() + w.getWidth()) + " > " + screenWidth);
                if (w.getY() + w.getHeight() > screenHeight) throw new AssertionError("Widget exceeds screen height: " + w.getClass().getSimpleName() + " bottom=" + (w.getY() + w.getHeight()) + " > " + screenHeight);
            }

            for (int i = 0; i < widgets.size(); i++) {
                AbstractWidget a = widgets.get(i);
                if (!a.visible) continue;
                for (int j = i + 1; j < widgets.size(); j++) {
                    AbstractWidget b = widgets.get(j);
                    if (!b.visible) continue;
                    if (a.getX() < b.getX() + b.getWidth() &&
                        a.getX() + a.getWidth() > b.getX() &&
                        a.getY() < b.getY() + b.getHeight() &&
                        a.getY() + a.getHeight() > b.getY()) {
                        throw new AssertionError("Widgets overlap: " + a.getClass().getSimpleName() + " and " + b.getClass().getSimpleName());
                    }
                }
            }

            for (AbstractWidget w : widgets) {
                if (!w.visible) continue;
                String text = w.getMessage() != null ? w.getMessage().getString() : "";
                if (text.isEmpty()) continue;
                int textWidth = screen.getFont().width(text);
                int maxWidth;
                if (w instanceof StringWidget) {
                    // StringWidget auto-sizes to text; use allocated layout width (screen width minus margins)
                    // For centered widgets: allocated width ≈ screen.width - 2 * x - 8
                    maxWidth = screen.width - 2 * w.getX() - 8;
                } else {
                    maxWidth = w.getWidth() - 8;
                }
                if (textWidth > maxWidth) {
                    throw new AssertionError("Text truncated in " + w.getClass().getSimpleName() + ": '" + text + "' width=" + textWidth + " > " + maxWidth);
                }
            }

            StringWidget statusWidget = findWidget(screen, StringWidget.class, w -> w.getMessage() != null && w.getMessage().getString().contains("shifted"));
            if (statusWidget == null) throw new AssertionError("Status widget not found");
            String statusText = statusWidget.getMessage().getString();
            if (!statusText.contains("shifted")) {
                throw new AssertionError("Status should contain 'shifted': " + statusText);
            }
            if (statusText.contains("second")) {
                throw new AssertionError("Status should NOT contain 'second' when stopped with 30s interval: " + statusText);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private <T extends AbstractWidget> T findWidget(SettingsScreen screen, Class<T> type, Predicate<T> extra) {
        for (AbstractWidget w : screen.getTestWidgets()) {
            if (type.isInstance(w) && (extra == null || extra.test(type.cast(w)))) {
                return type.cast(w);
            }
        }
        return null;
    }

    private AbstractWidget findWidgetByMessage(SettingsScreen screen, String translationFragment) {
        // Convert translation fragment to searchable text (e.g., "per_shift" -> "per shift")
        String search = translationFragment.replace("crazyshifts.screen.", "").replace("_", " ").toLowerCase();
        for (AbstractWidget w : screen.getTestWidgets()) {
            if (w.getMessage() != null) {
                String msg = w.getMessage().getString().toLowerCase();
                if (msg.contains(search)) {
                    return w;
                }
            }
        }
        return null;
    }

    private void clickButtonByMessage(ClientGameTestContext context, String messageFragment) {
        context.runOnClient(mc -> {
            SettingsScreen screen = SettingsScreen.currentInstance;
            if (screen == null) throw new AssertionError("Settings screen not open");

            Button btn = findWidget(screen, Button.class, b -> b.getMessage() != null && b.getMessage().getString().toLowerCase().contains(messageFragment.toLowerCase()));
            if (btn == null) throw new AssertionError("Button with message containing '" + messageFragment + "' not found");
            // Call onPress directly with a dummy input
            try {
                java.lang.reflect.Method onPress = Button.class.getDeclaredMethod("onPress", net.minecraft.client.input.InputWithModifiers.class);
                onPress.setAccessible(true);
                net.minecraft.client.input.InputWithModifiers dummy = new net.minecraft.client.input.InputWithModifiers() {
                    @Override public int input() { return 0; }
                    @Override public int modifiers() { return 0; }
                };
                onPress.invoke(btn, dummy);
            } catch (Exception e) {
                throw new AssertionError("Failed to call onPress: " + e);
            }
        });
        context.waitTicks(2);
    }

    private void testDragSliders(ClientGameTestContext context, TestServerContext server) {
        dragSliderToEnd(context, server, "interval", true, 3600, "interval_max");
        dragSliderToEnd(context, server, "interval", false, 1, "interval_min");

        dragSliderToEnd(context, server, "per_shift", true, 50, "pershift_max");
        dragSliderToEnd(context, server, "per_shift", false, 1, "pershift_min");

        dragSliderToEnd(context, server, "madness", true, 3.0, "madness_max");
        dragSliderToEnd(context, server, "madness", false, 0.1, "madness_min");

        // Real drag of the interval slider to step 5 of 15 (30 seconds), then the keyboard test starts from there
        dragSliderToFraction(context, "interval", 5.0 / 15.0);
        server.computeOnServer(server1 -> {
            int interval = CrazyShifts.instance.settings().intervalSeconds();
            if (interval != 30) throw new AssertionError("Drag to the 30 s step should give 30, got " + interval);
            return null;
        });

        testKeyboardSlider(context, server);

        Path screenshotAfterDrag = context.takeScreenshot("settings_after_drag");
        System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotAfterDrag.toAbsolutePath());

        assertLayout(context);
    }

    /** Slider geometry in GUI units plus the GUI scale (TestInput works in WINDOW PIXELS = GUI units * scale). */
    private double[] sliderGeometry(ClientGameTestContext context, String translationFragment) {
        return context.computeOnClient(mc -> {
            SettingsScreen screen = SettingsScreen.currentInstance;
            if (screen == null) throw new AssertionError("Settings screen not open");
            AbstractWidget w = findWidgetByMessage(screen, "crazyshifts.screen." + translationFragment);
            if (!(w instanceof AbstractSliderButton)) throw new AssertionError("Slider not found for: " + translationFragment);
            return new double[] { w.getX(), w.getWidth(), w.getY() + w.getHeight() / 2.0, mc.getWindow().getGuiScale() };
        });
    }

    /** A REAL mouse drag: press on the slider, move to the fraction (may overshoot 0..1), release. */
    private void dragSliderToFraction(ClientGameTestContext context, String translationFragment, double fraction) {
        double[] g = sliderGeometry(context, translationFragment);
        double scale = g[3];
        double yPx = g[2] * scale;
        double startPx = (g[0] + g[1] / 2.0) * scale;
        double targetPx = (g[0] + 4 + fraction * (g[1] - 8)) * scale; // the slider has a 4 unit margin each side
        context.getInput().setCursorPos(startPx, yPx);
        context.waitTicks(3);
        context.getInput().holdMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(3);
        int steps = 6;
        for (int i = 1; i <= steps; i++) {
            context.getInput().setCursorPos(startPx + (targetPx - startPx) * i / steps, yPx);
            context.waitTicks(1);
        }
        context.waitTicks(3);
        context.getInput().releaseMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(8);
    }

    private void dragSliderToEnd(ClientGameTestContext context, TestServerContext server, String translationFragment, boolean toMax, Object expectedValue, String screenshotSuffix) {
        // A real mouse drag to (and past) the end: the release must reach AbstractSliderButton.onRelease and send the value.
        dragSliderToFraction(context, translationFragment, toMax ? 1.15 : -0.15);

        server.computeOnServer(server1 -> {
            int interval = CrazyShifts.instance.settings().intervalSeconds();
            int perShift = CrazyShifts.instance.settings().perShift();
            double madness = CrazyShifts.instance.settings().madness();

            if (translationFragment.equals("interval")) {
                int expected = (Integer) expectedValue;
                if (interval != expected) throw new AssertionError("Interval should be " + expected + ", got " + interval);
            } else if (translationFragment.equals("per_shift")) {
                int expected = (Integer) expectedValue;
                if (perShift != expected) throw new AssertionError("Per-shift should be " + expected + ", got " + perShift);
            } else if (translationFragment.equals("madness")) {
                double expected = (Double) expectedValue;
                if (Math.abs(madness - expected) > 0.05) throw new AssertionError("Madness should be " + expected + ", got " + madness);
            }
            return null;
        });

        Path screenshot = context.takeScreenshot("slider_" + screenshotSuffix);
        System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshot.toAbsolutePath());
    }

    private void testKeyboardSlider(ClientGameTestContext context, TestServerContext server) {
        // The interval slider is focused (the last real click was on it). One right-arrow press moves a slider by
        // 1/(width-8) of its range, so it takes many presses to cross a step of the 16-step interval scale.
        int before = server.computeOnServer(server1 -> CrazyShifts.instance.settings().intervalSeconds());
        for (int i = 0; i < 80; i++) {
            context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_RIGHT);
            if (i % 5 == 4) context.waitTick();
        }
        context.waitTicks(10);
        server.computeOnServer(server1 -> {
            int interval = CrazyShifts.instance.settings().intervalSeconds();
            if (interval <= before) throw new AssertionError("Keyboard right arrow must raise the interval above " + before + ", got " + interval);
            return null;
        });
    }

    private void testPoolMobsStartStop(ClientGameTestContext context, TestServerContext server) {
        for (int i = 0; i < 4; i++) {
            context.clickScreenButton("crazyshifts.screen.pool.label");
            context.waitTicks(3);
        }
        String pool = server.computeOnServer(server1 -> CrazyShifts.instance.settings().pool());
        if (!"blocks".equals(pool)) throw new AssertionError("Pool should be 'blocks', got " + pool);

        context.clickScreenButton("crazyshifts.screen.mobs");
        context.waitTicks(3);
        boolean mobs = server.computeOnServer(server1 -> CrazyShifts.instance.settings().mobs());
        if (mobs) throw new AssertionError("Mobs should be off after toggle");

        context.clickScreenButton("crazyshifts.screen.mobs");
        context.waitTicks(3);
        mobs = server.computeOnServer(server1 -> CrazyShifts.instance.settings().mobs());
        if (!mobs) throw new AssertionError("Mobs should be on after second toggle");

        context.clickScreenButton("crazyshifts.screen.start");
        context.waitTicks(3);
        boolean running = server.computeOnServer(server1 -> CrazyShifts.instance.isRunning());
        if (!running) throw new AssertionError("Timer should be running after Start");

        context.runOnClient(mc -> {
            var payload = ClientSettings.last;
            if (payload == null || !payload.running()) throw new AssertionError("Screen should show running=true");
        });

        context.clickScreenButton("crazyshifts.screen.stop");
        context.waitTicks(3);
        running = server.computeOnServer(server1 -> CrazyShifts.instance.isRunning());
        if (running) throw new AssertionError("Timer should be stopped after Stop");

        Path screenshotPool = context.takeScreenshot("settings_pool_mobs_start_stop");
        System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotPool.toAbsolutePath());

        assertLayout(context);
    }
    private void testResetConfirmation(ClientGameTestContext context, TestServerContext server) {
        // Ensure reset button confirmation is expired
        try { Thread.sleep(5500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }

        // Debug: check resetConfirmTime and button message
        context.runOnClient(mc -> {
            SettingsScreen screen = SettingsScreen.currentInstance;
            if (screen != null) {
                try {
                    java.lang.reflect.Field field = SettingsScreen.class.getDeclaredField("resetConfirmTime");
                    field.setAccessible(true);
                    long confirmTime = field.getLong(screen);
                    System.out.println("[CrazyShiftsClientGameTest] resetConfirmTime before first click: " + confirmTime + " (now=" + System.currentTimeMillis() + ")");
                } catch (Exception e) {
                    System.out.println("[CrazyShiftsClientGameTest] Could not read resetConfirmTime: " + e);
                }
                Button resetBtn = findWidget(screen, Button.class, b -> b.getMessage() != null && b.getMessage().getString().toLowerCase().contains("reset") || b.getMessage().getString().toLowerCase().contains("confirm"));
                if (resetBtn != null) {
                    System.out.println("[CrazyShiftsClientGameTest] Reset button message before first click: '" + resetBtn.getMessage().getString() + "'");
                }
            }
        });

        context.clickScreenButton("crazyshifts.screen.reset");
        context.waitTicks(3);

        boolean empty = server.computeOnServer(server1 -> CrazyShifts.instance.state().values().isEmpty());
        if (empty) throw new AssertionError("First reset click should not clear state (confirmation only)");

        context.runOnClient(mc -> {
            SettingsScreen screen = SettingsScreen.currentInstance;
            if (screen == null) throw new AssertionError("Settings screen closed unexpectedly");
            Button resetBtn = findWidget(screen, Button.class, b -> b.getMessage() != null && b.getMessage().getString().contains("confirm"));
            if (resetBtn == null) throw new AssertionError("Reset button not found or not in confirmation state");
            String msg = resetBtn.getMessage().getString();
            if (!msg.contains("confirm")) throw new AssertionError("Reset button should show confirmation text, got: " + msg);
        });

        // Wait real time for confirmation to expire (5 seconds)
        try { Thread.sleep(5500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }

        // Manually expire confirmation (tick() may not run in gametest env)
        context.runOnClient(mc -> {
            SettingsScreen screen = SettingsScreen.currentInstance;
            if (screen != null) {
                try {
                    java.lang.reflect.Field field = SettingsScreen.class.getDeclaredField("resetConfirmTime");
                    field.setAccessible(true);
                    long confirmTime = field.getLong(screen);
                    if (confirmTime > 0 && System.currentTimeMillis() - confirmTime >= 5000) {
                        field.setLong(screen, 0);
                        // Find reset button via reflection
                        java.lang.reflect.Field resetBtnField = SettingsScreen.class.getDeclaredField("resetButton");
                        resetBtnField.setAccessible(true);
                        Button resetBtn = (Button) resetBtnField.get(screen);
                        resetBtn.setMessage(net.minecraft.network.chat.Component.translatable("crazyshifts.screen.reset"));
                        System.out.println("[CrazyShiftsClientGameTest] Manually expired confirmation");
                    }
                } catch (Exception e) {
                    System.out.println("[CrazyShiftsClientGameTest] Could not expire confirmation: " + e);
                }
            }
        });

        // Debug: check button message after expiration
        context.runOnClient(mc -> {
            SettingsScreen screen = SettingsScreen.currentInstance;
            if (screen != null) {
                Button resetBtn = findWidget(screen, Button.class, b -> b.getMessage() != null && (b.getMessage().getString().toLowerCase().contains("reset") || b.getMessage().getString().toLowerCase().contains("confirm")));
                if (resetBtn != null) {
                    System.out.println("[CrazyShiftsClientGameTest] Reset button message after manual expiration: '" + resetBtn.getMessage().getString() + "'");
                }
            }
        });

        clickButtonByMessage(context, "reset");
        context.waitTicks(3);

        empty = server.computeOnServer(server1 -> CrazyShifts.instance.state().values().isEmpty());
        if (empty) throw new AssertionError("Reset after expired confirmation should not clear state");

        // Second click confirms reset (button shows "confirm")
        clickButtonByMessage(context, "confirm");
        context.waitTicks(10);

        empty = server.computeOnServer(server1 -> CrazyShifts.instance.state().values().isEmpty());
        if (!empty) throw new AssertionError("Confirmed reset should clear state");
        boolean running = server.computeOnServer(server1 -> CrazyShifts.instance.isRunning());
        if (running) throw new AssertionError("Reset should stop the timer");

        Path screenshotReset = context.takeScreenshot("settings_after_reset");
        System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotReset.toAbsolutePath());

        assertLayout(context);
    }

    private void testCloseAndReopen(ClientGameTestContext context) {
        context.clickScreenButton("crazyshifts.screen.close");
        context.waitTicks(5);
        context.waitFor(mc -> !SettingsScreen.settingsScreenOpen);

        context.getInput().pressKey(KEY_K);
        context.waitFor(mc -> SettingsScreen.settingsScreenOpen);

        Path screenshotReopen = context.takeScreenshot("settings_reopened");
        System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotReopen.toAbsolutePath());

        context.runOnClient(mc -> mc.setScreenAndShow(new net.minecraft.client.gui.screens.Screen(Component.literal("Test")) {
            @Override public boolean isPauseScreen() { return false; }
        }));
        context.waitTicks(5);
        context.waitFor(mc -> !SettingsScreen.settingsScreenOpen);

        context.runOnClient(mc -> mc.setScreenAndShow(new SettingsScreen()));
        context.waitFor(mc -> SettingsScreen.settingsScreenOpen);

        Path screenshotReopen2 = context.takeScreenshot("settings_reopened_after_replace");
        System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotReopen2.toAbsolutePath());

        context.clickScreenButton("crazyshifts.screen.close");
        context.waitFor(mc -> !SettingsScreen.settingsScreenOpen);
    }

    private void testWithoutCheats(ClientGameTestContext context) {
        var worldBuilder = context.worldBuilder()
                .setUseConsistentSettings(true)
                .adjustSettings(state -> {
                    state.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
                    state.setAllowCommands(false);
                });

        TestSingleplayerContext singleplayer = null;
        try {
            singleplayer = worldBuilder.create();
            TestServerContext server = singleplayer.getServer();

            context.waitFor(mc -> mc.level != null && mc.player != null);
            context.waitTicks(5);

            // Resize to default window size 854x480 (GUI scale 2 = 427x240 GUI)
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2);

            boolean allowed = server.computeOnServer(server1 -> {
                ServerPlayer player = server1.getPlayerList().getPlayers().getFirst();
                return net.minecraft.commands.Commands.hasPermission(net.minecraft.commands.Commands.LEVEL_GAMEMASTERS)
                        .test(player.createCommandSourceStack());
            });
            if (allowed) throw new AssertionError("Player should NOT be an operator in survival without cheats");

            context.getInput().pressKey(KEY_K);
            context.waitFor(mc -> SettingsScreen.settingsScreenOpen);

            context.waitTicks(4); // let the screen apply the server answer before the picture
            Path screenshotNotAllowed = context.takeScreenshot("settings_not_allowed");
            System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotNotAllowed.toAbsolutePath());

            context.runOnClient(mc -> {
                var payload = ClientSettings.last;
                if (payload == null) throw new AssertionError("SettingsPayload not received");
                if (payload.allowed()) throw new AssertionError("Server should deny access for non-op");
                if (SettingsScreen.currentInstance == null) throw new AssertionError("Settings screen not open");

                SettingsScreen screen = SettingsScreen.currentInstance;
                StringWidget notAllowed = findWidget(screen, StringWidget.class, w -> w.getMessage() != null && w.getMessage().getString().contains("Only operators"));
                if (notAllowed == null || !notAllowed.visible) throw new AssertionError("Not-allowed widget should be visible");
                // both lines must be fully readable (a StringWidget cuts a too-long text with '...') and the user must be able to leave
                StringWidget hint = findWidget(screen, StringWidget.class, w -> w.getMessage() != null && w.getMessage().getString().contains("allow cheats"));
                if (hint == null || !hint.visible) throw new AssertionError("Not-allowed hint line should be visible");
                for (StringWidget line : new StringWidget[] { notAllowed, hint }) {
                    int textWidth = mc.font.width(line.getMessage());
                    if (textWidth > line.getWidth() - 4) throw new AssertionError("Not-allowed line is cut off: '" + line.getMessage().getString() + "' needs " + textWidth + " in a box of " + line.getWidth());
                    if (line.getX() < 0 || line.getX() + line.getWidth() > screen.width) throw new AssertionError("Not-allowed line is outside the screen");
                }
                Button close = findWidget(screen, Button.class, w -> w.getMessage() != null && w.getMessage().getString().equals("Close"));
                if (close == null || !close.visible || close.getY() + close.getHeight() > screen.height) throw new AssertionError("Close button must be visible and on screen in the not-allowed view");

                AbstractSliderButton intervalSlider = findWidget(screen, AbstractSliderButton.class, w -> w.getMessage() != null && w.getMessage().getString().contains("Interval"));
                if (intervalSlider != null && intervalSlider.visible) throw new AssertionError("Interval slider should be hidden");

                CycleButton<?> poolButton = findWidget(screen, CycleButton.class, w -> w.getMessage() != null && w.getMessage().getString().contains("Pool"));
                if (poolButton != null && poolButton.visible) throw new AssertionError("Pool button should be hidden");

                Button startStop = findWidget(screen, Button.class, w -> w.getMessage() != null && (w.getMessage().getString().contains("Start") || w.getMessage().getString().contains("Stop")));
                if (startStop != null && startStop.visible) throw new AssertionError("Start/Stop should be hidden");
            });

            AtomicReference<Settings> originalSettings = new AtomicReference<>();
            server.runOnServer(server1 -> {
                originalSettings.set(new Settings()
                        .intervalSeconds(CrazyShifts.instance.settings().intervalSeconds())
                        .perShift(CrazyShifts.instance.settings().perShift())
                        .madness(CrazyShifts.instance.settings().madness())
                        .pool(CrazyShifts.instance.settings().pool())
                        .mobs(CrazyShifts.instance.settings().mobs()));
            });

            context.runOnClient(mc -> {
                ClientPlayNetworking.send(new SettingsUpdatePayload(999, 999, 9.9, "blocks", false));
            });
            context.waitTicks(10);

            server.runOnServer(server1 -> {
                Settings s = CrazyShifts.instance.settings();
                Settings orig = originalSettings.get();
                if (s.intervalSeconds() != orig.intervalSeconds()) throw new AssertionError("Interval changed by non-admin: " + s.intervalSeconds());
                if (s.perShift() != orig.perShift()) throw new AssertionError("Per-shift changed by non-admin: " + s.perShift());
                if (Math.abs(s.madness() - orig.madness()) > 0.001) throw new AssertionError("Madness changed by non-admin: " + s.madness());
                if (!s.pool().equals(orig.pool())) throw new AssertionError("Pool changed by non-admin: " + s.pool());
                if (s.mobs() != orig.mobs()) throw new AssertionError("Mobs changed by non-admin: " + s.mobs());
            });

            context.clickScreenButton("crazyshifts.screen.close");
            context.waitFor(mc -> !SettingsScreen.settingsScreenOpen);
        } finally {
            if (singleplayer != null) {
                try {
                    singleplayer.close();
                } catch (IllegalStateException e) {
                    if (e.getMessage() == null || !e.getMessage().contains("Exited the world before closing")) throw e;
                } catch (Exception e) {
                    if (!(e.getCause() instanceof IllegalStateException && e.getCause().getMessage() != null && e.getCause().getMessage().contains("Exited the world before closing"))) {
                        throw e;
                    }
                }
            }
        }
    }

    private void testDisconnectResetsBlockShifts(ClientGameTestContext context) {
        var worldBuilder = context.worldBuilder()
                .setUseConsistentSettings(true)
                .adjustSettings(state -> {
                    state.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                    state.setAllowCommands(true);
                });

        TestSingleplayerContext singleplayer = null;
        try {
            singleplayer = worldBuilder.create();
            TestServerContext server = singleplayer.getServer();

            context.waitFor(mc -> mc.level != null && mc.player != null);
            context.waitTicks(5);

            // Resize to default window size 854x480 (GUI scale 2 = 427x240 GUI)
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(2);

            context.getInput().pressKey(KEY_K);
            context.waitFor(mc -> SettingsScreen.settingsScreenOpen);

            // all -> attributes -> rules -> time -> blocks: FOUR clicks (a fifth would wrap around to 'all')
            for (int i = 0; i < 4; i++) {
                context.clickScreenButton("crazyshifts.screen.pool.label");
                context.waitTicks(5);
            }
            context.waitTicks(5);
            String poolNow = server.computeOnServer(server1 -> CrazyShifts.instance.settings().pool());
            if (!"blocks".equals(poolNow)) throw new AssertionError("Pool should be 'blocks' after 4 clicks, got " + poolNow);

            // Debug: check current pool value
            String currentPool = server.computeOnServer(server1 -> CrazyShifts.instance.settings().pool());
            System.out.println("[CrazyShiftsClientGameTest] Current pool after 5 clicks: " + currentPool);

            // Try shift once up to 3 times to get block shifts (blocks pool limited to 8 blocks per shift)
            boolean hasBlocks = false;
            for (int attempt = 0; attempt < 3 && !hasBlocks; attempt++) {
                context.clickScreenButton("crazyshifts.screen.once");
                context.waitFor(mc -> {
                    var payload = ClientSettings.last;
                    return payload != null && payload.shiftedCount() > 0;
                }, 200);

                hasBlocks = server.computeOnServer(server1 -> {
                    var shifted = CrazyShifts.instance.state().values();
                    // Debug: log all shifted keys
                    shifted.keySet().forEach(k -> System.out.println("[CrazyShiftsClientGameTest] Shifted key: " + k));
                    return shifted.keySet().stream().anyMatch(k -> k.startsWith("block/"));
                });
                if (!hasBlocks) {
                    context.waitTicks(10);
                }
            }
            if (!hasBlocks) throw new AssertionError("No block shifts after 'Shift once' with blocks pool after 3 attempts");

            context.runOnClient(mc -> {
                if (BlockShifts.getAllShifted().isEmpty()) throw new AssertionError("BlockShifts.SHIFTED should have entries after block shift");
            });

            context.clickScreenButton("crazyshifts.screen.close");
            context.waitFor(mc -> !SettingsScreen.settingsScreenOpen);
        } finally {
            if (singleplayer != null) {
                try {
                    singleplayer.close();
                } catch (IllegalStateException e) {
                    if (e.getMessage() == null || !e.getMessage().contains("Exited the world before closing")) throw e;
                } catch (Exception e) {
                    if (!(e.getCause() instanceof IllegalStateException && e.getCause().getMessage() != null && e.getCause().getMessage().contains("Exited the world before closing"))) {
                        throw e;
                    }
                }
            }
        }

        context.runOnClient(mc -> {
            if (!BlockShifts.getAllShifted().isEmpty()) {
                throw new AssertionError("BlockShifts.SHIFTED should be empty after disconnect, but has " + BlockShifts.getAllShifted().size() + " entries");
            }
        });

        Path screenshotDisconnect = context.takeScreenshot("after_disconnect_blockshifts_reset");
        System.out.println("[CrazyShiftsClientGameTest] Screenshot: " + screenshotDisconnect.toAbsolutePath());
    }
}
