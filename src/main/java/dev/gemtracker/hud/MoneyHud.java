package dev.gemtracker.hud;

import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.NumberFormatter;
import dev.gemtracker.data.ProfitCalculator;
import dev.gemtracker.track.MiningCounter;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

import static dev.gemtracker.hud.GemHud.text;

/** The coins-per-hour line: plain white text, e.g. {@code 56.7M/h}. */
public final class MoneyHud {
    private MoneyHud() {
    }

    public static void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        GemTrackerConfig cfg = GemTrackerClient.config();
        if (!cfg.moneyEnabled || cfg.moneyVisibility != Visibility.ALWAYS) return;
        if (mc.gui.screen() instanceof HudEditorScreen) return; // the editor draws its own preview
        drawIfData(g, mc, cfg);
    }

    /** Draws the line on top of an open inventory/menu when its visibility is set to that. */
    public static void drawOverScreen(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        GemTrackerConfig cfg = GemTrackerClient.config();
        if (!cfg.moneyEnabled || !cfg.moneyVisibility.showsOn(mc.gui.screen())) return;
        drawIfData(g, mc, cfg);
    }

    private static void drawIfData(GuiGraphicsExtractor g, Minecraft mc, GemTrackerConfig cfg) {
        GemHud.Layout layout = layout(mc.font, cfg, false);
        if (layout.lines().isEmpty()) return; // nothing collected yet, or prices not loaded
        int[] pos = position(cfg, layout, g.guiWidth(), g.guiHeight());
        GemHud.draw(g, mc.font, layout, pos[0], pos[1], cfg.moneyScale);
    }

    /** Coins per hour right now, or NaN while there is nothing to value. */
    public static double perHour(GemTrackerConfig cfg) {
        boolean any = false;
        for (dev.gemtracker.data.Commodity c : dev.gemtracker.data.Commodity.values()) {
            if (MiningCounter.hasData(c)) {
                any = true;
                break;
            }
        }
        if (!any) return Double.NaN;
        double v = ProfitCalculator.moneyPerHour(GemTrackerClient.prices(), cfg.moneyForm, cfg.moneyPrice,
                cfg.taxPercent, cfg.hybridSplit, MiningCounter::ratePerHour);
        return v > 0 ? v : Double.NaN;
    }

    /** @param preview show an example value when there is no data (used by the editor) */
    public static GemHud.Layout layout(Font font, GemTrackerConfig cfg, boolean preview) {
        double value = perHour(cfg);
        if (Double.isNaN(value) && preview) value = 56_700_000;
        if (Double.isNaN(value)) return GemHud.build(font, List.of());
        String s = NumberFormatter.coins(value, cfg) + "/h";
        return GemHud.build(font, List.of(new GemHud.Line(null, text(s, GemHud.WHITE), null, 0)));
    }

    public static int[] position(GemTrackerConfig cfg, GemHud.Layout layout, int screenW, int screenH) {
        int w = Math.round(layout.width() * cfg.moneyScale);
        int h = Math.round(layout.height() * cfg.moneyScale);
        int x = Math.clamp((int) Math.round(cfg.moneyX * screenW), 0, Math.max(0, screenW - w));
        int y = Math.clamp((int) Math.round(cfg.moneyY * screenH), 0, Math.max(0, screenH - h));
        return new int[]{x, y};
    }
}
