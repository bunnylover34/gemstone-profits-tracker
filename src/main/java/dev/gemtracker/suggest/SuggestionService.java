package dev.gemtracker.suggest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.data.BazaarPrice.PriceMode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs {@code /suggest}: price history (Coflnet) + mayor/election (Hypixel) + calendar, a local
 * rule-based read, and optionally a Claude or Gemini verdict. Everything runs on one background thread and
 * only one suggestion is processed at a time.
 */
public final class SuggestionService {
    private static final String HISTORY_WEEK = "https://sky.coflnet.com/api/bazaar/%s/history/week";
    private static final String HISTORY_RANGE = "https://sky.coflnet.com/api/bazaar/%s/history?start=%s&end=%s";
    private static final String ELECTION = "https://api.hypixel.net/v2/resources/skyblock/election";
    private static final Duration CACHE_TTL = Duration.ofMinutes(10);
    private static final String USER_AGENT = "MiningPriceComparison/1.2 (Fabric mod)";

    public enum Verdict {
        SELL_NOW("SELL NOW"), SELL_LATER("SELL LATER"), HOLD("HOLD"), NO_SIGNAL("NO STRONG SIGNAL");

        public final String label;

        Verdict(String label) {
            this.label = label;
        }

        static Verdict parse(String s) {
            String u = s == null ? "" : s.toUpperCase(Locale.ROOT).replace('_', ' ').trim();
            if (u.startsWith("SELL NOW") || u.equals("SELL")) return SELL_NOW;
            if (u.startsWith("SELL LATER") || u.startsWith("WAIT")) return SELL_LATER;
            if (u.startsWith("HOLD")) return HOLD;
            return NO_SIGNAL;
        }
    }

    /** The rule-based read that works without an API key. */
    public record QuickRead(Verdict verdict, String reason) {
    }

    /** Market data gathered for one item. */
    public record Market(String tag, String name, PriceMode mode, PriceHistory history, PriceHistory.Stats stats,
                         PriceHistory.Stats otherStats, ElectionInfo election, String electionError,
                         Instant now, QuickRead quick, Outlook outlook) {
    }

    /** The AI's structured answer (fields may be empty if it didn't follow the format). */
    public record AiVerdict(Verdict verdict, String sellWhen, String peakReason, String reasoning,
                            String confidence, double targetPrice, Outlook.Direction outlook, String outlookReason, String rawText,
                            List<AiClient.Source> sources, boolean searched) {
    }

    /** Callbacks run on the background thread; the caller hops to the client thread. */
    public interface Listener {
        void market(Market market);

        void aiStarted(String provider, String model, boolean webSearch);

        void ai(AiVerdict verdict);

        void error(String message);
    }

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GemTracker-Suggest");
        t.setDaemon(true);
        return t;
    });
    private final Map<AiSettings.Provider, AiClient> clients = Map.of(
            AiSettings.Provider.CLAUDE, new ClaudeClient(),
            AiSettings.Provider.GEMINI, new GeminiClient());
    private final AtomicBoolean busy = new AtomicBoolean(false);

    private record Cached<T>(T value, Instant at) {
        boolean fresh() {
            return Instant.now().isBefore(at.plus(CACHE_TTL));
        }
    }

    private final Map<String, Cached<PriceHistory>> historyCache = new ConcurrentHashMap<>();
    private volatile Cached<ElectionInfo> electionCache;
    private volatile long lastRequestMillis;

    public boolean isBusy() {
        return busy.get();
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    /**
     * @param livePrices current snapshot prices (insta-sell, sell offer) if the HUD tracks this item, else null
     * @return false if a suggestion is already being worked on
     */
    public boolean suggest(String tag, PriceMode mode, double[] livePrices, AiSettings ai, double taxPercent, Listener listener) {
        if (!busy.compareAndSet(false, true)) return false;
        executor.execute(() -> {
            try {
                run(tag, mode, livePrices, ai, taxPercent, listener);
            } catch (Exception e) {
                GemTrackerClient.LOGGER.warn("[Price Comparison] /suggest {} failed", tag, e);
                listener.error(e.getMessage() == null ? e.toString() : e.getMessage());
            } finally {
                busy.set(false);
            }
        });
        return true;
    }

    /** One compact line per item for {@code /suggest metals}. Runs sequentially on the background thread. */
    public record Row(String tag, String name, Outlook outlook, double current, double change24h, double vsAvg30d) {
    }

    public interface OverviewListener {
        void rows(List<Row> rows);

        void error(String message);
    }

    public boolean overview(List<String> tags, PriceMode mode, OverviewListener listener) {
        if (!busy.compareAndSet(false, true)) return false;
        executor.execute(() -> {
            try {
                Instant now = Instant.now();
                ElectionInfo election = null;
                try {
                    election = election();
                } catch (Exception e) {
                    GemTrackerClient.LOGGER.warn("[Price Comparison] Election fetch failed", e);
                }
                List<Row> rows = new ArrayList<>();
                for (String tag : tags) {
                    PriceHistory h = history(tag);
                    if (h.isEmpty()) continue;
                    PriceHistory.Stats st = h.stats(mode, 0, now);
                    rows.add(new Row(tag, SuggestItems.displayName(tag), Outlook.compute(st, h, election, now),
                            st.current(), st.change24hPercent(), st.vsAvg30dPercent()));
                }
                listener.rows(rows);
            } catch (Exception e) {
                GemTrackerClient.LOGGER.warn("[Price Comparison] /suggest overview failed", e);
                listener.error(e.getMessage() == null ? e.toString() : e.getMessage());
            } finally {
                busy.set(false);
            }
        });
        return true;
    }

    private void run(String tag, PriceMode mode, double[] livePrices, AiSettings ai, double taxPercent, Listener listener) throws Exception {
        Instant now = Instant.now();
        PriceHistory history = history(tag);
        if (history.isEmpty()) {
            listener.error("Coflnet has no Bazaar history for " + tag + ".");
            return;
        }

        ElectionInfo election = null;
        String electionError = null;
        try {
            election = election();
        } catch (Exception e) {
            electionError = e.getMessage();
            GemTrackerClient.LOGGER.warn("[Price Comparison] Election fetch failed", e);
        }

        PriceMode other = mode == PriceMode.INSTA_SELL ? PriceMode.SELL_OFFER : PriceMode.INSTA_SELL;
        double live = livePrices == null ? 0 : livePrices[mode == PriceMode.INSTA_SELL ? 0 : 1];
        double liveOther = livePrices == null ? 0 : livePrices[other == PriceMode.INSTA_SELL ? 0 : 1];
        PriceHistory.Stats stats = history.stats(mode, live, now);
        PriceHistory.Stats otherStats = history.stats(other, liveOther, now);

        QuickRead quick = quickRead(stats, election, now);
        Market market = new Market(tag, SuggestItems.displayName(tag), mode, history, stats, otherStats,
                election, electionError, now, quick, Outlook.compute(stats, history, election, now));
        listener.market(market);

        if (ai == null || !ai.hasKey()) return;
        AiSettings.Provider provider = ai.active();
        listener.aiStarted(provider.displayName, ai.model(provider), ai.webSearch);
        AiClient.Reply reply;
        try {
            reply = clients.get(provider).generate(ai.key(provider), ai.model(provider), buildPrompt(market, taxPercent), ai.webSearch);
        } catch (AiClient.AiException e) {
            listener.error(e.getMessage());
            return;
        } catch (java.io.IOException e) {
            GemTrackerClient.LOGGER.warn("[Price Comparison] AI request failed", e);
            listener.error("Couldn't reach " + provider.displayName + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            return;
        }
        listener.ai(parseAi(reply));
    }

    // ---------------------------------------------------------------------------------------------
    // Data
    // ---------------------------------------------------------------------------------------------

    private PriceHistory history(String tag) throws Exception {
        Cached<PriceHistory> cached = historyCache.get(tag);
        if (cached != null && cached.fresh()) return cached.value();

        List<PriceHistory.Point> week = PriceHistory.parse(get(HISTORY_WEEK.formatted(tag), "Coflnet"));
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String end = today.plusDays(1).atStartOfDay().format(f);
        String start = today.minusDays(90).atStartOfDay().format(f);
        List<PriceHistory.Point> daily = PriceHistory.parse(get(HISTORY_RANGE.formatted(tag, start, end), "Coflnet"));

        PriceHistory history = new PriceHistory(week, daily);
        historyCache.put(tag, new Cached<>(history, Instant.now()));
        return history;
    }

    private ElectionInfo election() throws Exception {
        Cached<ElectionInfo> cached = electionCache;
        if (cached != null && cached.fresh()) return cached.value();
        ElectionInfo info = ElectionInfo.parse(get(ELECTION, "Hypixel"));
        electionCache = new Cached<>(info, Instant.now());
        return info;
    }

    private String get(String url, String service) throws Exception {
        // Our own requests are few (2 per /suggest, cached); spacing them keeps Coflnet's
        // 30 req / 10 s budget free for the HUD's price fetcher.
        long wait = 500 - (System.currentTimeMillis() - lastRequestMillis);
        if (wait > 0) Thread.sleep(wait);
        lastRequestMillis = System.currentTimeMillis();

        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        int code = response.statusCode();
        if (code == 404) throw new IllegalStateException("Unknown Bazaar item (" + service + " returned 404). Check the name.");
        if (code == 429) throw new IllegalStateException(service + " rate limit reached, try again in a few seconds.");
        if (code != 200) throw new IllegalStateException(service + " returned HTTP " + code);
        return response.body();
    }

    // ---------------------------------------------------------------------------------------------
    // Rule-based read
    // ---------------------------------------------------------------------------------------------

    static QuickRead quickRead(PriceHistory.Stats s, ElectionInfo election, Instant now) {
        double vsAvg = s.vsAvg30dPercent();
        double pos = s.rangePosition30d();
        List<String> miningPerks = election == null ? List.of() : election.activeMiningPerks();
        String untilMayor = SkyblockCalendar.formatDuration(Duration.between(now, SkyblockCalendar.nextMayorChange(now)));
        String supply = miningPerks.isEmpty() ? ""
                : " Mining perks (" + String.join(", ", miningPerks) + ") are boosting supply until the mayor changes in " + untilMayor + ".";

        if (vsAvg >= 8 || pos >= 0.85) {
            return new QuickRead(Verdict.SELL_NOW, String.format(Locale.US,
                    "Price is %+.1f%% vs its 30-day average, %.0f%% of the way from its 30-day low to its peak.",
                    vsAvg, pos * 100));
        }
        if (vsAvg <= -8 || pos <= 0.2) {
            boolean waitForMayor = !miningPerks.isEmpty();
            return new QuickRead(waitForMayor ? Verdict.SELL_LATER : Verdict.HOLD, String.format(Locale.US,
                    "Price is %+.1f%% vs its 30-day average, near the bottom of its 30-day range.%s",
                    vsAvg, waitForMayor ? supply + " Prices often recover after that." : " Holding for a rebound is usually better."));
        }
        if (!miningPerks.isEmpty() && vsAvg < 0) {
            return new QuickRead(Verdict.SELL_LATER, String.format(Locale.US,
                    "Price is %+.1f%% vs its 30-day average.%s", vsAvg, supply));
        }
        return new QuickRead(Verdict.NO_SIGNAL, String.format(Locale.US,
                "Price is %+.1f%% vs its 30-day average, mid-range. Selling now is fine if you need the coins.", vsAvg));
    }

    // ---------------------------------------------------------------------------------------------
    // AI prompt
    // ---------------------------------------------------------------------------------------------

    static String buildPrompt(Market m, double taxPercent) {
        DateTimeFormatter day = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);
        DateTimeFormatter hour = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneOffset.UTC);
        PriceHistory.Stats s = m.stats();
        StringBuilder p = new StringBuilder(6000);

        p.append("You are a Hypixel SkyBlock Bazaar market analyst. A player has mined ").append(m.name())
                .append(" (Bazaar product id ").append(m.tag()).append(") and asks whether to SELL NOW, HOLD, or SELL LATER.\n");
        p.append("Current real date/time (UTC): ").append(DateTimeFormatter.ISO_INSTANT.format(m.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES))).append('\n');
        p.append("Current SkyBlock date: ").append(SkyblockCalendar.dateAt(m.now())).append('\n');
        p.append("The player sells via ").append(m.mode().displayName)
                .append(m.mode() == PriceMode.INSTA_SELL ? " (instantly, into buy orders)" : " (placing a sell offer, slower but higher)")
                .append(". Bazaar sell tax: ").append(taxPercent).append("%.\n\n");

        p.append("## Price statistics (coins per item)\n");
        appendStats(p, s, day);
        p.append("Other price (").append(m.otherStats().mode().displayName).append("): now ")
                .append(fmt(m.otherStats().current())).append(", 30d avg ").append(fmt(m.otherStats().avg30d())).append('\n');

        p.append("\n## Daily history, last 90 days (date: insta-sell / insta-buy / sell volume)\n");
        for (PriceHistory.Point pt : m.history().daily) {
            p.append(day.format(pt.time())).append(": ").append(fmt(pt.sell())).append(" / ").append(fmt(pt.buy()))
                    .append(" / ").append(pt.sellVolume()).append('\n');
        }
        p.append("\n## 2-hour history, last 7 days (UTC time: insta-sell / insta-buy)\n");
        for (PriceHistory.Point pt : m.history().week) {
            p.append(hour.format(pt.time())).append(": ").append(fmt(pt.sell())).append(" / ").append(fmt(pt.buy())).append('\n');
        }

        p.append("\n## Rule-based outlook (heuristic from the data above): ").append(m.outlook().direction().label)
                .append(" (score ").append(m.outlook().score()).append(")\n");
        for (Outlook.Signal sig : m.outlook().signals()) p.append(sig.rise() ? "  + " : "  - ").append(sig.text()).append('\n');
        String context = itemContext(m.tag());
        if (!context.isEmpty()) p.append("\n## About this item\n").append(context).append('\n');

        p.append("\n## Politics (live from the Hypixel API)\n");
        ElectionInfo e = m.election();
        if (e == null) {
            p.append("Unavailable (").append(m.electionError()).append(")\n");
        } else {
            p.append("Current mayor: ").append(e.mayor().name()).append('\n');
            for (ElectionInfo.Perk perk : e.mayor().perks()) {
                p.append("  - ").append(perk.name()).append(": ").append(perk.description()).append('\n');
            }
            if (e.minister() != null) {
                p.append("Current minister: ").append(e.minister().name()).append('\n');
                for (ElectionInfo.Perk perk : e.minister().perks()) {
                    p.append("  - ").append(perk.name()).append(": ").append(perk.description()).append('\n');
                }
            }
            if (!e.candidates().isEmpty()) {
                long total = Math.max(1, e.totalVotes());
                p.append("Running election (year ").append(e.electionYear()).append("), votes so far:\n");
                for (ElectionInfo.Candidate c : e.candidates()) {
                    p.append("  - ").append(c.name()).append(String.format(Locale.US, " %.1f%%", c.votes() * 100.0 / total)).append(" perks: ");
                    for (int i = 0; i < c.perks().size(); i++) {
                        ElectionInfo.Perk perk = c.perks().get(i);
                        if (i > 0) p.append("; ");
                        p.append(perk.name()).append(" (").append(perk.description()).append(')');
                    }
                    p.append('\n');
                }
            } else {
                p.append("No election is running right now.\n");
            }
        }

        p.append("\n## SkyBlock calendar (real UTC times)\n");
        for (SkyblockCalendar.Event ev : SkyblockCalendar.upcomingEvents(m.now())) {
            p.append("- ").append(ev.name()).append(ev.isActive(m.now()) ? " (happening now, started " : ": ")
                    .append(DateTimeFormatter.ISO_INSTANT.format(ev.start())).append(ev.isActive(m.now()) ? ")" : "")
                    .append(" (in ").append(SkyblockCalendar.formatDuration(Duration.between(m.now(), ev.start()))).append(")\n");
        }
        p.append("One SkyBlock year lasts 124 real hours; a mayor serves one SkyBlock year.\n");

        p.append("""

                ## Task
                1. Explain the most likely reason for the recent peak (the 30-day peak and any spike in the 7-day data). \
                Consider mayors/ministers (e.g. Cole's Mining Fiesta or mining perks raising supply, perks that raise demand), \
                SkyBlock updates or patches that changed drop rates, recipes or uses (HOTM, forge, gemstone slots, new items), \
                events, and market manipulation. If you can search the web, look up recent Hypixel SkyBlock patch notes, \
                update announcements and mayor news relevant to this item, and use them.
                2. Using the upcoming/ongoing events, the election and any announced updates, say whether to sell now or, if not, \
                roughly when (a real date/time window or a trigger such as "after the mayor changes on <date>").
                3. Predict the price outlook for roughly the next 1-7 days: STABLE (stays within a few percent), RISE, DROP, \
                or HEAVY DROP (a fall of 15% or more), and give the main reasons. Use the supply/volume data, the trend and \
                everything above. Weigh the rule-based outlook below, but disagree with it if you have good reason.
                4. Be concrete and honest about uncertainty. Don't invent update names: if you don't know, say so.

                Reply with ONLY one JSON object, no markdown, in this exact shape:
                {"verdict":"SELL NOW|HOLD|SELL LATER","sell_when":"short timing advice","peak_reason":"1-2 sentences",\
                "outlook":"STABLE|RISE|DROP|HEAVY DROP","outlook_reason":"1-2 sentences","reasoning":"2-4 sentences","confidence":"low|medium|high","target_price":number or null}
                Keep every text field under 300 characters.
                """);
        return p.toString();
    }

    /** Extra background for the AI so it reasons about the right supply and demand drivers. */
    static String itemContext(String tag) {
        if (tag.contains("UMBER") || tag.contains("TUNGSTEN")) {
            return "Umber and Tungsten are Dwarven Metals mined mostly in the Glacite Mineshafts and Dwarven Mines. "
                    + "Enchanted = 160 raw; Refined = 160 Enchanted forged for 1 hour; Umber/Tungsten Keys are forged from 192 "
                    + "Enchanted plus a Bejeweled Handle (30 seconds) and unlock Glacite Mineshaft/corpse rewards, so key demand pulls on Enchanted. "
                    + "Supply rises with mining events (Mining Fiesta, Cole-style perks, Mineshaft updates) and when many players switch to metal grinding. "
                    + "Demand comes from forge/key crafting and collection-type uses.";
        }
        return "";
    }

    private static void appendStats(StringBuilder p, PriceHistory.Stats s, DateTimeFormatter day) {
        p.append("Mode: ").append(s.mode().displayName).append('\n');
        p.append("Now: ").append(fmt(s.current())).append(String.format(Locale.US, " (%+.1f%% in 24h, %+.1f%% vs 30d average)", s.change24hPercent(), s.vsAvg30dPercent())).append('\n');
        p.append("Averages: 24h ").append(fmt(s.avg24h())).append(", 7d ").append(fmt(s.avg7d())).append(", 30d ")
                .append(fmt(s.avg30d())).append(", 90d ").append(fmt(s.avg90d())).append('\n');
        p.append("7d peak: ").append(fmt(s.peak7d().price())).append(" at ").append(DateTimeFormatter.ISO_INSTANT.format(s.peak7d().time())).append('\n');
        p.append("30d peak: ").append(fmt(s.peak30d().price())).append(" at ").append(DateTimeFormatter.ISO_INSTANT.format(s.peak30d().time())).append('\n');
        p.append("30d low: ").append(fmt(s.low30d().price())).append(" at ").append(day.format(s.low30d().time())).append('\n');
        p.append("90d peak: ").append(fmt(s.peak90d().price())).append(" on ").append(day.format(s.peak90d().time())).append('\n');
    }

    private static String fmt(double v) {
        return v >= 100 ? String.valueOf(Math.round(v)) : String.format(Locale.US, "%.1f", v);
    }

    static AiVerdict parseAi(AiClient.Reply reply) {
        String text = reply.text().trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            try {
                JsonObject o = JsonParser.parseString(text.substring(start, end + 1)).getAsJsonObject();
                double target = 0;
                JsonElement t = o.get("target_price");
                if (t != null && !t.isJsonNull()) {
                    try {
                        target = t.getAsDouble();
                    } catch (Exception ignored) {
                        // "unknown" or a range string
                    }
                }
                return new AiVerdict(Verdict.parse(str(o, "verdict")), str(o, "sell_when"), str(o, "peak_reason"),
                        str(o, "reasoning"), str(o, "confidence"), target, Outlook.Direction.parse(str(o, "outlook")), str(o, "outlook_reason"), text, reply.sources(), reply.searched());
            } catch (Exception ignored) {
                // fall through to the raw text
            }
        }
        return new AiVerdict(Verdict.NO_SIGNAL, "", "", "", "", 0, null, "", text, reply.sources(), reply.searched());
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? "" : e.getAsString().trim();
    }
}
