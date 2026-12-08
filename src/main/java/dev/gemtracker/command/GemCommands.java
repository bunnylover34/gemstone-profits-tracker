package dev.gemtracker.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Gemstone;
import dev.gemtracker.data.NumberFormatter;
import dev.gemtracker.data.PriceFetcher;
import dev.gemtracker.data.ProfitCalculator;
import dev.gemtracker.data.ProfitCalculator.CraftComparison;
import dev.gemtracker.hud.HudEditorScreen;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * <ul>
 *   <li>{@code /tracker} – open the HUD editor</li>
 *   <li>{@code /tracker refresh} – re-fetch all 8 prices now</li>
 *   <li>{@code /tracker toggle} – show / hide the HUD</li>
 *   <li>{@code /tracker tax <percent>} – set the Bazaar tax (default 1.25)</li>
 *   <li>{@code /compare} – Fine vs Flawless breakdown in chat</li>
 * </ul>
 */
public final class GemCommands {
    private GemCommands() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(literal("tracker")
                .executes(ctx -> {
                    GemTrackerClient.openScreenNextTick(new HudEditorScreen());
                    return 1;
                })
                .then(literal("refresh").executes(ctx -> {
                    GemTrackerClient.refresh(true);
                    return 1;
                }))
                .then(literal("toggle").executes(ctx -> {
                    GemTrackerConfig cfg = GemTrackerClient.config();
                    cfg.enabled = !cfg.enabled;
                    cfg.save();
                    ctx.getSource().sendFeedback(prefix().append(Component.literal("HUD " + (cfg.enabled ? "enabled" : "disabled") + ".")
                            .withStyle(cfg.enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
                    return 1;
                }))
                .then(literal("tax").then(argument("percent", DoubleArgumentType.doubleArg(0, 10)).executes(ctx -> {
                    GemTrackerConfig cfg = GemTrackerClient.config();
                    cfg.taxPercent = DoubleArgumentType.getDouble(ctx, "percent");
                    cfg.save();
                    ctx.getSource().sendFeedback(prefix().append(Component.literal("Bazaar tax set to " + cfg.taxPercent + "%.")
                            .withStyle(ChatFormatting.GRAY)));
                    return 1;
                }))));

        dispatcher.register(literal("compare").executes(ctx -> {
            sendComparison(ctx.getSource());
            return 1;
        }));
    }

    public static MutableComponent prefix() {
        return Component.literal("[Gem Comparison] ").withStyle(ChatFormatting.LIGHT_PURPLE);
    }

    // ---------------------------------------------------------------------------------------------
    // /compare
    // ---------------------------------------------------------------------------------------------

    private static void sendComparison(FabricClientCommandSource src) {
        PriceFetcher prices = GemTrackerClient.prices();
        GemTrackerConfig cfg = GemTrackerClient.config();

        if (prices.lastSuccess() == null) {
            src.sendError(prefix().append(Component.literal(prices.isFetching()
                    ? "Prices are still loading, try again in a few seconds."
                    : "No price data yet. Run /tracker refresh.")));
            return;
        }

        src.sendFeedback(Component.literal("▬▬▬▬ Fine vs Flawless ▬▬▬▬").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
        src.sendFeedback(Component.literal(" Net coins per Fine after ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(NumberFormatter.fullFormat(cfg.taxPercent, 3) + "%").withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" tax · hover a result for details").withStyle(ChatFormatting.GRAY)));

        for (Gemstone gem : Gemstone.values()) {
            src.sendFeedback(Component.literal(gem.displayName).withStyle(gem.chatColor, ChatFormatting.BOLD)
                    .append(Component.literal("  Fine vs Flawless/80").withStyle(ChatFormatting.DARK_GRAY)));
            for (PriceMode mode : PriceMode.values()) {
                src.sendFeedback(comparisonLine(gem, mode, prices, cfg));
            }
        }

        for (PriceMode mode : PriceMode.values()) {
            ProfitCalculator.Ranking r = ProfitCalculator.rankBestRoute(prices, mode, cfg.taxPercent);
            ProfitCalculator.Entry best = r.best();
            if (best == null) continue;
            MutableComponent line = Component.literal("Best (" + (mode == PriceMode.INSTA_SELL ? "Insta" : "Offer") + "): ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(best.gem().displayName).withStyle(best.gem().chatColor))
                    .append(Component.literal(" " + NumberFormatter.coins(best.netPerFine(), cfg) + "/Fine").withStyle(ChatFormatting.GOLD));
            if (!Double.isNaN(r.leadCoins())) {
                Gemstone runnerUp = r.entries().get(1).gem();
                line.append(Component.literal(" " + NumberFormatter.signedCoins(r.leadCoins(), cfg)
                                + " (" + NumberFormatter.percent(r.leadPercent()) + ")").withStyle(ChatFormatting.GREEN))
                        .append(Component.literal(" over ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(runnerUp.displayName).withStyle(runnerUp.chatColor));
            }
            src.sendFeedback(line);
        }
    }

    private static Component comparisonLine(Gemstone gem, PriceMode mode, PriceFetcher prices, GemTrackerConfig cfg) {
        CraftComparison c = ProfitCalculator.compareCraft(prices, gem, mode, cfg.taxPercent);
        MutableComponent line = Component.literal(mode == PriceMode.INSTA_SELL ? " Insta " : " Offer ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(NumberFormatter.coins(c.finePerFine(), cfg)).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" vs ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(NumberFormatter.coins(c.flawlessPerFine(), cfg)).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" → ").withStyle(ChatFormatting.DARK_GRAY));

        if (!c.loaded()) {
            return line.append(Component.literal("missing data").withStyle(ChatFormatting.RED));
        }
        if (Math.abs(c.diffPerFine()) < 1e-9) {
            return line.append(Component.literal("Break-even").withStyle(ChatFormatting.YELLOW));
        }
        ChatFormatting color = c.craftingWins() ? ChatFormatting.GREEN : ChatFormatting.AQUA;
        Component hover = Component.literal(mode.displayName + ", net of " + NumberFormatter.fullFormat(cfg.taxPercent, 3) + "% tax\n")
                .append(Component.literal("Fine direct: " + NumberFormatter.coins(c.finePerFine(), cfg) + " each\n"))
                .append(Component.literal("Flawless ÷ 80: " + NumberFormatter.coins(c.flawlessPerFine(), cfg) + " per Fine\n"))
                .append(Component.literal("Difference per 80 Fine: " + NumberFormatter.signedCoins(c.diffPerFlawless(), cfg)));
        return line.append(Component.literal((c.craftingWins() ? "Craft " : "Fine ")
                        + NumberFormatter.signedCoins(Math.abs(c.diffPerFine()), cfg)
                        + " (" + NumberFormatter.percent(Math.abs(c.diffPercent())) + ")")
                .withStyle(s -> s.withColor(color).withHoverEvent(new HoverEvent.ShowText(hover))));
    }
}
