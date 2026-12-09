package dev.gemtracker.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.BazaarPrice;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * <ul>
 *   <li>{@code /tracker} – open the HUD editor</li>
 *   <li>{@code /tracker refresh} – re-fetch every price now</li>
 *   <li>{@code /tracker toggle} – show / hide the HUD</li>
 *   <li>{@code /tracker settings} – the settings screen (every toggle in one place)</li>
 *   <li>{@code /tracker money <toggle|form|price|show>} – the coins-per-hour line</li>
 *   <li>{@code /tracker counter <toggle|reset|debug|show>} – the items-per-hour counter</li>
 *   <li>{@code /tracker show <inventory|menus|always>} – where the HUD appears (default: inventory)</li>
 *   <li>{@code /tracker category <gems|metals>} – switch MF Gems / Dwarven Metals</li>
 *   <li>{@code /tracker hybrid <auto|0-100>} – Umber share of the Hybrid metal (default: your measured split)</li>
 *   <li>{@code /resetrates} – clear the saved per-hour averages</li>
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
                .then(literal("money")
                        .then(literal("toggle").executes(ctx -> {
                            GemTrackerConfig cfg = GemTrackerClient.config();
                            cfg.moneyEnabled = !cfg.moneyEnabled;
                            cfg.save();
                            ctx.getSource().sendFeedback(prefix().append(Component.literal("Money/h " + (cfg.moneyEnabled ? "enabled" : "disabled") + ".")
                                    .withStyle(cfg.moneyEnabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
                            return 1;
                        }))
                        .then(literal("form")
                                .then(literal("enchanted").executes(ctx -> setMoneyForm(ctx.getSource(), dev.gemtracker.data.MoneyForm.ENCHANTED)))
                                .then(literal("refined").executes(ctx -> setMoneyForm(ctx.getSource(), dev.gemtracker.data.MoneyForm.REFINED)))
                                .then(literal("keys").executes(ctx -> setMoneyForm(ctx.getSource(), dev.gemtracker.data.MoneyForm.KEYS))))
                        .then(literal("price")
                                .then(literal("insta").executes(ctx -> setMoneyPrice(ctx.getSource(), PriceMode.INSTA_SELL)))
                                .then(literal("offer").executes(ctx -> setMoneyPrice(ctx.getSource(), PriceMode.SELL_OFFER))))
                        .then(literal("show")
                                .then(literal("inventory").executes(ctx -> setMoneyVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.INVENTORY)))
                                .then(literal("menus").executes(ctx -> setMoneyVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.MENUS)))
                                .then(literal("always").executes(ctx -> setMoneyVisibility(ctx.getSource(), dev.gemtracker.hud.Visibility.ALWAYS)))))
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
                            ctx.getSource().sendFeedback(prefix().append(Component.literal("Saved averages cleared (same as /resetrates).").withStyle(ChatFormatting.GRAY)));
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
                .then(literal("hybrid")
                        .then(literal("auto").executes(ctx -> {
                            GemTrackerConfig cfg = GemTrackerClient.config();
                            cfg.hybridAuto = true;
                            cfg.save();
                            ctx.getSource().sendFeedback(prefix().append(Component.literal("Hybrid now follows the Umber/Tungsten split you actually mine.")
                                    .withStyle(ChatFormatting.GRAY)));
                            return 1;
                        }))
                        .then(argument("umberPercent", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
                            GemTrackerConfig cfg = GemTrackerClient.config();
                            cfg.hybridAuto = false;
                            cfg.hybridUmber = IntegerArgumentType.getInteger(ctx, "umberPercent");
                            cfg.save();
                            ctx.getSource().sendFeedback(prefix().append(Component.literal("Hybrid is fixed at " + cfg.hybridUmber + "% Umber / "
                                    + (100 - cfg.hybridUmber) + "% Tungsten.").withStyle(ChatFormatting.GRAY)));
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

        dispatcher.register(literal("resetrates").executes(ctx -> {
            dev.gemtracker.track.MiningCounter.reset();
            ctx.getSource().sendFeedback(prefix().append(Component.literal(
                    "Saved averages cleared. Rates start fresh from your next drop.").withStyle(ChatFormatting.GRAY)));
            return 1;
        }));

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

    private static int setMoneyForm(FabricClientCommandSource src, dev.gemtracker.data.MoneyForm form) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        cfg.moneyForm = form;
        cfg.save();
        src.sendFeedback(prefix().append(Component.literal("Money/h now values your items as " + form.displayName
                + (form == dev.gemtracker.data.MoneyForm.KEYS ? " (metals only; gems stay as Fine)." : ".")).withStyle(ChatFormatting.GRAY)));
        return 1;
    }

    private static int setMoneyPrice(FabricClientCommandSource src, PriceMode mode) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        cfg.moneyPrice = mode;
        cfg.save();
        src.sendFeedback(prefix().append(Component.literal("Money/h now uses " + mode.displayName + " prices.").withStyle(ChatFormatting.GRAY)));
        return 1;
    }

    private static int setMoneyVisibility(FabricClientCommandSource src, dev.gemtracker.hud.Visibility v) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        cfg.moneyVisibility = v;
        cfg.save();
        src.sendFeedback(prefix().append(Component.literal("Money/h now shows " + switch (v) {
            case INVENTORY -> "only while your inventory is open";
            case MENUS -> "in your inventory and any menu";
            case ALWAYS -> "all the time";
        } + ".").withStyle(ChatFormatting.GRAY)));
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
                .append(Component.literal(" tax" + (category == Category.DWARVEN_METALS
                        ? " · Hybrid = " + Math.round(cfg.umberShare() * 100) + "% Umber / " + Math.round((1 - cfg.umberShare()) * 100) + "% Tungsten" : "")
                        + " · hover for details").withStyle(ChatFormatting.GRAY)));

        for (Commodity item : category.commodities()) {
            src.sendFeedback(Component.literal(item.displayName).withColor(item.argb & 0xFFFFFF).withStyle(ChatFormatting.BOLD)
                    .append(Component.literal("  " + category.lowName + " vs " + category.highPerLow() + (category == Category.DWARVEN_METALS ? " vs Keys" : "")).withStyle(ChatFormatting.DARK_GRAY)));
            for (PriceMode mode : PriceMode.values()) {
                src.sendFeedback(comparisonLine(item, mode, prices, cfg));
            }
        }

        for (PriceMode mode : PriceMode.values()) {
            ProfitCalculator.Ranking r = ProfitCalculator.rankBestRoute(prices, category, mode, cfg.taxPercent, cfg.umberShare());
            ProfitCalculator.Entry best = r.best();
            if (best == null) continue;
            MutableComponent line = Component.literal("Best (" + (mode == PriceMode.INSTA_SELL ? "Insta" : "Offer") + "): ").withStyle(ChatFormatting.YELLOW)
                    .append(Component.literal(best.item().displayName).withColor(best.item().argb & 0xFFFFFF))
                    .append(Component.literal(" " + NumberFormatter.coins(best.netPerLow(), cfg) + "/" + category.lowShort).withStyle(ChatFormatting.GOLD));
            if (!Double.isNaN(r.leadCoins())) {
                Commodity runnerUp = r.runnerUp();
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
        CraftComparison c = ProfitCalculator.compare(prices, item, mode, cfg.taxPercent, cfg.umberShare());
        boolean withKeys = category == Category.DWARVEN_METALS;
        MutableComponent line = Component.literal(mode == PriceMode.INSTA_SELL ? " Insta " : " Offer ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(NumberFormatter.coins(c.low(), cfg)).withStyle(ChatFormatting.GOLD))
                .append(Component.literal(" vs ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(NumberFormatter.coins(c.high(), cfg)).withStyle(ChatFormatting.GOLD));
        if (withKeys) {
            line.append(Component.literal(" vs ").withStyle(ChatFormatting.DARK_GRAY))
                    .append(Component.literal(c.hasKeys() ? NumberFormatter.coins(c.keys(), cfg) : "…").withStyle(ChatFormatting.GOLD));
        }
        line.append(Component.literal(" → ").withStyle(ChatFormatting.DARK_GRAY));

        if (!c.loaded()) {
            return line.append(Component.literal("missing data").withStyle(ChatFormatting.RED));
        }

        // Rank the routes available for this item: lower tier, upper tier and (metals) keys.
        record Route(String name, double value) {
        }
        List<Route> routes = new ArrayList<>();
        routes.add(new Route(category.lowName, c.low()));
        routes.add(new Route(category.highName, c.high()));
        if (withKeys && c.hasKeys()) routes.add(new Route("Keys", c.keys()));
        routes.sort(Comparator.comparingDouble((Route r) -> -r.value()));
        Route best = routes.get(0);
        Route second = routes.get(1);
        double lead = best.value() - second.value();

        ChatFormatting color = best.name().equals(category.lowName) ? ChatFormatting.AQUA : ChatFormatting.GREEN;
        MutableComponent hover = Component.literal(mode.displayName + ", net of " + NumberFormatter.fullFormat(cfg.taxPercent, 3) + "% tax\n")
                .append(Component.literal(category.lowName + " direct: " + NumberFormatter.coins(c.low(), cfg) + " each\n"))
                .append(Component.literal(category.highName + " ÷ " + category.ratio + ": " + NumberFormatter.coins(c.high(), cfg) + " per " + category.lowName + "\n"));
        if (withKeys) {
            BazaarPrice key = item.hasKey() ? prices.get(item.keyTag()) : null;
            BazaarPrice handle = prices.get(Commodity.HANDLE_TAG);
            hover.append(Component.literal("Keys: " + (c.hasKeys() ? NumberFormatter.coins(c.keys(), cfg) : "no data") + " per " + category.lowName
                    + "\n  (" + (key == null ? "?" : NumberFormatter.coins(key.get(mode), cfg)) + " per key after tax, minus a "
                    + (handle == null ? "?" : NumberFormatter.coins(handle.buyPrice(), cfg)) + " Bejeweled Handle, ÷ "
                    + Commodity.KEY_ENCHANTED + " " + category.lowName + ")\n"));
        }
        if (item.isHybrid()) {
            hover.append(Component.literal("Blend of Umber and Tungsten at " + Math.round(cfg.umberShare() * 100) + "% / "
                    + Math.round((1 - cfg.umberShare()) * 100) + "%\n"));
        }
        hover.append(Component.literal("Best over next: " + NumberFormatter.signedCoins(lead, cfg) + " per " + category.lowName));

        String verdict;
        if (Math.abs(lead) < 1e-9) {
            verdict = "Break-even";
        } else {
            double pct = second.value() > 0 ? lead / second.value() * 100.0 : Double.NaN;
            verdict = best.name() + " " + NumberFormatter.signedCoins(lead, cfg) + " (" + NumberFormatter.percent(pct) + ")";
        }
        line.append(Component.literal(verdict).withStyle(s -> s.withColor(color).withHoverEvent(new HoverEvent.ShowText(hover))));
        return line;
    }
}
