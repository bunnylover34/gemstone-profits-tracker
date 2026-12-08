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
    private boolean dragging;
    private double dragOffsetX;
    private double dragOffsetY;

    // Cached each frame for hit-testing.
    private int hudX, hudY, hudW, hudH;

    public HudEditorScreen() {
        super(Component.literal("Price Comparison Editor"));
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
                () -> cfg.category = cfg.category.next());
        toggle(left + step, row1, () -> cfg.basis.shortLabel(cfg.category, cfg.hybridSplit),
                () -> cfg.basis = cfg.basis.next());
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

        toggle(left + step, row3, () -> cfg.visibility.buttonLabel,
                () -> cfg.visibility = cfg.visibility.next());
        toggle(left + 2 * step, row3, () -> "Reset",
                () -> {
                    cfg.hudX = 0.01;
                    cfg.hudY = 0.25;
                    cfg.scale = 1.0f;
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
        GemHud.Layout layout = GemHud.layout(this.font, cfg, GemTrackerClient.prices());
        int[] pos = GemHud.screenPosition(cfg, layout, this.width, this.height);
        hudX = pos[0];
        hudY = pos[1];
        hudW = Math.round(layout.width() * cfg.scale);
        hudH = Math.round(layout.height() * cfg.scale);

        boolean hovered = dragging || isOverHud(mouseX, mouseY);
        g.fill(hudX - 2, hudY - 2, hudX + hudW + 2, hudY + hudH + 2, hovered ? 0x40FFFFFF : 0x20FFFFFF);
        g.outline(hudX - 2, hudY - 2, hudW + 4, hudH + 4, hovered ? 0xFFFFFF55 : 0xFFAAAAAA);
        GemHud.draw(g, this.font, layout, hudX, hudY, cfg.scale);

        String info = "Drag to move  ·  Scroll to scale (%.2fx)  ·  Right-click to reset scale".formatted(cfg.scale);
        g.centeredText(this.font, info, this.width / 2, 6, GemHud.LABEL);
        String pos2 = "x %.1f%%  y %.1f%%  ·  %dx%d GUI px".formatted(cfg.hudX * 100, cfg.hudY * 100, this.width, this.height);
        g.centeredText(this.font, pos2, this.width / 2, 18, GemHud.DIM);

        super.extractRenderState(g, mouseX, mouseY, partialTick); // buttons on top
    }

    // ---------------------------------------------------------------------------------------------
    // Input
    // ---------------------------------------------------------------------------------------------

    private boolean isOverHud(double x, double y) {
        return x >= hudX - 2 && x <= hudX + hudW + 2 && y >= hudY - 2 && y <= hudY + hudH + 2;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true; // buttons first
        if (!isOverHud(event.x(), event.y())) return false;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = true;
            dragOffsetX = event.x() - hudX;
            dragOffsetY = event.y() - hudY;
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            cfg.scale = 1.0f;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging) {
            double x = Math.clamp(event.x() - dragOffsetX, 0, Math.max(0, this.width - hudW));
            double y = Math.clamp(event.y() - dragOffsetY, 0, Math.max(0, this.height - hudH));
            // Store as a fraction of the GUI-scaled window so it survives GUI-scale / resolution changes.
            cfg.hudX = x / this.width;
            cfg.hudY = y / this.height;
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            dragging = false;
            cfg.save();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0 && (dragging || isOverHud(mouseX, mouseY))) {
            float next = cfg.scale + (float) Math.signum(scrollY) * SCROLL_STEP;
            cfg.scale = Math.clamp(Math.round(next * 10f) / 10f, GemTrackerConfig.MIN_SCALE, GemTrackerConfig.MAX_SCALE);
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
        super.onClose();
    }
}
