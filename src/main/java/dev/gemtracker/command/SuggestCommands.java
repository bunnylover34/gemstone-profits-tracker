package dev.gemtracker.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.config.GemTrackerConfig;
import dev.gemtracker.data.BazaarPrice;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Commodity;
import dev.gemtracker.data.NumberFormatter;
import dev.gemtracker.data.Tier;
import dev.gemtracker.suggest.AiSettings;
import dev.gemtracker.suggest.ElectionInfo;
import dev.gemtracker.suggest.GeminiClient;
import dev.gemtracker.suggest.PriceHistory;
import dev.gemtracker.suggest.SkyblockCalendar;
import dev.gemtracker.suggest.SuggestItems;
import dev.gemtracker.suggest.SuggestionService;
import dev.gemtracker.suggest.SuggestionService.Verdict;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * <ul>
 *   <li>{@code /suggest <item>} – sell or hold? Recent averages, peak, events and (with a key) a Gemini verdict</li>
 *   <li>{@code /api <key>} – store a free Gemini API key (client-side only, never sent to the server)</li>
 *   <li>{@code /api status | clear | model <name> | search <on|off>}</li>
 * </ul>
 */
public final class SuggestCommands {
    private static final String KEY_PAGE = "https://aistudio.google.com/apikey";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US);

    private static final SuggestionService SERVICE = new SuggestionService();
    private static AiSettings ai;

    private SuggestCommands() {
    }

    public static void init() {
        ai = AiSettings.load();
    }

    public static void shutdown() {
        SERVICE.shutdown();
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(literal("suggest")
                .executes(ctx -> {
                    ctx.getSource().sendFeedback(GemCommands.prefix().append(gray("Usage: /suggest <item>, e.g. /suggest fine_jade or /suggest refined_umber")));
                    return 1;
                })
                .then(argument("item", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(SuggestItems.SUGGESTIONS, builder))
                        .executes(ctx -> suggest(ctx.getSource(), StringArgumentType.getString(ctx, "item")))));

        dispatcher.register(literal("api")
                .executes(ctx -> status(ctx.getSource()))
                .then(literal("status").executes(ctx -> status(ctx.getSource())))
                .then(literal("clear").executes(ctx -> {
                    ai.apiKey = "";
                    ai.save();
                    ctx.getSource().sendFeedback(GemCommands.prefix().append(gray("Gemini API key removed.")));
                    return 1;
                }))
                .then(literal("model")
                        .then(argument("name", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(
                                        List.of(AiSettings.DEFAULT_MODEL, "gemini-flash-lite-latest", "gemini-pro-latest"), b))
                                .executes(ctx -> {
                                    ai.model = StringArgumentType.getString(ctx, "name");
                                    ai.save();
                                    ctx.getSource().sendFeedback(GemCommands.prefix().append(gray("Gemini model set to " + ai.model + ".")));
                                    return 1;
                                })))
                .then(literal("search")
                        .then(literal("on").executes(ctx -> setSearch(ctx.getSource(), true)))
                        .then(literal("off").executes(ctx -> setSearch(ctx.getSource(), false))))
                .then(argument("key", StringArgumentType.greedyString()).executes(ctx -> {
                    String key = StringArgumentType.getString(ctx, "key").trim();
                    if (key.contains(" ") || key.length() < 20) {
                        ctx.getSource().sendError(GemCommands.prefix().append(Component.literal(
                                "That doesn't look like a Gemini API key (they look like AIza…, ~39 characters).")));
                        return 0;
                    }
                    ai.apiKey = key;
                    ai.save();
                    ctx.getSource().sendFeedback(GemCommands.prefix().append(Component.literal("Gemini API key saved ("
                            + ai.maskedKey() + "). /suggest will now ask Gemini too.").withStyle(ChatFormatting.GREEN)));
                    return 1;
                })));
    }

    // ---------------------------------------------------------------------------------------------
    // /api
    // ---------------------------------------------------------------------------------------------

    private static int status(FabricClientCommandSource src) {
        src.sendFeedback(GemCommands.prefix().append(gray("Gemini key: ")).append(Component.literal(ai.maskedKey())
                .withStyle(ai.hasKey() ? ChatFormatting.GREEN : ChatFormatting.RED)));
        src.sendFeedback(gray("  Model: " + ai.model + " · Web search: " + (ai.webSearch ? "on" : "off")));
        if (!ai.hasKey()) src.sendFeedback(keyHint());
        return 1;
    }

    private static int setSearch(FabricClientCommandSource src, boolean on) {
        ai.webSearch = on;
        ai.save();
        src.sendFeedback(GemCommands.prefix().append(gray("Gemini web search " + (on ? "enabled" : "disabled") + ".")));
        return 1;
    }

    private static MutableComponent keyHint() {
        return gray("  Get a free key at ").append(link("aistudio.google.com/apikey", KEY_PAGE))
                .append(gray(" and run /api <key>. It's stored only in your config folder."));
    }

    // ---------------------------------------------------------------------------------------------
    // /suggest
    // ---------------------------------------------------------------------------------------------

    private static int suggest(FabricClientCommandSource src, String input) {
        String tag = SuggestItems.toTag(input);
        if (tag.isEmpty()) {
            src.sendError(GemCommands.prefix().append(Component.literal("Usage: /suggest <item>")));
            return 0;
        }
        GemTrackerConfig cfg = GemTrackerClient.config();
        double[] live = livePrices(tag);
        boolean started = SERVICE.suggest(tag, cfg.priceMode, live, ai, cfg.taxPercent, new ChatListener());
        if (!started) {
            src.sendError(GemCommands.prefix().append(Component.literal("Still working on the last /suggest, hang on.")));
            return 0;
        }
        src.sendFeedback(GemCommands.prefix().append(gray("Checking " + SuggestItems.displayName(tag) + "…")));
        return 1;
    }

    /** Current snapshot prices if the HUD already tracks this item. */
    private static double[] livePrices(String tag) {
        for (Commodity c : Commodity.values()) {
            for (Tier t : Tier.values()) {
                if (c.tag(t).equals(tag)) {
                    BazaarPrice p = GemTrackerClient.prices().get(c, t);
                    return p == null ? null : new double[]{p.sellPrice(), p.buyPrice()};
                }
            }
        }
        return null;
    }

    /** Posts the service's results to chat on the client thread. */
    private static final class ChatListener implements SuggestionService.Listener {
        @Override
        public void market(SuggestionService.Market m) {
            chat(marketLines(m));
        }

        @Override
        public void aiStarted(String model, boolean webSearch) {
            chat(List.of(gray("Asking Gemini (" + model + (webSearch ? ", with web search" : "") + ")… this can take ~20s.")
                    .withStyle(ChatFormatting.ITALIC)));
        }

        @Override
        public void ai(SuggestionService.AiVerdict v) {
            chat(aiLines(v));
        }

        @Override
        public void error(String message) {
            chat(List.of(GemCommands.prefix().append(Component.literal(message).withStyle(ChatFormatting.RED))));
        }
    }

    private static void chat(List<? extends Component> lines) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            for (Component line : lines) mc.player.sendSystemMessage(line);
        });
    }

    private static List<Component> marketLines(SuggestionService.Market m) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        PriceHistory.Stats s = m.stats();
        java.util.ArrayList<Component> out = new java.util.ArrayList<>();

        out.add(GemCommands.prefix().append(Component.literal(m.name()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                .append(gray(" · " + m.mode().displayName)));

        out.add(label("Now: ").append(Component.literal(coins(s.current(), cfg)).withStyle(ChatFormatting.WHITE))
                .append(gray(" (")).append(pct(s.vsAvg30dPercent())).append(gray(" vs 30d avg, "))
                .append(pct(s.change24hPercent())).append(gray(" 24h)"))
                .withStyle(st -> st.withHoverEvent(new HoverEvent.ShowText(Component.literal(
                        m.otherStats().mode().displayName + " now: " + coins(m.otherStats().current(), cfg)
                                + "\n30d avg: " + coins(m.otherStats().avg30d(), cfg))))));

        out.add(label("Avg: ").append(gray("24h ")).append(white(coins(s.avg24h(), cfg)))
                .append(gray(" · 7d ")).append(white(coins(s.avg7d(), cfg)))
                .append(gray(" · 30d ")).append(white(coins(s.avg30d(), cfg)))
                .append(gray(" · 90d ")).append(white(coins(s.avg90d(), cfg))));

        out.add(label("Peak: ").append(Component.literal(coins(s.peak30d().price(), cfg)).withStyle(ChatFormatting.GREEN))
                .append(gray(" " + when(s.peak30d().time(), m.now()) + " (")).append(pct(s.belowPeak30dPercent()))
                .append(gray(" now) · Low: ")).append(Component.literal(coins(s.low30d().price(), cfg)).withStyle(ChatFormatting.RED))
                .withStyle(st -> st.withHoverEvent(new HoverEvent.ShowText(Component.literal(
                        "30-day peak and low\n7d peak: " + coins(s.peak7d().price(), cfg) + " " + when(s.peak7d().time(), m.now())
                                + "\n90d peak: " + coins(s.peak90d().price(), cfg) + " " + when(s.peak90d().time(), m.now()))))));

        out.add(eventsLine(m));

        SuggestionService.QuickRead q = m.quick();
        out.add(label("Quick read: ").append(verdict(q.verdict())));
        out.add(gray("  " + q.reason()));

        if (!ai.hasKey()) {
            out.add(gray("  For the reason behind the peak and sell timing from Gemini, see ")
                    .append(Component.literal("/api").withStyle(st -> st.withColor(ChatFormatting.AQUA).withUnderlined(true)
                            .withClickEvent(new ClickEvent.SuggestCommand("/api ")))));
        }
        return out;
    }

    private static Component eventsLine(SuggestionService.Market m) {
        Instant now = m.now();
        String untilMayor = SkyblockCalendar.formatDuration(Duration.between(now, SkyblockCalendar.nextMayorChange(now)));
        ElectionInfo e = m.election();
        MutableComponent line = label("Mayor: ");
        if (e == null) {
            return line.append(gray("unavailable · next mayor in " + untilMayor));
        }
        line.append(white(e.mayor().name()));
        if (e.minister() != null) line.append(gray(" + ")).append(white(e.minister().name()));
        List<String> mining = e.activeMiningPerks();
        if (!mining.isEmpty()) line.append(Component.literal(" [Mining+]").withStyle(ChatFormatting.YELLOW));
        line.append(gray(" · next in " + untilMayor));
        ElectionInfo.Candidate leader = e.leader();
        if (leader != null) {
            line.append(gray(" (lead: ")).append(white(leader.name()))
                    .append(gray(String.format(Locale.US, " %.0f%%)", leader.votes() * 100.0 / Math.max(1, e.totalVotes()))));
        }

        StringBuilder hover = new StringBuilder("Mayor " + e.mayor().name() + ":");
        e.mayor().perks().forEach(p -> hover.append("\n • ").append(p.name()));
        if (e.minister() != null) {
            hover.append("\nMinister ").append(e.minister().name()).append(":");
            e.minister().perks().forEach(p -> hover.append("\n • ").append(p.name()));
        }
        if (!mining.isEmpty()) hover.append("\n[Mining+] Mining perks active: ").append(String.join(", ", mining));
        if (!e.candidates().isEmpty()) {
            hover.append("\n\nElection (year ").append(e.electionYear()).append("):");
            long total = Math.max(1, e.totalVotes());
            for (ElectionInfo.Candidate c : e.candidates()) {
                hover.append(String.format(Locale.US, "\n %s %.1f%%", c.name(), c.votes() * 100.0 / total));
                List<String> cm = ElectionInfo.miningPerks(c.perks());
                if (!cm.isEmpty()) hover.append(" [Mining+] ").append(String.join(", ", cm));
            }
        }
        hover.append("\n\nUpcoming:");
        for (SkyblockCalendar.Event ev : SkyblockCalendar.upcomingEvents(now)) {
            hover.append("\n ").append(ev.name()).append(ev.isActive(now) ? ": now"
                    : ": in " + SkyblockCalendar.formatDuration(Duration.between(now, ev.start())));
        }
        return line.withStyle(st -> st.withHoverEvent(new HoverEvent.ShowText(Component.literal(hover.toString()))));
    }

    private static List<Component> aiLines(SuggestionService.AiVerdict v) {
        GemTrackerConfig cfg = GemTrackerClient.config();
        java.util.ArrayList<Component> out = new java.util.ArrayList<>();
        boolean structured = !v.reasoning().isEmpty() || !v.sellWhen().isEmpty() || !v.peakReason().isEmpty();
        MutableComponent head = GemCommands.prefix().append(Component.literal("Gemini: ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        if (!structured) {
            out.add(head);
            String raw = v.rawText().length() > 1200 ? v.rawText().substring(0, 1200) + "…" : v.rawText();
            out.add(gray(raw));
        } else {
            head.append(verdict(v.verdict()));
            if (!v.confidence().isEmpty()) head.append(gray(" (" + v.confidence().toLowerCase(Locale.ROOT) + " confidence)"));
            out.add(head);
            if (!v.sellWhen().isEmpty()) out.add(label("When: ").append(white(v.sellWhen())));
            if (v.targetPrice() > 0) out.add(label("Target: ").append(white(coins(v.targetPrice(), cfg))));
            if (!v.peakReason().isEmpty()) out.add(label("Peak reason: ").append(gray(v.peakReason())));
            if (!v.reasoning().isEmpty()) out.add(label("Why: ").append(gray(v.reasoning())));
        }
        if (!v.sources().isEmpty()) {
            MutableComponent src = label("Sources: ");
            int n = 0;
            for (GeminiClient.Source s : v.sources()) {
                if (n == 4) break;
                if (n++ > 0) src.append(gray(", "));
                src.append(link(s.title(), s.uri()));
            }
            out.add(src);
        } else if (!v.searched()) {
            out.add(gray("  (answered without web search)").withStyle(ChatFormatting.ITALIC));
        }
        out.add(gray("  AI estimate, not financial advice: double-check before dumping a stack.").withStyle(ChatFormatting.ITALIC));
        return out;
    }

    // ---------------------------------------------------------------------------------------------
    // Formatting
    // ---------------------------------------------------------------------------------------------

    private static String when(Instant t, Instant now) {
        String date = WHEN.format(t.atZone(ZoneId.systemDefault()));
        long hours = Duration.between(t, now).toHours();
        String ago = hours < 1 ? "just now" : hours < 48 ? hours + "h ago" : (hours / 24) + "d ago";
        return "on " + date + ", " + ago;
    }

    private static MutableComponent verdict(Verdict v) {
        ChatFormatting color = switch (v) {
            case SELL_NOW -> ChatFormatting.GREEN;
            case SELL_LATER -> ChatFormatting.YELLOW;
            case HOLD -> ChatFormatting.GOLD;
            case NO_SIGNAL -> ChatFormatting.WHITE;
        };
        return Component.literal(v.label).withStyle(color, ChatFormatting.BOLD);
    }

    private static MutableComponent pct(double value) {
        ChatFormatting color = value > 0.05 ? ChatFormatting.GREEN : value < -0.05 ? ChatFormatting.RED : ChatFormatting.GRAY;
        return Component.literal(NumberFormatter.percent(value)).withStyle(color);
    }

    private static String coins(double value, GemTrackerConfig cfg) {
        return NumberFormatter.coins(value, cfg);
    }

    private static MutableComponent label(String text) {
        return Component.literal("  " + text).withStyle(ChatFormatting.YELLOW);
    }

    private static MutableComponent gray(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }

    private static MutableComponent white(String text) {
        return Component.literal(text).withStyle(ChatFormatting.WHITE);
    }

    private static MutableComponent link(String text, String url) {
        try {
            URI uri = URI.create(url);
            return Component.literal(text).withStyle(st -> st.withColor(ChatFormatting.AQUA).withUnderlined(true)
                    .withClickEvent(new ClickEvent.OpenUrl(uri))
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(url))));
        } catch (IllegalArgumentException e) {
            return Component.literal(text).withStyle(ChatFormatting.AQUA);
        }
    }
}
