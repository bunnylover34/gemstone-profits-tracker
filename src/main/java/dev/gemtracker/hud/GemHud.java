package dev.gemtracker.hud;

import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Basis;
import dev.gemtracker.data.Category;
import dev.gemtracker.data.Commodity;
import dev.gemtracker.data.NumberFormatter;
import dev.gemtracker.data.PriceFetcher;
import dev.gemtracker.data.ProfitCalculator;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * SkyHanni-style text HUD: no background, drop-shadowed text in the active font, gemstone
 * heads as icons. Layout is computed in unscaled GUI pixels and then drawn through a pose scale.
 */
public final class GemHud {
    // Colours modelled on SkyHanni's trackers (ARGB, alpha required by 26.x text rendering).
    public static final int TITLE = 0xFFFFFF55;   // §e
    public static final int LABEL = 0xFFAAAAAA;   // §7
    public static final int DIM = 0xFF777777;
    public static final int VALUE = 0xFFFFAA00;   // §6
    public static final int SETTING = 0xFF55FF55; // §a
    public static final int GOOD = 0xFF55FF55;
    public static final int BAD = 0xFFFF5555;
    public static final int WHITE = 0xFFFFFFFF;

    private static final int ICON_SIZE = 12;     // heads are drawn at 12px (16px item scaled 0.75)
    private static final int ICON_GAP = 2;
    private static final int COLUMN_GAP = 10;
    private static final int LINE_SPACING = 1;

    private GemHud() {
    }

    /** One HUD row: optional icon, left text, optional right-aligned value. */
    public record Line(ItemStack icon, Component left, Component right, int indent) {
        int height(Font font) {
            return Math.max(font.lineHeight, icon != null ? ICON_SIZE : 0) + LINE_SPACING;
        }
    }

    /** A computed layout; width/height are unscaled. */
    public record Layout(List<Line> lines, int width, int height) {
    }

    // ---------------------------------------------------------------------------------------------
    // Fabric HUD hook
    // ---------------------------------------------------------------------------------------------

    public static void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        GemTrackerConfig cfg = GemTrackerClient.config();
        if (!cfg.enabled) return; // F1 is handled for us: Fabric HUD layers render inside the vanilla HUD pass
        if (cfg.visibility != Visibility.ALWAYS) return; // drawn over the inventory/menu instead, see drawOverScreen
        if (mc.gui.screen() instanceof HudEditorScreen) return; // the editor draws its own preview

        Layout layout = layout(mc.font, cfg, GemTrackerClient.prices());
        int[] pos = screenPosition(cfg, layout, g.guiWidth(), g.guiHeight());
        draw(g, mc.font, layout, pos[0], pos[1], cfg.scale);
    }

    /** Draws the HUD on top of an open inventory or menu (registered per screen by the client entrypoint). */
    public static void drawOverScreen(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        GemTrackerConfig cfg = GemTrackerClient.config();
        if (!cfg.enabled || !cfg.visibility.showsOn(mc.gui.screen())) return;
        Layout layout = layout(mc.font, cfg, GemTrackerClient.prices());
        int[] pos = screenPosition(cfg, layout, g.guiWidth(), g.guiHeight());
        draw(g, mc.font, layout, pos[0], pos[1], cfg.scale);
    }

    /**
     * Converts the normalised (0–1) position to GUI pixels, clamped so the whole element stays
     * on-screen at every GUI scale / window size.
     */
    public static int[] screenPosition(GemTrackerConfig cfg, Layout layout, int screenW, int screenH) {
        int w = Math.round(layout.width() * cfg.scale);
        int h = Math.round(layout.height() * cfg.scale);
        int x = (int) Math.round(cfg.hudX * screenW);
        int y = (int) Math.round(cfg.hudY * screenH);
        x = Math.clamp(x, 0, Math.max(0, screenW - w));
        y = Math.clamp(y, 0, Math.max(0, screenH - h));
        return new int[]{x, y};
    }

    // ---------------------------------------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------------------------------------

    public static Layout layout(Font font, GemTrackerConfig cfg, PriceFetcher prices) {
        List<Line> lines = new ArrayList<>();
        Category category = cfg.category;
        Basis basis = cfg.basis.supports(category) ? cfg.basis : Basis.LOW;
        PriceMode mode = cfg.priceMode;
        double share = cfg.umberShare();
        PriceMode otherMode = mode == PriceMode.INSTA_SELL ? PriceMode.SELL_OFFER : PriceMode.INSTA_SELL;

        lines.add(new Line(null, text(category.title + " Price Comparison", TITLE).withStyle(s -> s.withBold(true)), null, 0));
        lines.add(new Line(null,
                text("Basis ", LABEL).append(bracket(basis.label(category)))
                        .append(text("  Price ", LABEL)).append(bracket(mode.displayName)),
                null, 0));

        ProfitCalculator.Ranking ranking = ProfitCalculator.rank(prices, category, basis, mode, cfg.taxPercent, share);
        ProfitCalculator.Entry best = ranking.best();
        int rank = 1;
        for (ProfitCalculator.Entry entry : ranking.entries()) {
            Commodity item = entry.item();
            boolean isBest = best != null && best.item() == item;
            MutableComponent name = text(rank + ". ", DIM).append(text(item.displayName, item.argb));
            if (item.isHybrid()) {
                name.append(text(" " + Math.round(share * 100) + "/" + Math.round((1 - share) * 100), DIM));
            }
            Component value = text(NumberFormatter.coins(entry.netPerLow(), cfg), isBest ? GOOD : VALUE);
            lines.add(new Line(item.icon(), name, value, 0));

            if (!cfg.compact) {
                // Other price mode for the current basis, then the other two bases at the current price mode.
                double otherModeValue = ProfitCalculator.netPerLow(prices, item, basis, otherMode, cfg.taxPercent, share);
                MutableComponent detail = text(otherMode == PriceMode.SELL_OFFER ? "Offer " : "Insta ", DIM)
                        .append(text(NumberFormatter.coins(otherModeValue, cfg), LABEL));
                for (Basis other : Basis.values()) {
                    if (other == basis || !other.supports(category)) continue;
                    double v = ProfitCalculator.netPerLow(prices, item, other, mode, cfg.taxPercent, share);
                    detail.append(text("  " + other.shortLabel(category) + " ", DIM))
                            .append(text(NumberFormatter.coins(v, cfg), LABEL));
                }
                lines.add(new Line(null, detail, null, ICON_SIZE + ICON_GAP));
            }
            rank++;
        }

        if (best != null && !Double.isNaN(ranking.leadCoins())) {
            lines.add(new Line(null,
                    text("Best: ", TITLE).append(text(best.item().displayName, best.item().argb)),
                    text(NumberFormatter.signedCoins(ranking.leadCoins(), cfg), GOOD)
                            .append(text(" (" + NumberFormatter.percent(ranking.leadPercent()) + ")", GOOD)),
                    0));
        }
        lines.add(new Line(null, statusLine(cfg, prices), null, 0));

        return build(font, lines);
    }

    /** Measures a list of lines. */
    static Layout build(Font font, List<Line> lines) {
        int width = 0;
        int height = 0;
        for (Line line : lines) {
            int left = line.indent() + (line.icon() != null ? ICON_SIZE + ICON_GAP : 0) + font.width(line.left());
            int right = line.right() != null ? COLUMN_GAP + font.width(line.right()) : 0;
            width = Math.max(width, left + right);
            height += line.height(font);
        }
        return new Layout(lines, width, Math.max(0, height - LINE_SPACING));
    }

    private static Component statusLine(GemTrackerConfig cfg, PriceFetcher prices) {
        Instant last = prices.lastSuccess();
        MutableComponent c;
        if (prices.isFetching() && last == null) {
            c = text("Fetching prices…", LABEL);
        } else if (last == null) {
            c = text("No data", BAD).append(text(" – /tracker refresh", DIM));
        } else {
            c = text("Updated " + ago(last), DIM);
            if (prices.isFetching()) c.append(text(" (refreshing…)", DIM));
        }
        if (!cfg.compact) c.append(text(" · per " + cfg.category.lowName + ", -" + trimTax(cfg.taxPercent) + "% tax", DIM));
        return c;
    }

    private static String trimTax(double tax) {
        return NumberFormatter.fullFormat(tax, 3);
    }

    private static String ago(Instant t) {
        long s = Math.max(0, Duration.between(t, Instant.now()).getSeconds());
        if (s < 60) return s + "s ago";
        if (s < 3600) return (s / 60) + "m ago";
        return (s / 3600) + "h " + (s % 3600 / 60) + "m ago";
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    public static void draw(GuiGraphicsExtractor g, Font font, Layout layout, int x, int y, float scale) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);

        int cy = 0;
        for (Line line : layout.lines()) {
            int h = line.height(font);
            int textY = cy + (h - LINE_SPACING - font.lineHeight) / 2 + 1;
            int cx = line.indent();
            if (line.icon() != null) {
                pose.pushMatrix();
                pose.translate(cx, cy + (h - LINE_SPACING - ICON_SIZE) / 2f);
                pose.scale(ICON_SIZE / 16f, ICON_SIZE / 16f);
                g.item(line.icon(), 0, 0);
                pose.popMatrix();
                cx += ICON_SIZE + ICON_GAP;
            }
            g.text(font, line.left(), cx, textY, WHITE, true);
            if (line.right() != null) {
                g.text(font, line.right(), layout.width() - font.width(line.right()), textY, WHITE, true);
            }
            cy += h;
        }
        pose.popMatrix();
    }

    // ---------------------------------------------------------------------------------------------

    static MutableComponent text(String s, int argb) {
        return Component.literal(s).withColor(argb & 0xFFFFFF);
    }

    private static MutableComponent bracket(String value) {
        return text("[", LABEL).append(text(value, SETTING)).append(text("]", LABEL));
    }
}
