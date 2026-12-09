package io.github.dedon.crazyshifts.client;

import io.github.dedon.crazyshifts.ActionPayload;
import io.github.dedon.crazyshifts.SettingsUpdatePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.Arrays;

public class SettingsScreen extends Screen {
    private static final int[] INTERVAL_STEPS = ClientSettings.INTERVAL_STEPS;
    private static final double[] MADNESS_STEPS = ClientSettings.MADNESS_STEPS;
    private static final String[] POOL_VALUES = {"all", "attributes", "rules", "time", "blocks"};
    private static final String[] POOL_EXPLANATIONS = {
            "crazyshifts.screen.pool.all",
            "crazyshifts.screen.pool.attributes",
            "crazyshifts.screen.pool.rules",
            "crazyshifts.screen.pool.time",
            "crazyshifts.screen.pool.blocks"
    };

    private SettableSlider intervalSlider;
    private SettableSlider perShiftSlider;
    private SettableSlider madnessSlider;
    private CycleButton<String> poolButton;
    private CycleButton<Boolean> mobsButton;
    private Button startStopButton;
    private Button onceButton;
    private Button resetButton;
    private Button closeButton;
    private StringWidget statusWidget;
    private StringWidget poolExplanationWidget;
    private StringWidget notAllowedWidget;

    private boolean lastAllowed = false;
    private int lastIntervalIndex = 0;
    private int lastPerShift = 1;
    private int lastMadnessIndex = 0;
    private String lastPool = "all";
    private boolean lastMobs = true;
    private boolean lastRunning = false;
    private int lastShiftedCount = 0;

    private long resetConfirmTime = 0;

    public static boolean settingsScreenOpen = false;

    public SettingsScreen() {
        super(Component.translatable("crazyshifts.screen.title"));
    }

    @Override
    protected void init() {
        settingsScreenOpen = true;
        lastAllowed = false;

        int centerX = width / 2;
        int startY = 30;
        int lineHeight = 22;
        int sliderWidth = 250;
        int buttonWidth = 110;
        int spacing = 28;

        int y = startY;

        statusWidget = new StringWidget(centerX - sliderWidth / 2, y, sliderWidth, lineHeight,
                Component.translatable("crazyshifts.screen.status.loading"), font);
        statusWidget.setMaxWidth(sliderWidth);
        addRenderableWidget(statusWidget);
        y += spacing;

        intervalSlider = new SettableSlider(centerX - sliderWidth / 2, y, sliderWidth, lineHeight,
                Component.translatable("crazyshifts.screen.interval", ClientSettings.formatInterval(INTERVAL_STEPS[0])), 0.0) {
            @Override
            protected void updateMessage() {
                int index = (int) Math.round(value * (INTERVAL_STEPS.length - 1));
                index = Math.max(0, Math.min(INTERVAL_STEPS.length - 1, index));
                setMessage(Component.translatable("crazyshifts.screen.interval", ClientSettings.formatInterval(INTERVAL_STEPS[index])));
            }

            @Override
            protected void applyValue() {
                int index = (int) Math.round(value * (INTERVAL_STEPS.length - 1));
                index = Math.max(0, Math.min(INTERVAL_STEPS.length - 1, index));
                if (index != lastIntervalIndex) {
                    lastIntervalIndex = index;
                    if (!userDragging) {
                        sendSettingsUpdate(); // keyboard change: no release event will follow
                    }
                }
            }
        };
        addRenderableWidget(intervalSlider);
        y += spacing;

        perShiftSlider = new SettableSlider(centerX - sliderWidth / 2, y, sliderWidth, lineHeight,
                Component.translatable("crazyshifts.screen.per_shift", 1), 0.0) {
            @Override
            protected void updateMessage() {
                int val = (int) Math.round(value * 49) + 1;
                setMessage(Component.translatable("crazyshifts.screen.per_shift", val));
            }

            @Override
            protected void applyValue() {
                int val = (int) Math.round(value * 49) + 1;
                if (val != lastPerShift) {
                    lastPerShift = val;
                    if (!userDragging) {
                        sendSettingsUpdate(); // keyboard change: no release event will follow
                    }
                }
            }
        };
        addRenderableWidget(perShiftSlider);
        y += spacing;

        madnessSlider = new SettableSlider(centerX - sliderWidth / 2, y, sliderWidth, lineHeight,
                Component.translatable("crazyshifts.screen.madness", "1.0x"), 0.0) {
            @Override
            protected void updateMessage() {
                int index = (int) Math.round(value * (MADNESS_STEPS.length - 1));
                index = Math.max(0, Math.min(MADNESS_STEPS.length - 1, index));
                setMessage(Component.translatable("crazyshifts.screen.madness", String.format(java.util.Locale.ROOT, "%.1fx", MADNESS_STEPS[index])));
            }

            @Override
            protected void applyValue() {
                int index = (int) Math.round(value * (MADNESS_STEPS.length - 1));
                index = Math.max(0, Math.min(MADNESS_STEPS.length - 1, index));
                if (index != lastMadnessIndex) {
                    lastMadnessIndex = index;
                    if (!userDragging) {
                        sendSettingsUpdate(); // keyboard change: no release event will follow
                    }
                }
            }
        };
        addRenderableWidget(madnessSlider);
        y += spacing;

        poolButton = CycleButton.<String>builder(val -> Component.translatable("crazyshifts.screen.pool." + val), POOL_VALUES[0])
                .withValues(POOL_VALUES)
                .create(centerX - sliderWidth / 2, y, sliderWidth, lineHeight,
                        Component.translatable("crazyshifts.screen.pool.label"),
                        (button, value) -> {
                            lastPool = value;
                            sendSettingsUpdate();
                            updatePoolExplanation();
                        });
        addRenderableWidget(poolButton);
        y += spacing;

        poolExplanationWidget = new StringWidget(centerX - sliderWidth / 2, y, sliderWidth, lineHeight,
                Component.translatable(POOL_EXPLANATIONS[0]), font);
        poolExplanationWidget.setMaxWidth(sliderWidth);
        addRenderableWidget(poolExplanationWidget);
        y += spacing;

        mobsButton = CycleButton.onOffBuilder(lastMobs)
                .create(centerX - sliderWidth / 2, y, sliderWidth, lineHeight,
                        Component.translatable("crazyshifts.screen.mobs"),
                        (button, value) -> {
                            lastMobs = value;
                            sendSettingsUpdate();
                        });
        addRenderableWidget(mobsButton);
        y += spacing + 10;

        startStopButton = Button.builder(Component.translatable("crazyshifts.screen.start"), button -> {
            sendAction(lastRunning ? "stop" : "start");
        }).bounds(centerX - buttonWidth - 5, y, buttonWidth, lineHeight).build();
        addRenderableWidget(startStopButton);

        onceButton = Button.builder(Component.translatable("crazyshifts.screen.once"), button -> {
            sendAction("once");
        }).bounds(centerX + 5, y, buttonWidth, lineHeight).build();
        addRenderableWidget(onceButton);
        y += spacing;

        resetButton = Button.builder(Component.translatable("crazyshifts.screen.reset"), button -> {
            long now = System.currentTimeMillis();
            if (now - resetConfirmTime < 5000) {
                sendAction("reset");
                resetButton.setMessage(Component.translatable("crazyshifts.screen.reset"));
                resetConfirmTime = 0;
            } else {
                resetConfirmTime = now;
                resetButton.setMessage(Component.translatable("crazyshifts.screen.reset_confirm"));
            }
        }).bounds(centerX - buttonWidth / 2, y, buttonWidth, lineHeight).build();
        addRenderableWidget(resetButton);
        y += spacing + 5;

        closeButton = Button.builder(Component.translatable("crazyshifts.screen.close"), button -> {
            onClose();
        }).bounds(centerX - buttonWidth / 2, y, buttonWidth, lineHeight).build();
        addRenderableWidget(closeButton);

        MutableComponent notAllowedText = Component.translatable("crazyshifts.screen.not_allowed")
                .setStyle(Style.EMPTY.withColor(0xFF5555));
        notAllowedWidget = new StringWidget(centerX - sliderWidth / 2, startY, sliderWidth, lineHeight * 4,
                notAllowedText, font);
        notAllowedWidget.setMaxWidth(sliderWidth);
        notAllowedWidget.visible = false;
        addRenderableWidget(notAllowedWidget);

        updateWidgetsFromSettings();
    }

    @Override
    public void tick() {
        super.tick();

        if (resetConfirmTime > 0 && System.currentTimeMillis() - resetConfirmTime >= 5000) {
            resetConfirmTime = 0;
            resetButton.setMessage(Component.translatable("crazyshifts.screen.reset"));
        }

        ClientSettings.SettingsPayload payload = ClientSettings.last;
        if (payload != null && !anySliderDragging()) {
            boolean allowedChanged = payload.allowed() != lastAllowed;
            lastAllowed = payload.allowed();

            if (!payload.allowed()) {
                showNotAllowed(true);
                return;
            } else if (allowedChanged) {
                showNotAllowed(false);
            }

            if (payload.intervalSeconds() != INTERVAL_STEPS[lastIntervalIndex] ||
                    payload.perShift() != lastPerShift ||
                    Math.abs(payload.madness() - MADNESS_STEPS[lastMadnessIndex]) > 0.05 ||
                    !payload.pool().equals(lastPool) ||
                    payload.mobs() != lastMobs ||
                    payload.running() != lastRunning ||
                    payload.shiftedCount() != lastShiftedCount) {

                lastIntervalIndex = ClientSettings.intervalSecondsToIndex(payload.intervalSeconds());
                lastPerShift = payload.perShift();
                lastMadnessIndex = ClientSettings.madnessToIndex(payload.madness());
                lastPool = payload.pool();
                lastMobs = payload.mobs();
                lastRunning = payload.running();
                lastShiftedCount = payload.shiftedCount();

                updateWidgetsFromSettings();
            }
        }
    }

    private void showNotAllowed(boolean show) {
        notAllowedWidget.visible = show;
        statusWidget.visible = !show;
        intervalSlider.visible = !show;
        perShiftSlider.visible = !show;
        madnessSlider.visible = !show;
        poolButton.visible = !show;
        poolExplanationWidget.visible = !show;
        mobsButton.visible = !show;
        startStopButton.visible = !show;
        onceButton.visible = !show;
        resetButton.visible = !show;
        closeButton.visible = !show;
    }

    private void updateWidgetsFromSettings() {
        if (intervalSlider != null) {
            intervalSlider.setSliderValue(lastIntervalIndex / (double) (INTERVAL_STEPS.length - 1));
        }
        if (perShiftSlider != null) {
            perShiftSlider.setSliderValue((lastPerShift - 1) / 49.0);
        }
        if (madnessSlider != null) {
            madnessSlider.setSliderValue(lastMadnessIndex / (double) (MADNESS_STEPS.length - 1));
        }
        if (poolButton != null) {
            poolButton.setValue(lastPool);
            updatePoolExplanation();
        }
        if (mobsButton != null) {
            mobsButton.setValue(lastMobs);
        }
        if (startStopButton != null) {
            startStopButton.setMessage(Component.translatable(lastRunning ? "crazyshifts.screen.stop" : "crazyshifts.screen.start"));
        }
        if (statusWidget != null) {
            String statusKey = lastRunning ? "crazyshifts.screen.status.running" : "crazyshifts.screen.status.stopped";
            statusWidget.setMessage(Component.translatable(statusKey,
                    ClientSettings.formatInterval(INTERVAL_STEPS[lastIntervalIndex]), lastShiftedCount));
        }
    }

    private void updatePoolExplanation() {
        if (poolExplanationWidget != null) {
            int idx = Arrays.asList(POOL_VALUES).indexOf(lastPool);
            if (idx >= 0) {
                poolExplanationWidget.setMessage(Component.translatable(POOL_EXPLANATIONS[idx]));
            }
        }
    }

    private void sendSettingsUpdate() {
        if (!lastAllowed) return;
        SettingsUpdatePayload payload = new SettingsUpdatePayload(
                INTERVAL_STEPS[lastIntervalIndex],
                lastPerShift,
                MADNESS_STEPS[lastMadnessIndex],
                lastPool,
                lastMobs
        );
        ClientPlayNetworking.send(payload);
    }

    private void sendAction(String action) {
        if (!lastAllowed) return;
        ActionPayload payload = new ActionPayload(action);
        ClientPlayNetworking.send(payload);
    }

    @Override
    public void onClose() {
        settingsScreenOpen = false;
        super.onClose();
    }

    @Override
    public void removed() {
        settingsScreenOpen = false;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Extension of AbstractSliderButton that exposes a public setter for the slider value.
     * This allows the settings screen to update slider positions from server payloads
     * without fighting the user's drag (the value is sent on release, or at once for keyboard changes).
     */
    private abstract class SettableSlider extends AbstractSliderButton {
        /** True from the mouse press to the release: the value is sent once, on release, not on every pixel. */
        protected boolean userDragging;

        public SettableSlider(int x, int y, int width, int height, Component message, double value) {
            super(x, y, width, height, message, value);
        }

        @Override
        public void onClick(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
            userDragging = true;
            super.onClick(event, doubleClick);
        }

        @Override
        public void onRelease(net.minecraft.client.input.MouseButtonEvent event) {
            super.onRelease(event);
            if (userDragging) {
                userDragging = false;
                sendSettingsUpdate();
            }
        }

        public void setSliderValue(double value) {
            this.value = Math.max(0.0, Math.min(1.0, value));
            updateMessage();
        }
    }

    private boolean anySliderDragging() {
        return (intervalSlider != null && intervalSlider.userDragging)
                || (perShiftSlider != null && perShiftSlider.userDragging)
                || (madnessSlider != null && madnessSlider.userDragging);
    }
}
