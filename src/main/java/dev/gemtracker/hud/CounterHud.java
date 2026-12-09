package dev.gemtracker.hud;

import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.Commodity;
import dev.gemtracker.data.NumberFormatter;
import dev.gemtracker.track.MiningCounter;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

import static dev.gemtracker.hud.GemHud.text;

/** The clean items-per-hour counter: no title, one line per item, "[icon] 2.1k Ench Umber/h". */
public final class CounterHud {
    private CounterHud() {
    }

    public static void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        GemTrackerConfig cfg = GemTrackerClient.config();
        if (!cfg.counterEnabled || cfg.counterVisibility != Visibility.ALWAYS) return;
        if (mc.gui.screen() instanceof HudEditorScreen) return; // the editor draws its own preview
        GemHud.Layout layout = layout(mc.font, cfg, false);
        if (layout.lines().isEmpty()) return; // nothing collected yet: stay out of the way
        int[] pos = position(cfg, layout, g.guiWidth(), g.guiHeight());
        GemHud.draw(g, mc.font, layout, pos[0], pos[1], cfg.counterScale);
    }

    /** Draws the counter on top of an open inventory/menu when its visibility is set to that. */
    public static void drawOverScreen(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        GemTrackerConfig cfg = GemTrackerClient.config();
        if (!cfg.counterEnabled || !cfg.counterVisibility.showsOn(mc.gui.screen())) return;
        GemHud.Layout layout = layout(mc.font, cfg, false);
        if (layout.lines().isEmpty()) return;
        int[] pos = position(cfg, layout, g.guiWidth(), g.guiHeight());
        GemHud.draw(g, mc.font, layout, pos[0], pos[1], cfg.counterScale);
    }

    /** @param preview fill in example lines when nothing has been collected (used by the editor) */
    public static GemHud.Layout layout(Font font, GemTrackerConfig cfg, boolean preview) {
        List<GemHud.Line> lines = new ArrayList<>();
        // Everything that has been collected, regardless of which category the comparison panel shows.
        for (Commodity c : Commodity.values()) {
            if (!MiningCounter.hasData(c)) continue;
            lines.add(line(c, MiningCounter.ratePerHour(c), cfg));
        }
        if (lines.isEmpty() && preview) {
            Commodity first = cfg.category.commodities().getFirst();
            lines.add(line(first, 2_100, cfg));
        }
        return GemHud.build(font, lines);
    }

    /** "[icon] 12.3k Ench Umber/h 62%": the percentage is each metal's share of your Umber + Tungsten. */
    private static GemHud.Line line(Commodity c, double perHour, GemTrackerConfig cfg) {
        MutableComponent left = text(NumberFormatter.shortFormat(perHour, cfg.decimals) + " ", GemHud.VALUE)
                .append(text(c.category.lowShort + " " + c.displayName + "/h", c.argb));
        double umber = MiningCounter.umberShare();
        if ((c == Commodity.UMBER || c == Commodity.TUNGSTEN) && MiningCounter.hasData(Commodity.HYBRID) && !Double.isNaN(umber)) {
            double share = c == Commodity.UMBER ? umber : 1.0 - umber;
            left.append(text(" " + Math.round(share * 100) + "%", GemHud.LABEL));
        }
        return new GemHud.Line(c.icon(), left, null, 0);
    }

    public static int[] position(GemTrackerConfig cfg, GemHud.Layout layout, int screenW, int screenH) {
        int w = Math.round(layout.width() * cfg.counterScale);
        int h = Math.round(layout.height() * cfg.counterScale);
        int x = Math.clamp((int) Math.round(cfg.counterX * screenW), 0, Math.max(0, screenW - w));
        int y = Math.clamp((int) Math.round(cfg.counterY * screenH), 0, Math.max(0, screenH - h));
        return new int[]{x, y};
    }
}
