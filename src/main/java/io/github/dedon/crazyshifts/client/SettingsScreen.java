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
import java.util.List;

public class SettingsScreen extends Screen {
    private static final int[] INTERVAL_STEPS = ClientSettings.INTERVAL_STEPS;
    private static final double[] MADNESS_STEPS = ClientSettings.MADNESS_STEPS;
    private static final String[] POOL_VALUES = {"all", "attributes", "rules", "time", "blocks"};
    private static final String[] POOL_DISPLAY_NAMES = {
            "crazyshifts.screen.pool.display.all",
            "crazyshifts.screen.pool.display.attributes",
            "crazyshifts.screen.pool.display.rules",
            "crazyshifts.screen.pool.display.time",
            "crazyshifts.screen.pool.display.blocks"
    };
    private static final String[] POOL_DESCRIPTIONS = {
            "crazyshifts.screen.pool.desc.all",
            "crazyshifts.screen.pool.desc.attributes",
            "crazyshifts.screen.pool.desc.rules",
            "crazyshifts.screen.pool.desc.time",
            "crazyshifts.screen.pool.desc.blocks"
    };

    SettableSlider intervalSlider;
    SettableSlider perShiftSlider;
    SettableSlider madnessSlider;
    CycleButton<String> poolButton;
    CycleButton<Boolean> mobsButton;
    Button startStopButton;
    Button onceButton;
    Button resetButton;
    Button closeButton;
    StringWidget statusWidget;
    StringWidget poolDescWidget;
    StringWidget notAllowedWidget;
    StringWidget notAllowedHintWidget;
    private int closeButtonY;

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
    public static SettingsScreen currentInstance = null;

    public SettingsScreen() {
        super(Component.translatable("crazyshifts.screen.title"));
    }

    @Override
    protected void init() {
        settingsScreenOpen = true;
        currentInstance = this;
        lastAllowed = false;

        int centerX = width / 2;
        int contentWidth = Math.min(300, Math.max(200, width - 40));
        int statusWidth = width - 20;
        int descWidth = width - 20;
        int sliderHeight = 20;
        int sliderSpacing = 4;
        int lineHeight = 12;
        int buttonHeight = 20;
        int buttonSpacing = 4;
        int extraSpacing = 8;

        int numSliders = 3;
        int poolRowHeight = 20;
        int descHeight = lineHeight;
        int actionRowHeight = buttonHeight;
        int closeHeight = buttonHeight;

        int totalContentHeight = numSliders * sliderHeight
                + (numSliders - 1) * sliderSpacing
                + poolRowHeight
                + descHeight
                + actionRowHeight
                + extraSpacing
                + closeHeight;

        int availableHeight = height - 40;
        int startY;
        if (totalContentHeight <= availableHeight) {
            startY = (height - totalContentHeight) / 2;
        } else {
            int minSpacing = Math.max(2, (availableHeight - (numSliders * sliderHeight + poolRowHeight + descHeight + actionRowHeight + closeHeight)) / 4);
            startY = 20;
            sliderSpacing = minSpacing;
            extraSpacing = minSpacing;
        }

        int y = startY;

        statusWidget = new StringWidget(centerX - statusWidth / 2, y, statusWidth, lineHeight,
                Component.translatable("crazyshifts.screen.status.loading"), font);
        // Don't call setMaxWidth so getWidth() returns the allocated width for layout assertions
        addRenderableWidget(statusWidget);
        y += lineHeight + extraSpacing;

        intervalSlider = new SettableSlider(centerX - contentWidth / 2, y, contentWidth, sliderHeight,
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
                        sendSettingsUpdate();
                    }
                }
            }
        };
        addRenderableWidget(intervalSlider);
        y += sliderHeight + sliderSpacing;

        perShiftSlider = new SettableSlider(centerX - contentWidth / 2, y, contentWidth, sliderHeight,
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
                        sendSettingsUpdate();
                    }
                }
            }
        };
        addRenderableWidget(perShiftSlider);
        y += sliderHeight + sliderSpacing;

        madnessSlider = new SettableSlider(centerX - contentWidth / 2, y, contentWidth, sliderHeight,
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
                        sendSettingsUpdate();
                    }
                }
            }
        };
        addRenderableWidget(madnessSlider);
        y += sliderHeight + extraSpacing;

        int halfWidth = contentWidth / 2 - 2;
        poolButton = CycleButton.<String>builder(val -> Component.translatable("crazyshifts.screen.pool.display." + val), POOL_VALUES[0])
                .withValues(POOL_VALUES)
                .create(centerX - contentWidth / 2, y, halfWidth, poolRowHeight,
                        Component.translatable("crazyshifts.screen.pool.label"),
                        (button, value) -> {
                            lastPool = value;
                            sendSettingsUpdate();
                            updatePoolDescription();
                        });
        addRenderableWidget(poolButton);

        mobsButton = CycleButton.onOffBuilder(lastMobs)
                .create(centerX + 4, y, halfWidth, poolRowHeight,
                        Component.translatable("crazyshifts.screen.mobs"),
                        (button, value) -> {
                            lastMobs = value;
                            sendSettingsUpdate();
                        });
        addRenderableWidget(mobsButton);
        y += poolRowHeight + 2;

        poolDescWidget = new StringWidget(centerX - descWidth / 2, y, descWidth, descHeight,
                Component.translatable(POOL_DESCRIPTIONS[0]), font);
        addRenderableWidget(poolDescWidget);
        y += descHeight + extraSpacing;

        int buttonWidth = (contentWidth - buttonSpacing * 2) / 3;
        startStopButton = Button.builder(Component.translatable("crazyshifts.screen.start"), button -> {
            sendAction(lastRunning ? "stop" : "start");
        }).bounds(centerX - contentWidth / 2, y, buttonWidth, buttonHeight).build();
        addRenderableWidget(startStopButton);

        onceButton = Button.builder(Component.translatable("crazyshifts.screen.once"), button -> {
            sendAction("once");
        }).bounds(centerX - contentWidth / 2 + buttonWidth + buttonSpacing, y, buttonWidth, buttonHeight).build();
        addRenderableWidget(onceButton);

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
        }).bounds(centerX - contentWidth / 2 + 2 * (buttonWidth + buttonSpacing), y, buttonWidth, buttonHeight).build();
        addRenderableWidget(resetButton);
        y += buttonHeight + extraSpacing;

        int closeWidth = buttonWidth;
        closeButton = Button.builder(Component.translatable("crazyshifts.screen.close"), button -> {
            onClose();
        }).bounds(centerX - closeWidth / 2, y, closeWidth, buttonHeight).build();
        addRenderableWidget(closeButton);

        // Not-an-operator view: two short lines (a StringWidget does not wrap: a long text is cut with '...').
        MutableComponent notAllowedText = Component.translatable("crazyshifts.screen.not_allowed")
                .setStyle(Style.EMPTY.withColor(0xFF5555));
        notAllowedWidget = new StringWidget(centerX - contentWidth / 2, startY, contentWidth, lineHeight,
                notAllowedText, font);
        notAllowedWidget.visible = false;
        addRenderableWidget(notAllowedWidget);
        notAllowedHintWidget = new StringWidget(centerX - contentWidth / 2, startY + lineHeight + 2, contentWidth, lineHeight,
                Component.translatable("crazyshifts.screen.not_allowed_hint"), font);
        notAllowedHintWidget.visible = false;
        addRenderableWidget(notAllowedHintWidget);
        closeButtonY = closeButton.getY();

        updateWidgetsFromSettings();
        centerLine(statusWidget);
        centerLine(poolDescWidget);
        syncFromServer();
    }

    @Override
    public void tick() {
        super.tick();

        if (resetConfirmTime > 0 && System.currentTimeMillis() - resetConfirmTime >= 5000) {
            resetConfirmTime = 0;
            resetButton.setMessage(Component.translatable("crazyshifts.screen.reset"));
        }

        syncFromServer();
    }

    /** Applies the last server answer to the widgets (also at the end of init(): no frame with stale or default controls). */
    /** StringWidget has no alignment on 26.x: size the box to the text (plus margin) and centre it on the screen. */
    private void centerLine(StringWidget w) {
        if (w == null || font == null) return;
        int textWidth = font.width(w.getMessage());
        int boxWidth = Math.min(width - 4, textWidth + 16);
        w.setWidth(boxWidth);
        w.setX(width / 2 - boxWidth / 2);
    }

    private void syncFromServer() {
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
        notAllowedHintWidget.visible = show;
        if (show) {
            centerLine(notAllowedWidget);
            centerLine(notAllowedHintWidget);
        }
        // the Close button stays; in the not-allowed view it sits right under the two lines
        closeButton.setY(show ? notAllowedHintWidget.getY() + 30 : closeButtonY);
        statusWidget.visible = !show;
        intervalSlider.visible = !show;
        perShiftSlider.visible = !show;
        madnessSlider.visible = !show;
        poolButton.visible = !show;
        poolDescWidget.visible = !show;
        mobsButton.visible = !show;
        startStopButton.visible = !show;
        onceButton.visible = !show;
        resetButton.visible = !show;
        closeButton.visible = true;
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
            updatePoolDescription();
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
            centerLine(statusWidget);
        }
    }

    private void updatePoolDescription() {
        if (poolDescWidget != null) {
            int idx = Arrays.asList(POOL_VALUES).indexOf(lastPool);
            if (idx >= 0) {
                poolDescWidget.setMessage(Component.translatable(POOL_DESCRIPTIONS[idx]));
                centerLine(poolDescWidget);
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
        currentInstance = null;
        super.onClose();
    }

    @Override
    public void removed() {
        settingsScreenOpen = false;
        currentInstance = null;
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public abstract class SettableSlider extends AbstractSliderButton {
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

    public List<net.minecraft.client.gui.components.AbstractWidget> getTestWidgets() {
        return children().stream()
                .filter(w -> w instanceof net.minecraft.client.gui.components.AbstractWidget)
                .map(w -> (net.minecraft.client.gui.components.AbstractWidget) w)
                .toList();
    }
}
