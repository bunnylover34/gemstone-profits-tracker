package dev.gemtracker.hud;

import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.command.SuggestCommands;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.Basis;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Category;
import dev.gemtracker.data.MoneyForm;
import dev.gemtracker.suggest.AiSettings;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * {@code /tracker settings}: every on/off switch and option in one vanilla-style screen, built from
 * the same cycle buttons the Minecraft options screens use. Three tabs keep it compact. Changes
 * apply immediately and are saved when the screen closes.
 */
public final class SettingsScreen extends Screen {
    private static final int GAP = 4;
    private static final int BUTTON_H = 20;
    private static final String[] TABS = {"Panel", "Counters", "General"};
    private static int lastTab;

    private final GemTrackerConfig cfg = GemTrackerClient.config();
    private final Screen parent;

    public SettingsScreen(Screen parent) {
        super(Component.literal("Price Comparison Settings"));
        this.parent = parent;
    }

    private int colW() {
        return Math.min(150, (this.width - 3 * GAP - 8) / 2);
    }

    private int leftX() {
        return this.width / 2 - GAP / 2 - colW();
    }

    private int rightX() {
        return this.width / 2 + GAP / 2;
    }

    private static final int TOP = 56;

    private int step() {
        return Math.clamp((this.height - TOP - 40) / 5, BUTTON_H + 2, 24);
    }

    @Override
    protected void init() {
        // ---- Tab bar
        int tabW = Math.min(100, (this.width - 2 * GAP - 8) / 3);
        int tabsX = this.width / 2 - (3 * tabW + 2 * GAP) / 2;
        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            Button tab = Button.builder(Component.literal(TABS[i]), b -> {
                        lastTab = index;
                        this.rebuildWidgets();
                    })
                    .bounds(tabsX + i * (tabW + GAP), 24, tabW, BUTTON_H).build();
            tab.active = i != lastTab; // the open tab is shown pressed in
            addRenderableWidget(tab);
        }

        switch (lastTab) {
            case 0 -> panelTab();
            case 1 -> countersTab();
            default -> generalTab();
        }

        // ---- Bottom buttons
        int by = this.height - 28;
        addRenderableWidget(Button.builder(Component.literal("Edit HUD positions…"), b ->
                        this.minecraft.gui.setScreen(parent instanceof HudEditorScreen ? parent : new HudEditorScreen(this)))
                .bounds(leftX(), by, colW(), BUTTON_H).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(rightX(), by, colW(), BUTTON_H).build());
    }

    // ---------------------------------------------------------------------------------------------
    // Tabs
    // ---------------------------------------------------------------------------------------------

    /** Left column, then right column; {@code slot} counts down each column. */
    private int x(boolean right) {
        return right ? rightX() : leftX();
    }

    private int y(int slot) {
        return TOP + slot * step();
    }

    private void panelTab() {
        add(CycleButton.onOffBuilder(cfg.enabled)
                .create(x(false), y(0), colW(), BUTTON_H, Component.literal("Panel"), (b, v) -> cfg.enabled = v));
        add(visibility(cfg.visibility, x(false), y(1), v -> cfg.visibility = v));
        add(CycleButton.builder((Category c) -> Component.literal(c.title), cfg.category)
                .withValues(Category.values())
                .create(x(false), y(2), colW(), BUTTON_H, Component.literal("Items"), (b, v) -> {
                    cfg.category = v;
                    cfg.fixBasis();
                    this.rebuildWidgets(); // the Basis choices depend on the category
                }));
        add(CycleButton.builder((Basis b) -> Component.literal(b.label(cfg.category)), cfg.basis)
                .withValues(Basis.available(cfg.category))
                .create(x(false), y(3), colW(), BUTTON_H, Component.literal("Basis"), (b, v) -> cfg.basis = v));

        add(CycleButton.builder((PriceMode m) -> Component.literal(m.displayName), cfg.priceMode)
                .withValues(PriceMode.values())
                .create(x(true), y(0), colW(), BUTTON_H, Component.literal("Price"), (b, v) -> cfg.priceMode = v));
        add(CycleButton.booleanBuilder(Component.literal("Compact"), Component.literal("Detailed"), cfg.compact)
                .create(x(true), y(1), colW(), BUTTON_H, Component.literal("Layout"), (b, v) -> cfg.compact = v));
        // Hybrid metal: -1 = Auto (your measured Umber/Tungsten split), else a fixed Umber share.
        List<Integer> mixes = new ArrayList<>();
        mixes.add(-1);
        for (int i = 0; i <= 100; i += 10) mixes.add(i);
        int current = cfg.hybridAuto ? -1 : cfg.hybridUmber;
        if (!mixes.contains(current)) mixes.add(current);
        add(CycleButton.builder((Integer v) -> Component.literal(v < 0 ? "Auto" : v + "% Umber"), current)
                .withValues(mixes)
                .create(x(true), y(2), colW(), BUTTON_H, Component.literal("Hybrid mix"), (b, v) -> {
                    cfg.hybridAuto = v < 0;
                    if (v >= 0) cfg.hybridUmber = v;
                }));
    }

    private void countersTab() {
        // Left: items-per-hour counter
        add(CycleButton.onOffBuilder(cfg.counterEnabled)
                .create(x(false), y(1), colW(), BUTTON_H, Component.literal("Counter"), (b, v) -> cfg.counterEnabled = v));
        add(visibility(cfg.counterVisibility, x(false), y(2), v -> cfg.counterVisibility = v));

        // Right: coins-per-hour line
        add(CycleButton.onOffBuilder(cfg.moneyEnabled)
                .create(x(true), y(1), colW(), BUTTON_H, Component.literal("Money/h"), (b, v) -> cfg.moneyEnabled = v));
        add(visibility(cfg.moneyVisibility, x(true), y(2), v -> cfg.moneyVisibility = v));
        add(CycleButton.builder((PriceMode m) -> Component.literal(m.displayName), cfg.moneyPrice)
                .withValues(PriceMode.values())
                .create(x(true), y(3), colW(), BUTTON_H, Component.literal("Price"), (b, v) -> cfg.moneyPrice = v));
        add(CycleButton.builder((MoneyForm f) -> Component.literal(f.displayName), cfg.moneyForm)
                .withValues(MoneyForm.values())
                .create(x(true), y(4), colW(), BUTTON_H, Component.literal("Value as"), (b, v) -> cfg.moneyForm = v));
    }

    private void generalTab() {
        add(CycleButton.booleanBuilder(Component.literal("1.2k"), Component.literal("1,234"), cfg.shortNumbers)
                .create(x(false), y(0), colW(), BUTTON_H, Component.literal("Numbers"), (b, v) -> cfg.shortNumbers = v));
        add(CycleButton.builder((Integer d) -> Component.literal(String.valueOf(d)), cfg.decimals)
                .withValues(0, 1, 2)
                .create(x(false), y(1), colW(), BUTTON_H, Component.literal("Decimals"), (b, v) -> cfg.decimals = v));
        List<Double> taxes = new ArrayList<>(List.of(1.25, 1.125, 1.0));
        if (!taxes.contains(cfg.taxPercent)) taxes.add(cfg.taxPercent);
        add(CycleButton.builder((Double t) -> Component.literal(t + "%"), cfg.taxPercent)
                .withValues(taxes)
                .create(x(false), y(2), colW(), BUTTON_H, Component.literal("Bazaar tax"), (b, v) -> cfg.taxPercent = v));
        AiSettings ai = SuggestCommands.aiSettings();
        add(CycleButton.onOffBuilder(ai.webSearch)
                .create(x(true), y(0), colW(), BUTTON_H, Component.literal("AI web search"), (b, v) -> {
                    ai.webSearch = v;
                    ai.save();
                }));
    }

    private CycleButton<Visibility> visibility(Visibility current, int x, int y, Consumer<Visibility> set) {
        return CycleButton.builder((Visibility v) -> Component.literal(v.displayName), current)
                .withValues(Visibility.values())
                .create(x, y, colW(), BUTTON_H, Component.literal("Show"), (b, v) -> set.accept(v));
    }

    private void add(AbstractWidget button) {
        addRenderableWidget(button);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);
        if (lastTab == 1) {
            g.text(this.font, Component.literal("Items per hour"), x(false), y(0) + 6, 0xFFFFFF55, true);
            g.text(this.font, Component.literal("Coins per hour"), x(true), y(0) + 6, 0xFFFFFF55, true);
        } else if (lastTab == 0) {
            g.text(this.font, Component.literal("Comparison panel"), x(false), TOP - 11, 0xFFFFFF55, true);
        }
    }

    @Override
    public void onClose() {
        cfg.save();
        this.minecraft.gui.setScreen(parent);
    }
}
