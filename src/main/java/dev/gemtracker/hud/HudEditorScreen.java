package dev.gemtracker.hud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * {@code /tracker}: drag the HUD with the left mouse button, scroll over it to scale, right-click
 * it to reset the scale. Display toggles sit along the bottom of the screen. Everything is saved to
 * the JSON config when the screen closes.
 */
public final class HudEditorScreen extends Screen {
    private static final int BUTTON_W = 112;
    private static final int BUTTON_H = 20;
    private static final int GAP = 4;
    private static final float SCROLL_STEP = 0.1f;

    private final GemTrackerConfig cfg = GemTrackerClient.config();

    private record LabelBinding(Button button, Supplier<String> label) {
    }

    private final List<LabelBinding> labels = new ArrayList<>();
    private int buttonW = BUTTON_W;
    /** The two movable elements: the comparison panel and the items-per-hour counter. */
    private enum Target {MAIN, COUNTER, MONEY}

    private Target dragging; // null when not dragging
    private double dragOffsetX;
    private double dragOffsetY;

    // Cached each frame for hit-testing: x, y, w, h per element.
    private final int[] mainRect = new int[4];
    private final int[] counterRect = new int[4];
    private final int[] moneyRect = new int[4];

    private final Screen parent;

    public HudEditorScreen() {
        this(null);
    }

    public HudEditorScreen(Screen parent) {
        super(Component.literal("Price Comparison Editor"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        labels.clear();
        int cols = 4;
        // Shrink buttons to fit narrow GUI-scaled screens (e.g. 1680x1050 at GUI scale 4 = 420 px wide).
        buttonW = Math.min(BUTTON_W, (this.width - 8 - (cols - 1) * GAP) / cols);
        int totalW = cols * buttonW + (cols - 1) * GAP;
        int left = (this.width - totalW) / 2;
        int row3 = this.height - BUTTON_H - 6;
        int row2 = row3 - BUTTON_H - GAP;
        int row1 = row2 - BUTTON_H - GAP;
        int step = buttonW + GAP;

        toggle(left, row1, () -> cfg.category.title,
                () -> {
                    cfg.category = cfg.category.next();
                    cfg.fixBasis();
                });
        toggle(left + step, row1, () -> cfg.basis.shortLabel(cfg.category, cfg.hybridSplit),
                () -> cfg.basis = cfg.basis.next(cfg.category));
        toggle(left + 2 * step, row1, () -> cfg.priceMode.displayName,
                () -> cfg.priceMode = cfg.priceMode == PriceMode.INSTA_SELL ? PriceMode.SELL_OFFER : PriceMode.INSTA_SELL);
        toggle(left + 3 * step, row1, () -> cfg.compact ? "Compact" : "Detailed",
                () -> cfg.compact = !cfg.compact);

        // Split = share of lower-tier units converted to the upper tier. Click: +10 (wraps 100 -> 0).
        toggle(left, row2, () -> "Split: " + cfg.hybridSplit + "%",
                () -> cfg.hybridSplit = cfg.hybridSplit >= 100 ? 0 : Math.min(100, (cfg.hybridSplit / 10 + 1) * 10));
        toggle(left + step, row2, () -> cfg.shortNumbers ? "Numbers: 1.2k" : "Numbers: 1,234",
                () -> cfg.shortNumbers = !cfg.shortNumbers);
        toggle(left + 2 * step, row2, () -> "Decimals: " + cfg.decimals,
                () -> cfg.decimals = (cfg.decimals + 1) % 3);
        toggle(left + 3 * step, row2, () -> GemTrackerClient.prices().isFetching() ? "Refreshing…" : "Refresh",
                () -> GemTrackerClient.refresh(true));

        addRenderableWidget(Button.builder(Component.literal("Settings…"), b -> this.minecraft.gui.setScreen(new SettingsScreen(this)))
                .bounds(left, row3, buttonW, BUTTON_H)
                .build());
        toggle(left + 2 * step, row3, () -> "Reset",
                () -> {
                    cfg.hudX = 0.01;
                    cfg.hudY = 0.25;
                    cfg.scale = 1.0f;
                    cfg.counterX = 0.01;
                    cfg.counterY = 0.60;
                    cfg.counterScale = 1.0f;
                    cfg.moneyX = 0.01;
                    cfg.moneyY = 0.72;
                    cfg.moneyScale = 1.0f;
                });
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
                .bounds(left + 3 * step, row3, buttonW, BUTTON_H)
                .build());
    }

    /** A button whose label is re-evaluated after every click (one click can change other buttons' labels). */
    private void toggle(int x, int y, Supplier<String> label, Runnable action) {
        Button button = Button.builder(Component.literal(label.get()), b -> {
            action.run();
            refreshLabels();
        }).bounds(x, y, buttonW, BUTTON_H).build();
        labels.add(new LabelBinding(button, label));
        addRenderableWidget(button);
    }

    private void refreshLabels() {
        for (LabelBinding binding : labels) {
            binding.button().setMessage(Component.literal(binding.label().get()));
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // Light dim only (no blur) so the player can line the HUD up against the real game view.
        g.fill(0, 0, this.width, this.height, 0x60000000);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        GemHud.Layout main = GemHud.layout(this.font, cfg, GemTrackerClient.prices());
        int[] mp = GemHud.screenPosition(cfg, main, this.width, this.height);
        setRect(mainRect, mp[0], mp[1], Math.round(main.width() * cfg.scale), Math.round(main.height() * cfg.scale));
        drawBox(g, mainRect, dragging == Target.MAIN || (dragging == null && isOver(mainRect, mouseX, mouseY) && !isOver(counterRect, mouseX, mouseY)));
        GemHud.draw(g, this.font, main, mainRect[0], mainRect[1], cfg.scale);

        if (cfg.counterEnabled) {
            GemHud.Layout counter = CounterHud.layout(this.font, cfg, true);
            int[] cp = CounterHud.position(cfg, counter, this.width, this.height);
            setRect(counterRect, cp[0], cp[1], Math.round(counter.width() * cfg.counterScale), Math.round(counter.height() * cfg.counterScale));
            drawBox(g, counterRect, dragging == Target.COUNTER || (dragging == null && isOver(counterRect, mouseX, mouseY)));
            GemHud.draw(g, this.font, counter, counterRect[0], counterRect[1], cfg.counterScale);
        } else {
            setRect(counterRect, -100, -100, 0, 0);
        }

        if (cfg.moneyEnabled) {
            GemHud.Layout money = MoneyHud.layout(this.font, cfg, true);
            int[] yp = MoneyHud.position(cfg, money, this.width, this.height);
            setRect(moneyRect, yp[0], yp[1], Math.round(money.width() * cfg.moneyScale), Math.round(money.height() * cfg.moneyScale));
            drawBox(g, moneyRect, dragging == Target.MONEY || (dragging == null && targetAt(mouseX, mouseY) == Target.MONEY));
            GemHud.draw(g, this.font, money, moneyRect[0], moneyRect[1], cfg.moneyScale);
        } else {
            setRect(moneyRect, -100, -100, 0, 0);
        }

        Target t = dragging != null ? dragging : targetAt(mouseX, mouseY);
        float shown = scaleOf(t);
        String info = "Drag to move  ·  Scroll to scale (%.2fx)  ·  Right-click to reset scale".formatted(shown);
        g.centeredText(this.font, info, this.width / 2, 6, GemHud.LABEL);
        double px = switch (t == null ? Target.MAIN : t) {
            case COUNTER -> cfg.counterX;
            case MONEY -> cfg.moneyX;
            default -> cfg.hudX;
        };
        double py = switch (t == null ? Target.MAIN : t) {
            case COUNTER -> cfg.counterY;
            case MONEY -> cfg.moneyY;
            default -> cfg.hudY;
        };
        String pos2 = "%s  x %.1f%%  y %.1f%%  ·  %dx%d GUI px".formatted(
                switch (t == null ? Target.MAIN : t) {
                    case COUNTER -> "Counter";
                    case MONEY -> "Money/h";
                    default -> "Panel";
                }, px * 100, py * 100, this.width, this.height);
        g.centeredText(this.font, pos2, this.width / 2, 18, GemHud.DIM);

        super.extractRenderState(g, mouseX, mouseY, partialTick); // buttons on top
    }

    private static void setRect(int[] r, int x, int y, int w, int h) {
        r[0] = x;
        r[1] = y;
        r[2] = w;
        r[3] = h;
    }

    private static void drawBox(GuiGraphicsExtractor g, int[] r, boolean hovered) {
        g.fill(r[0] - 2, r[1] - 2, r[0] + r[2] + 2, r[1] + r[3] + 2, hovered ? 0x40FFFFFF : 0x20FFFFFF);
        g.outline(r[0] - 2, r[1] - 2, r[2] + 4, r[3] + 4, hovered ? 0xFFFFFF55 : 0xFFAAAAAA);
    }

    // ---------------------------------------------------------------------------------------------
    // Input
    // ---------------------------------------------------------------------------------------------

    private static boolean isOver(int[] r, double x, double y) {
        return x >= r[0] - 2 && x <= r[0] + r[2] + 2 && y >= r[1] - 2 && y <= r[1] + r[3] + 2;
    }

    private float scaleOf(Target t) {
        if (t == null) return cfg.scale;
        return switch (t) {
            case COUNTER -> cfg.counterScale;
            case MONEY -> cfg.moneyScale;
            default -> cfg.scale;
        };
    }

    private void setScale(Target t, float v) {
        switch (t) {
            case COUNTER -> cfg.counterScale = v;
            case MONEY -> cfg.moneyScale = v;
            default -> cfg.scale = v;
        }
    }

    /** The small elements sit on top if they overlap the panel. */
    private Target targetAt(double x, double y) {
        if (cfg.moneyEnabled && isOver(moneyRect, x, y)) return Target.MONEY;
        if (cfg.counterEnabled && isOver(counterRect, x, y)) return Target.COUNTER;
        if (isOver(mainRect, x, y)) return Target.MAIN;
        return null;
    }

    private int[] rect(Target t) {
        return switch (t) {
            case COUNTER -> counterRect;
            case MONEY -> moneyRect;
            default -> mainRect;
        };
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true; // buttons first
        Target t = targetAt(event.x(), event.y());
        if (t == null) return false;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = t;
            dragOffsetX = event.x() - rect(t)[0];
            dragOffsetY = event.y() - rect(t)[1];
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            setScale(t, 1.0f);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging != null) {
            int[] r = rect(dragging);
            double x = Math.clamp(event.x() - dragOffsetX, 0, Math.max(0, this.width - r[2]));
            double y = Math.clamp(event.y() - dragOffsetY, 0, Math.max(0, this.height - r[3]));
            // Store as a fraction of the GUI-scaled window so it survives GUI-scale / resolution changes.
            if (dragging == Target.COUNTER) {
                cfg.counterX = x / this.width;
                cfg.counterY = y / this.height;
            } else if (dragging == Target.MONEY) {
                cfg.moneyX = x / this.width;
                cfg.moneyY = y / this.height;
            } else {
                cfg.hudX = x / this.width;
                cfg.hudY = y / this.height;
            }
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging != null && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = null;
            cfg.save();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Target t = dragging != null ? dragging : targetAt(mouseX, mouseY);
        if (scrollY != 0 && t != null) {
            float current = scaleOf(t);
            float next = Math.clamp(Math.round((current + (float) Math.signum(scrollY) * SCROLL_STEP) * 10f) / 10f,
                    GemTrackerConfig.MIN_SCALE, GemTrackerConfig.MAX_SCALE);
            setScale(t, next);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        cfg.save();
        this.minecraft.gui.setScreen(parent);
    }
}
