package dev.gemtracker.hud;

import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.command.SuggestCommands;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.Basis;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Category;
import dev.gemtracker.suggest.AiSettings;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code /tracker settings}: every on/off switch and option in one vanilla-style screen, built from
 * the same cycle buttons the Minecraft options screens use. Changes apply immediately and are saved
 * when the screen closes.
 */
public final class SettingsScreen extends Screen {
    private static final int GAP = 4;
    private static final int BUTTON_H = 20;

    private final GemTrackerConfig cfg = GemTrackerClient.config();
    private final Screen parent;

    public SettingsScreen(Screen parent) {
        super(Component.literal("Price Comparison Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int colW = Math.min(150, (this.width - 3 * GAP - 8) / 2);
        int leftX = this.width / 2 - GAP / 2 - colW;
        int rightX = this.width / 2 + GAP / 2;
        int top = 42;
        int step = Math.clamp((this.height - top - 36) / 7, BUTTON_H + 2, 24);

        // ---- Comparison panel (left column)
        int row = 0;
        add(CycleButton.onOffBuilder(cfg.enabled)
                .create(leftX, y(top, step, row++), colW, BUTTON_H, Component.literal("Panel"), (b, v) -> cfg.enabled = v));
        add(visibility(cfg.visibility, leftX, y(top, step, row++), colW, v -> cfg.visibility = v));
        add(CycleButton.builder((Category c) -> Component.literal(c.title), cfg.category)
                .withValues(Category.values())
                .create(leftX, y(top, step, row++), colW, BUTTON_H, Component.literal("Items"), (b, v) -> {
                    cfg.category = v;
                    this.rebuildWidgets(); // the Basis labels depend on the category
                }));
        add(CycleButton.builder((Basis b) -> Component.literal(b.label(cfg.category, cfg.hybridSplit)), cfg.basis)
                .withValues(Basis.values())
                .create(leftX, y(top, step, row++), colW, BUTTON_H, Component.literal("Basis"), (b, v) -> cfg.basis = v));
        add(CycleButton.builder((PriceMode m) -> Component.literal(m.displayName), cfg.priceMode)
                .withValues(PriceMode.values())
                .create(leftX, y(top, step, row++), colW, BUTTON_H, Component.literal("Price"), (b, v) -> cfg.priceMode = v));
        add(CycleButton.booleanBuilder(Component.literal("Compact"), Component.literal("Detailed"), cfg.compact)
                .create(leftX, y(top, step, row++), colW, BUTTON_H, Component.literal("Layout"), (b, v) -> cfg.compact = v));
        List<Integer> splits = new ArrayList<>();
        for (int i = 0; i <= 100; i += 10) splits.add(i);
        if (!splits.contains(cfg.hybridSplit)) splits.add(cfg.hybridSplit);
        add(CycleButton.builder((Integer v) -> Component.literal(v + "% upper"), cfg.hybridSplit)
                .withValues(splits)
                .create(leftX, y(top, step, row++), colW, BUTTON_H, Component.literal("Hybrid split"), (b, v) -> {
                    cfg.hybridSplit = v;
                    this.rebuildWidgets();
                }));

        // ---- Counter + general (right column)
        row = 0;
        add(CycleButton.onOffBuilder(cfg.counterEnabled)
                .create(rightX, y(top, step, row++), colW, BUTTON_H, Component.literal("Counter"), (b, v) -> cfg.counterEnabled = v));
        add(visibility(cfg.counterVisibility, rightX, y(top, step, row++), colW, v -> cfg.counterVisibility = v));
        row++; // "General" heading goes here
        add(CycleButton.booleanBuilder(Component.literal("1.2k"), Component.literal("1,234"), cfg.shortNumbers)
                .create(rightX, y(top, step, row++), colW, BUTTON_H, Component.literal("Numbers"), (b, v) -> cfg.shortNumbers = v));
        add(CycleButton.builder((Integer d) -> Component.literal(String.valueOf(d)), cfg.decimals)
                .withValues(0, 1, 2)
                .create(rightX, y(top, step, row++), colW, BUTTON_H, Component.literal("Decimals"), (b, v) -> cfg.decimals = v));
        List<Double> taxes = new ArrayList<>(List.of(1.25, 1.125, 1.0));
        if (!taxes.contains(cfg.taxPercent)) taxes.add(cfg.taxPercent);
        add(CycleButton.builder((Double t) -> Component.literal(t + "%"), cfg.taxPercent)
                .withValues(taxes)
                .create(rightX, y(top, step, row++), colW, BUTTON_H, Component.literal("Bazaar tax"), (b, v) -> cfg.taxPercent = v));
        AiSettings ai = SuggestCommands.aiSettings();
        add(CycleButton.onOffBuilder(ai.webSearch)
                .create(rightX, y(top, step, row++), colW, BUTTON_H, Component.literal("AI web search"), (b, v) -> {
                    ai.webSearch = v;
                    ai.save();
                }));

        // ---- Bottom buttons
        int by = this.height - 28;
        int bw = Math.min(150, (this.width - 3 * GAP - 8) / 2);
        addRenderableWidget(Button.builder(Component.literal("Edit HUD positions…"), b ->
                        this.minecraft.gui.setScreen(parent instanceof HudEditorScreen ? parent : new HudEditorScreen(this)))
                .bounds(this.width / 2 - GAP / 2 - bw, by, bw, BUTTON_H).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(this.width / 2 + GAP / 2, by, bw, BUTTON_H).build());
    }

    private static int y(int top, int step, int row) {
        return top + row * step;
    }

    private CycleButton<Visibility> visibility(Visibility current, int x, int y, int w, java.util.function.Consumer<Visibility> set) {
        return CycleButton.builder((Visibility v) -> Component.literal(v.displayName), current)
                .withValues(Visibility.values())
                .create(x, y, w, BUTTON_H, Component.literal("Show"), (b, v) -> set.accept(v));
    }

    private void add(CycleButton<?> button) {
        addRenderableWidget(button);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int colW = Math.min(150, (this.width - 3 * GAP - 8) / 2);
        int leftX = this.width / 2 - GAP / 2 - colW;
        int rightX = this.width / 2 + GAP / 2;
        int top = 42;
        int step = Math.clamp((this.height - top - 36) / 7, BUTTON_H + 2, 24);
        g.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);
        g.text(this.font, Component.literal("Comparison panel"), leftX, 28, 0xFFFFFF55, true);
        g.text(this.font, Component.literal("Counter"), rightX, 28, 0xFFFFFF55, true);
        g.text(this.font, Component.literal("General"), rightX, y(top, step, 2) + 6, 0xFFFFFF55, true);
    }

    @Override
    public void onClose() {
        cfg.save();
        this.minecraft.gui.setScreen(parent);
    }
}
