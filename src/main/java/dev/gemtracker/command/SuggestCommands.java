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
import dev.gemtracker.suggest.AiClient;
import dev.gemtracker.suggest.Outlook;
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
 *   <li>{@code /suggest <item>} – sell or hold? Recent averages, peak, events and (with a key) a Claude or Gemini verdict</li>
 *   <li>{@code /api claude <key>} / {@code /api gemini <key>} – store an API key (client-side only, never sent to the server)</li>
 *   <li>{@code /api use <claude|gemini> | status | clear | model <name> | search <on|off>}</li>
 * </ul>
 */
public final class SuggestCommands {
    private static final String KEY_PAGE = "https://aistudio.google.com/apikey";
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US);

    private static final SuggestionService SERVICE = new SuggestionService();
    private static AiSettings ai;

    private SuggestCommands() {
    }

    public static AiSettings aiSettings() {
        return ai;
    }

    public static void init() {
        ai = AiSettings.load();
    }

    public static void shutdown() {
        SERVICE.shutdown();
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(literal("suggest")
                .then(literal("metals").executes(ctx -> overview(ctx.getSource())))
                .executes(ctx -> {
                    ctx.getSource().sendFeedback(GemCommands.prefix().append(gray("Usage: /suggest <item>, e.g. /suggest fine_jade or /suggest refined_umber. /suggest metals gives an outlook for every metal.")));
                    return 1;
                })
                .then(argument("item", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(SuggestItems.SUGGESTIONS, builder))
                        .executes(ctx -> suggest(ctx.getSource(), StringArgumentType.getString(ctx, "item")))));

        dispatcher.register(literal("api")
                .executes(ctx -> status(ctx.getSource()))
                .then(literal("status").executes(ctx -> status(ctx.getSource())))
                .then(literal("claude").then(argument("key", StringArgumentType.greedyString())
                        .executes(ctx -> setKey(ctx.getSource(), AiSettings.Provider.CLAUDE, StringArgumentType.getString(ctx, "key")))))
                .then(literal("gemini").then(argument("key", StringArgumentType.greedyString())
                        .executes(ctx -> setKey(ctx.getSource(), AiSettings.Provider.GEMINI, StringArgumentType.getString(ctx, "key")))))
                .then(literal("use")
                        .then(literal("claude").executes(ctx -> use(ctx.getSource(), AiSettings.Provider.CLAUDE)))
                        .then(literal("gemini").executes(ctx -> use(ctx.getSource(), AiSettings.Provider.GEMINI))))
                .then(literal("clear")
                        .executes(ctx -> clear(ctx.getSource(), null))
                        .then(literal("claude").executes(ctx -> clear(ctx.getSource(), AiSettings.Provider.CLAUDE)))
                        .then(literal("gemini").executes(ctx -> clear(ctx.getSource(), AiSettings.Provider.GEMINI))))
                .then(literal("model")
                        .then(argument("name", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of(
                                        "claude-sonnet-5-5", "claude-haiku-5-5", "claude-opus-5-5",
                                        AiSettings.DEFAULT_MODEL, "gemini-flash-lite-latest", "gemini-pro-latest"), b))
                                .executes(ctx -> {
                                    AiSettings.Provider p = ai.active();
                                    String name = StringArgumentType.getString(ctx, "name");
                                    ai.setModel(p, name);
                                    ai.save();
                                    ctx.getSource().sendFeedback(GemCommands.prefix().append(gray(p.displayName + " model set to " + name + ".")));
                                    return 1;
                                })))
                .then(literal("search")
                        .then(literal("on").executes(ctx -> setSearch(ctx.getSource(), true)))
                        .then(literal("off").executes(ctx -> setSearch(ctx.getSource(), false))))
                // /api <key> alone: recognise the provider from the key's prefix.
                .then(argument("key", StringArgumentType.greedyString()).executes(ctx -> {
                    String key = StringArgumentType.getString(ctx, "key").trim();
                    if (key.startsWith("sk-ant-")) return setKey(ctx.getSource(), AiSettings.Provider.CLAUDE, key);
                    if (key.startsWith("AIza")) return setKey(ctx.getSource(), AiSettings.Provider.GEMINI, key);
                    ctx.getSource().sendError(GemCommands.prefix().append(Component.literal(
                            "Couldn't tell which provider that key is for. Use /api claude <key> or /api gemini <key>.")));
                    return 0;
                })));
    }

    // ---------------------------------------------------------------------------------------------
    // /api
    // ---------------------------------------------------------------------------------------------

    private static int setKey(FabricClientCommandSource src, AiSettings.Provider p, String raw) {
        String key = raw.trim();
        if (key.contains(" ") || key.length() < 20) {
            src.sendError(GemCommands.prefix().append(Component.literal(p == AiSettings.Provider.CLAUDE
                    ? "That doesn't look like an Anthropic API key (they start with sk-ant-)."
                    : "That doesn't look like a Gemini API key (they look like AIza…, ~39 characters).")));
            return 0;
        }
        ai.setKey(p, key);
        ai.provider = p; // the key you just added is the one you want to use
        ai.save();
        src.sendFeedback(GemCommands.prefix().append(Component.literal(p.displayName + " API key saved ("
                + ai.maskedKey(p) + "). /suggest will now use " + p.displayName + ".").withStyle(ChatFormatting.GREEN)));
        return 1;
    }

    private static int use(FabricClientCommandSource src, AiSettings.Provider p) {
        ai.provider = p;
        ai.save();
        src.sendFeedback(GemCommands.prefix().append(gray("Using " + p.displayName + (ai.hasKey(p) ? "." : ", but no key is set yet: see /api status."))));
        return 1;
    }

    private static int clear(FabricClientCommandSource src, AiSettings.Provider p) {
        if (p == null || p == AiSettings.Provider.CLAUDE) ai.setKey(AiSettings.Provider.CLAUDE, "");
        if (p == null || p == AiSettings.Provider.GEMINI) ai.setKey(AiSettings.Provider.GEMINI, "");
        ai.save();
        src.sendFeedback(GemCommands.prefix().append(gray(p == null ? "All AI API keys removed." : p.displayName + " API key removed.")));
        return 1;
    }

    private static int status(FabricClientCommandSource src) {
        AiSettings.Provider active = ai.active();
        for (AiSettings.Provider p : AiSettings.Provider.values()) {
            boolean set = ai.hasKey(p);
            src.sendFeedback((p == AiSettings.Provider.CLAUDE ? GemCommands.prefix() : Component.literal(""))
                    .append(gray(p.displayName + ": ")).append(Component.literal(ai.maskedKey(p))
                            .withStyle(set ? ChatFormatting.GREEN : ChatFormatting.RED))
                    .append(gray(" · " + ai.model(p) + (set && p == active ? " · in use" : ""))));
        }
        src.sendFeedback(gray("  Web search: " + (ai.webSearch ? "on" : "off")));
        if (!ai.hasKey()) src.sendFeedback(keyHint());
        return 1;
    }

    private static int setSearch(FabricClientCommandSource src, boolean on) {
        ai.webSearch = on;
        ai.save();
        src.sendFeedback(GemCommands.prefix().append(gray("AI web search " + (on ? "enabled" : "disabled") + ".")));
        return 1;
    }

    private static MutableComponent keyHint() {
        return gray("  Claude: key from ").append(link("console.anthropic.com", "https://console.anthropic.com/settings/keys"))
                .append(gray(" → /api claude <key>. Free alternative: Gemini from "))
                .append(link("aistudio.google.com/apikey", KEY_PAGE))
                .append(gray(" → /api gemini <key>."));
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

    private static int overview(FabricClientCommandSource src) {
        java.util.List<String> tags = new java.util.ArrayList<>();
        for (Commodity c : Commodity.real()) {
            if (c.category != dev.gemtracker.data.Category.DWARVEN_METALS) continue;
            tags.add(c.tag(Tier.LOW));
            tags.add(c.tag(Tier.HIGH));
            if (c.hasKey()) tags.add(c.keyTag());
        }
        GemTrackerConfig cfg = GemTrackerClient.config();
        boolean started = SERVICE.overview(tags, cfg.priceMode, new SuggestionService.OverviewListener() {
            @Override
            public void rows(java.util.List<SuggestionService.Row> rows) {
                java.util.ArrayList<Component> out = new java.util.ArrayList<>();
                out.add(GemCommands.prefix().append(Component.literal("Metal price outlook").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                        .append(gray(" · " + cfg.priceMode.displayName)));
                for (SuggestionService.Row r : rows) {
                    MutableComponent line = label(r.name() + ": ").append(outlookTag(r.outlook()))
                            .append(gray("  " + coins(r.current(), cfg) + " (")).append(pct(r.change24h())).append(gray(" 24h, "))
                            .append(pct(r.vsAvg30d())).append(gray(" vs 30d)"));
                    out.add(line.withStyle(st -> st.withHoverEvent(new HoverEvent.ShowText(Component.literal(outlookHover(r.outlook()))))));
                }
                out.add(gray("  Hover a line for the reasons. Use /suggest <item> for the full read.").withStyle(ChatFormatting.ITALIC));
                chat(out);
            }

            @Override
            public void error(String message) {
                chat(java.util.List.of(GemCommands.prefix().append(Component.literal(message).withStyle(ChatFormatting.RED))));
            }
        });
        if (!started) {
            src.sendError(GemCommands.prefix().append(Component.literal("Still working on the last /suggest, hang on.")));
            return 0;
        }
        src.sendFeedback(GemCommands.prefix().append(gray("Checking all metals (about 10 seconds)…")));
        return 1;
    }

    private static MutableComponent outlookTag(Outlook.Direction d) {
        ChatFormatting color = switch (d) {
            case RISE -> ChatFormatting.GREEN;
            case STABLE -> ChatFormatting.WHITE;
            case DROP -> ChatFormatting.GOLD;
            case HEAVY_DROP -> ChatFormatting.RED;
        };
        return Component.literal(d.label).withStyle(color, ChatFormatting.BOLD);
    }

    private static MutableComponent outlookTag(Outlook o) {
        return outlookTag(o.direction());
    }

    private static String outlookHover(Outlook o) {
        StringBuilder sb = new StringBuilder("Outlook score " + o.score() + " (rule-based)");
        if (o.signals().isEmpty()) sb.append("\nNothing unusual: no strong signal either way.");
        for (Outlook.Signal sig : o.signals()) sb.append(sig.rise() ? "\n+ " : "\n- ").append(sig.text());
        return sb.toString();
    }

    /** Current snapshot prices if the HUD already tracks this item. */
    private static double[] livePrices(String tag) {
        for (Commodity c : Commodity.real()) {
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
        public void aiStarted(String provider, String model, boolean webSearch) {
            chat(List.of(gray("Asking " + provider + " (" + model + (webSearch ? ", with web search" : "") + ")… this can take ~20s.")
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

        Outlook o = m.outlook();
        out.add(label("Outlook: ").append(outlookTag(o)).append(gray(" (next days)"))
                .withStyle(st -> st.withHoverEvent(new HoverEvent.ShowText(Component.literal(outlookHover(o))))));
        for (Outlook.Signal sig : o.signals()) {
            out.add(Component.literal("    " + (sig.rise() ? "▲ " : "▼ ")).withStyle(sig.rise() ? ChatFormatting.GREEN : ChatFormatting.RED)
                    .append(gray(sig.text())));
        }

        SuggestionService.QuickRead q = m.quick();
        out.add(label("Quick read: ").append(verdict(q.verdict())));
        out.add(gray("  " + q.reason()));

        if (!ai.hasKey()) {
            out.add(gray("  For the reason behind the peak and sell timing from an AI, see ")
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
        MutableComponent head = GemCommands.prefix().append(Component.literal(ai.active().displayName + ": ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        if (!structured) {
            out.add(head);
            String raw = v.rawText().length() > 1200 ? v.rawText().substring(0, 1200) + "…" : v.rawText();
            out.add(gray(raw));
        } else {
            head.append(verdict(v.verdict()));
            if (!v.confidence().isEmpty()) head.append(gray(" (" + v.confidence().toLowerCase(Locale.ROOT) + " confidence)"));
            out.add(head);
            if (v.outlook() != null) {
                MutableComponent ol = label("Outlook: ").append(outlookTag(v.outlook()));
                if (!v.outlookReason().isEmpty()) ol.append(gray("  " + v.outlookReason()));
                out.add(ol);
            }
            if (!v.sellWhen().isEmpty()) out.add(label("When: ").append(white(v.sellWhen())));
            if (v.targetPrice() > 0) out.add(label("Target: ").append(white(coins(v.targetPrice(), cfg))));
            if (!v.peakReason().isEmpty()) out.add(label("Peak reason: ").append(gray(v.peakReason())));
            if (!v.reasoning().isEmpty()) out.add(label("Why: ").append(gray(v.reasoning())));
        }
        if (!v.sources().isEmpty()) {
            MutableComponent src = label("Sources: ");
            int n = 0;
            for (AiClient.Source s : v.sources()) {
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
