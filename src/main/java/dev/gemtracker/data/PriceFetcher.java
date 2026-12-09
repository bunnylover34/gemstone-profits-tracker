package dev.gemtracker.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gemtracker.GemTrackerClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Fetches every tracked snapshot (6 items × 2 tiers, plus the 2 metal keys and the key handle = 15) from Coflnet on a single background thread.
 *
 * <p>All requests (scheduled and manual) run on one single-threaded executor, so they are strictly
 * sequential and never overlap. A sliding-window limiter keeps us well under Coflnet's
 * 30 requests / 10 seconds limit even if the user spams the refresh button.
 */
public final class PriceFetcher {
    private static final String ENDPOINT = "https://sky.coflnet.com/api/bazaar/%s/snapshot";
    private static final long REFRESH_INTERVAL_MINUTES = 60;

    /** Coflnet: 30 requests per 10 s. We use a safety margin. */
    private static final int WINDOW_MAX_REQUESTS = 25;
    private static final long WINDOW_MILLIS = 10_000;
    private static final long MIN_SPACING_MILLIS = 400;
    private static final int MAX_ATTEMPTS = 3;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "GemTracker-PriceFetcher");
        t.setDaemon(true);
        return t;
    });

    private final Deque<Long> requestTimes = new ArrayDeque<>();
    private final AtomicBoolean fetching = new AtomicBoolean(false);

    /** Key: Coflnet item tag. Replaced wholesale per tag, safe to read from the render thread. */
    private final Map<String, BazaarPrice> prices = new ConcurrentHashMap<>();
    private volatile Instant lastSuccess;
    private volatile String lastError;

    /** Fetches immediately, then every 60 minutes. */
    public void start() {
        executor.scheduleAtFixedRate(() -> fetchAll(null), 0, REFRESH_INTERVAL_MINUTES, TimeUnit.MINUTES);
    }

    /**
     * Queues a manual refresh.
     *
     * @param onDone called (on the fetch thread) with a human-readable result, may be null
     * @return false if a fetch is already in progress (the request is dropped)
     */
    public boolean refreshNow(Consumer<String> onDone) {
        if (fetching.get()) return false;
        executor.execute(() -> fetchAll(onDone));
        return true;
    }

    public boolean isFetching() {
        return fetching.get();
    }

    /** Every product the mod prices: both tiers of each item, the metal keys and the key handle. */
    private static List<String> allTags() {
        List<String> tags = new ArrayList<>();
        for (Commodity item : Commodity.values()) {
            for (Tier tier : Tier.values()) tags.add(item.tag(tier));
        }
        for (Commodity item : Commodity.values()) {
            if (item.hasKey()) tags.add(item.keyTag());
        }
        tags.add(Commodity.HANDLE_TAG);
        return tags;
    }

    public BazaarPrice get(String tag) {
        return prices.get(tag);
    }

    public BazaarPrice get(Commodity item, Tier tier) {
        return prices.get(item.tag(tier));
    }

    public Map<String, BazaarPrice> snapshot() {
        return Collections.unmodifiableMap(prices);
    }

    public Instant lastSuccess() {
        return lastSuccess;
    }

    public String lastError() {
        return lastError;
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    private void fetchAll(Consumer<String> onDone) {
        if (!fetching.compareAndSet(false, true)) {
            if (onDone != null) onDone.accept("A refresh is already running.");
            return;
        }
        int ok = 0;
        int total = 0;
        String error = null;
        try {
            for (String tag : allTags()) {
                total++;
                try {
                    BazaarPrice price = fetchOne(tag);
                    prices.put(tag, price); // publish progressively so the HUD fills in quickly
                    ok++;
                } catch (Exception e) {
                    error = tag + ": " + e.getMessage();
                    GemTrackerClient.LOGGER.warn("[Price Comparison] Failed to fetch {}", tag, e);
                }
            }
            if (ok > 0) lastSuccess = Instant.now();
            lastError = error;
            GemTrackerClient.LOGGER.info("[Price Comparison] Fetched {}/{} bazaar snapshots", ok, total);
        } finally {
            fetching.set(false);
        }
        if (onDone != null) {
            onDone.accept(ok == total
                    ? "Updated " + ok + "/" + total + " prices."
                    : "Updated " + ok + "/" + total + " prices. Last error: " + error);
        }
    }

    private BazaarPrice fetchOne(String tag) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            acquirePermit();
            HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT.formatted(tag)))
                    .timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/json")
                    .header("User-Agent", "MiningPriceComparison/1.2 (Fabric mod)")
                    .GET()
                    .build();
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int code = response.statusCode();
                if (code == 429 || code >= 500) {
                    last = new IllegalStateException("HTTP " + code);
                    Thread.sleep(retryDelay(response, attempt));
                    continue;
                }
                if (code != 200) throw new IllegalStateException("HTTP " + code);
                return parse(response.body());
            } catch (java.io.IOException e) {
                last = e;
                Thread.sleep(1000L * attempt);
            }
        }
        throw last;
    }

    private static long retryDelay(HttpResponse<?> response, int attempt) {
        return response.headers().firstValue("Retry-After")
                .map(v -> {
                    try {
                        return Long.parseLong(v.trim()) * 1000L;
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .orElse(2000L * attempt);
    }

    static BazaarPrice parse(String body) {
        JsonObject json = JsonParser.parseString(body).getAsJsonObject();
        double sell = number(json, "sellPrice");
        double buy = number(json, "buyPrice");
        if (sell <= 0 && buy <= 0) throw new IllegalStateException("Snapshot has no prices");
        return new BazaarPrice(sell, buy, Instant.now());
    }

    private static double number(JsonObject json, String key) {
        JsonElement e = json.get(key);
        return e == null || e.isJsonNull() ? 0 : e.getAsDouble();
    }

    /** Blocks until a request is allowed by the sliding window + minimum spacing. */
    private void acquirePermit() throws InterruptedException {
        while (true) {
            long now = System.currentTimeMillis();
            while (!requestTimes.isEmpty() && now - requestTimes.peekFirst() >= WINDOW_MILLIS) {
                requestTimes.pollFirst();
            }
            long wait = 0;
            if (requestTimes.size() >= WINDOW_MAX_REQUESTS) {
                wait = WINDOW_MILLIS - (now - requestTimes.peekFirst());
            }
            if (!requestTimes.isEmpty()) {
                wait = Math.max(wait, MIN_SPACING_MILLIS - (now - requestTimes.peekLast()));
            }
            if (wait <= 0) {
                requestTimes.addLast(now);
                return;
            }
            Thread.sleep(wait);
        }
    }
}
