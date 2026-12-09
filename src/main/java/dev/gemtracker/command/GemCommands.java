package dev.gemtracker.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Category;
import dev.gemtracker.data.Commodity;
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
 *   <li>{@code /tracker refresh} – re-fetch every price now</li>
 *   <li>{@code /tracker toggle} – show / hide the HUD</li>
 *   <li>{@code /tracker settings} – the settings screen (every toggle in one place)</li>
 *   <li>{@code /tracker counter <toggle|reset|debug|show>} – the items-per-hour counter</li>
 *   <li>{@code /tracker show <inventory|menus|always>} – where the HUD appears (default: inventory)</li>
 *   <li>{@code /tracker category <gems|metals>} – switch MF Gems / Dwarven Metals</li>
 *   <li>{@code /tracker split <0-100>} – hybrid split: % converted to the upper tier (default 50)</li>
 *   <li>{@code /tracker tax <percent>} – set the Bazaar tax (default 1.25)</li>
 *   <li>{@code /compare [gems|metals]} – lower vs upper tier breakdown in chat</li>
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
                .then(literal("settings").executes(ctx -> {
                    GemTrackerClient.openScreenNextTick(new dev.gemtracker.hud.SettingsScreen(null));
                    return 1;
                }))
                .then(literal("counter")
                        .then(literal("show")
                                .then(literal("inventory").executes(ctx -> setCounterVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.INVENTORY)))
                                .then(literal("menus").executes(ctx -> setCounterVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.MENUS)))
                                .then(literal("always").executes(ctx -> setCounterVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.ALWAYS))))
                        .then(literal("toggle").executes(ctx -> {
                            GemTrackerConfig cfg = GemTrackerClient.config();
                            cfg.counterEnabled = !cfg.counterEnabled;
                            cfg.save();
                            ctx.getSource().sendFeedback(prefix().append(Component.literal("Counter " + (cfg.counterEnabled ? "enabled" : "disabled") + ".")
                                    .withStyle(cfg.counterEnabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
                            return 1;
                        }))
                        .then(literal("reset").executes(ctx -> {
                            dev.gemtracker.track.MiningCounter.reset();
                            ctx.getSource().sendFeedback(prefix().append(Component.literal("Counter reset.").withStyle(ChatFormatting.GRAY)));
                            return 1;
                        }))
                        .then(literal("debug").executes(ctx -> {
                            boolean on = dev.gemtracker.track.MiningCounter.toggleDebug();
                            ctx.getSource().sendFeedback(prefix().append(Component.literal("Counter debug " + (on ? "on: sack messages and area changes will be printed." : "off."))
                                    .withStyle(ChatFormatting.GRAY)));
                            return 1;
                        })))
                .then(literal("show")
                        .then(literal("inventory").executes(ctx -> setVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.INVENTORY)))
                        .then(literal("menus").executes(ctx -> setVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.MENUS)))
                        .then(literal("always").executes(ctx -> setVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.ALWAYS))))
                .then(literal("category")
                        .then(literal("gems").executes(ctx -> setCategory(ctx.getSource(), Category.MF_GEMS)))
                        .then(literal("metals").executes(ctx -> setCategory(ctx.getSource(), Category.DWARVEN_METALS))))
                .then(literal("split").then(argument("percent", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
                    GemTrackerConfig cfg = GemTrackerClient.config();
                    cfg.hybridSplit = IntegerArgumentType.getInteger(ctx, "percent");
                    cfg.save();
                    ctx.getSource().sendFeedback(prefix().append(Component.literal("Hybrid split: " + (100 - cfg.hybridSplit)
                            + "% sold as-is / " + cfg.hybridSplit + "% converted to the upper tier.").withStyle(ChatFormatting.GRAY)));
                    return 1;
                })))
                .then(literal("tax").then(argument("percent", DoubleArgumentType.doubleArg(0, 10)).executes(ctx -> {
                    GemTrackerConfig cfg = GemTrackerClient.config();
                    cfg.taxPercent = DoubleArgumentType.getDouble(ctx, "percent");
                    cfg.save();
                    ctx.getSource().sendFeedback(prefix().append(Component.literal("Bazaar tax set to " + cfg.taxPercent + "%.")
                            .withStyle(ChatFormatting.GRAY)));
                    return 1;
                }))));

        dispatcher.register(literal("compare")
                .executes(ctx -> {
                    sendComparison(ctx.getSource(), GemTrackerClient.config().category);
                    return 1;
                })
                .then(literal("gems").executes(ctx -> {
                    sendComparison(ctx.getSource(), Category.MF_GEMS);
                    return 1;
                }))
                .then(literal("metals").executes(ctx -> {
                    sendComparison(ctx.getSource(), Category.DWARVEN_METALS);
                    return 1;
                })));
    }

    private static int setCategory(FabricClientCommandSource src, Category category) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        cfg.category = category;
        cfg.save();
        src.sendFeedback(prefix().append(Component.literal("Showing " + category.title + ".").withStyle(ChatFormatting.GRAY)));
        return 1;
    }

    private static int setVisibility(FabricClientCommandSource src, dev.gemtracker.hud.Visibility v) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        cfg.visibility = v;
        cfg.save();
        String where = switch (v) {
            case INVENTORY -> "only while your inventory is open";
            case MENUS -> "in your inventory and any menu (Bazaar, chests…)";
            case ALWAYS -> "all the time";
        };
        src.sendFeedback(prefix().append(Component.literal("HUD now shows " + where + ".").withStyle(ChatFormatting.GRAY)));
        return 1;
    }

    private static int setCounterVisibility(FabricClientCommandSource src, dev.gemtracker.hud.Visibility v) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        cfg.counterVisibility = v;
        cfg.save();
        src.sendFeedback(prefix().append(Component.literal("Counter now shows " + switch (v) {
            case INVENTORY -> "only while your inventory is open";
            case MENUS -> "in your inventory and any menu";
            case ALWAYS -> "all the time";
        } + ".").withStyle(ChatFormatting.GRAY)));
        return 1;
    }

    public static MutableComponent prefix() {
        return Component.literal("[Price Comparison] ").withStyle(ChatFormatting.LIGHT_PURPLE);
    }

    // ---------------------------------------------------------------------------------------------
    // /compare
    // ---------------------------------------------------------------------------------------------

    private static void sendComparison(FabricClientCommandSource src, Category category) {
        PriceFetcher prices = GemTrackerClient.prices();
        GemTrackerConfig cfg = GemTrackerClient.config();

        if (prices.lastSuccess() == null) {
            src.sendError(prefix().append(Component.literal(prices.isFetching()
                    ? "Prices are still loading, try again in a few seconds."
                    : "No price data yet. Run /tracker refresh.")));
            return;
        }

        src.sendFeedback(Component.literal("▬▬ " + category.title + " Price Comparison ▬▬").withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
        src.sendFeedback(Component.literal(" Net coins per " + category.lowName + " after ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(NumberFormatter.fullFormat(cfg.taxPercent, 3) + "%").withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" tax · hybrid = " + cfg.hybridSplit + "% " + category.highName
                        + " · hover for details").withStyle(ChatFormatting.GRAY)));

        for (Commodity item : category.commodities()) {
            src.sendFeedback(Component.literal(item.displayName).withColor(item.argb & 0xFFFFFF).withStyle(ChatFormatting.BOLD)
                    .append(Component.literal("  " + category.lowName + " vs " + category.highPerLow()).withStyle(ChatFormatting.DARK_GRAY)));
            for (PriceMode mode : PriceMode.values()) {
                src.sendFeedback(comparisonLine(item, mode, prices, cfg));
            }
        }

        for (PriceMode mode : PriceMode.values()) {
            ProfitCalculator.Ranking r = ProfitCalculator.rankBestRoute(prices, category, mode, cfg.taxPercent);
            ProfitCalculator.Entry best = r.best();
            if (best == null) continue;
            MutableComponent line = Component.literal("Best (" + (mode == PriceMode.INSTA_SELL ? "Insta" : "Offer") + "): ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(best.item().displayName).withColor(best.item().argb & 0xFFFFFF))
                    .append(Component.literal(" " + NumberFormatter.coins(best.netPerLow(), cfg) + "/" + category.lowShort).withStyle(ChatFormatting.GOLD));
            if (!Double.isNaN(r.leadCoins())) {
                Commodity runnerUp = r.entries().get(1).item();
                line.append(Component.literal(" " + NumberFormatter.signedCoins(r.leadCoins(), cfg)
                                + " (" + NumberFormatter.percent(r.leadPercent()) + ")").withStyle(ChatFormatting.GREEN))
                        .append(Component.literal(" over ").withStyle(ChatFormatting.GRAY))
                        .append(Component.literal(runnerUp.displayName).withColor(runnerUp.argb & 0xFFFFFF));
            }
            src.sendFeedback(line);
        }
    }

    private static Component comparisonLine(Commodity item, PriceMode mode, PriceFetcher prices, GemTrackerConfig cfg) {
        Category category = item.category;
        CraftComparison c = ProfitCalculator.compare(prices, item, mode, cfg.taxPercent, cfg.hybridSplit);
        MutableComponent line = Component.literal(mode == PriceMode.INSTA_SELL ? " Insta " : " Offer ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(NumberFormatter.coins(c.low(), cfg)).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" vs ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(NumberFormatter.coins(c.high(), cfg)).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" → ").withStyle(ChatFormatting.DARK_GRAY));

        if (!c.loaded()) {
            return line.append(Component.literal("missing data").withStyle(ChatFormatting.RED));
        }
        ChatFormatting color = c.convertingWins() ? ChatFormatting.GREEN : ChatFormatting.AQUA;
        Component hover = Component.literal(mode.displayName + ", net of " + NumberFormatter.fullFormat(cfg.taxPercent, 3) + "% tax\n")
                .append(Component.literal(category.lowName + " direct: " + NumberFormatter.coins(c.low(), cfg) + " each\n"))
                .append(Component.literal(category.highName + " ÷ " + category.ratio + ": " + NumberFormatter.coins(c.high(), cfg) + " per " + category.lowName + "\n"))
                .append(Component.literal("Hybrid " + (100 - cfg.hybridSplit) + "/" + cfg.hybridSplit + ": " + NumberFormatter.coins(c.hybrid(), cfg) + " per " + category.lowName + "\n"))
                .append(Component.literal("Difference per " + category.ratio + " " + category.lowName + ": "
                        + NumberFormatter.signedCoins(c.diffPerHigh(), cfg)));
        String verdict;
        if (Math.abs(c.diffPerLow()) < 1e-9) {
            verdict = "Break-even";
        } else {
            verdict = (c.convertingWins() ? category.highName + " " : category.lowName + " ")
                    + NumberFormatter.signedCoins(Math.abs(c.diffPerLow()), cfg)
                    + " (" + NumberFormatter.percent(Math.abs(c.diffPercent())) + ")";
        }
        line.append(Component.literal(verdict).withStyle(s -> s.withColor(color).withHoverEvent(new HoverEvent.ShowText(hover))));
        return line.append(Component.literal("  Hybrid " + NumberFormatter.coins(c.hybrid(), cfg)).withStyle(ChatFormatting.DARK_GRAY));
    }
}
