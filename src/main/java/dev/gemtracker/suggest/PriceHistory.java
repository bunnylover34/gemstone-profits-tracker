package dev.gemtracker.suggest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.gemtracker.data.BazaarPrice.PriceMode;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Price history for one Bazaar item from Coflnet, plus the statistics {@code /suggest} shows.
 *
 * <p>Coflnet history fields: {@code sell} is the insta-sell price (what buy orders pay),
 * {@code buy} is the insta-buy price (what sell offers can ask). Timestamps are UTC.
 */
public final class PriceHistory {
    /** One history bucket. */
    public record Point(Instant time, double sell, double buy, long sellVolume, long buyVolume) {
        public double price(PriceMode mode) {
            return mode == PriceMode.INSTA_SELL ? sell : buy;
        }
    }

    /** A price at a moment. */
    public record Mark(double price, Instant time) {
    }

    /** Everything /suggest prints and sends to the AI, for one price mode. */
    public record Stats(
            PriceMode mode,
            double current,
            Instant currentTime,
            double avg24h,
            double avg7d,
            double avg30d,
            double avg90d,
            Mark peak7d,
            Mark peak30d,
            Mark low30d,
            Mark peak90d,
            double change24hPercent,
            /** 0 = at the 30-day low, 1 = at the 30-day peak. */
            double rangePosition30d) {

        public double vsAvg30dPercent() {
            return avg30d > 0 ? (current - avg30d) / avg30d * 100.0 : 0;
        }

        public double belowPeak30dPercent() {
            return peak30d.price() > 0 ? (current - peak30d.price()) / peak30d.price() * 100.0 : 0;
        }
    }

    /** 2-hour buckets over the last 7 days, newest last. */
    public final List<Point> week;
    /** Daily buckets over the last ~90 days, newest last. */
    public final List<Point> daily;

    public PriceHistory(List<Point> week, List<Point> daily) {
        this.week = week;
        this.daily = daily;
    }

    public static List<Point> parse(String body) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonArray()) throw new IllegalStateException("Unexpected history response");
        JsonArray array = root.getAsJsonArray();
        List<Point> points = new ArrayList<>(array.size());
        for (JsonElement e : array) {
            JsonObject o = e.getAsJsonObject();
            double sell = num(o, "sell");
            double buy = num(o, "buy");
            if (sell <= 0 && buy <= 0) continue;
            Instant t = LocalDateTime.parse(o.get("timestamp").getAsString()).toInstant(ZoneOffset.UTC);
            points.add(new Point(t, sell, buy, (long) num(o, "sellVolume"), (long) num(o, "buyVolume")));
        }
        points.sort(Comparator.comparing(Point::time));
        return points;
    }

    private static double num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? 0 : e.getAsDouble();
    }

    public boolean isEmpty() {
        return week.isEmpty() && daily.isEmpty();
    }

    /**
     * @param livePrice the current snapshot price for this mode, or {@code <= 0} to use the newest history point
     */
    public Stats stats(PriceMode mode, double livePrice, Instant now) {
        Point newest = !week.isEmpty() ? week.getLast() : daily.getLast();
        double current = livePrice > 0 ? livePrice : newest.price(mode);
        Instant currentTime = livePrice > 0 ? now : newest.time();

        List<Point> last24h = since(week, now.minus(Duration.ofHours(24)));
        List<Point> last7d = week.isEmpty() ? since(daily, now.minus(Duration.ofDays(7))) : week;
        List<Point> last30d = since(daily, now.minus(Duration.ofDays(30)));
        List<Point> last90d = daily;
        if (last30d.isEmpty()) last30d = last7d;
        if (last90d.isEmpty()) last90d = last30d;

        Mark low30 = min(last30d, mode);
        Mark peak30 = max(last30d, mode);
        // Daily buckets average out short spikes: let the 2-hour data refine the recent peak/low.
        Mark peak7 = max(last7d, mode);
        if (peak7.price() > peak30.price()) peak30 = peak7;
        Mark low7 = min(last7d, mode);
        if (low7.price() > 0 && low7.price() < low30.price()) low30 = low7;

        double avg24 = last24h.isEmpty() ? current : avg(last24h, mode);
        Point dayAgo = closestTo(week, now.minus(Duration.ofHours(24)));
        double change24 = dayAgo != null && dayAgo.price(mode) > 0
                ? (current - dayAgo.price(mode)) / dayAgo.price(mode) * 100.0 : 0;

        double range = peak30.price() - low30.price();
        double position = range > 0 ? Math.clamp((current - low30.price()) / range, 0.0, 1.0) : 0.5;

        return new Stats(mode, current, currentTime, avg24, avg(last7d, mode), avg(last30d, mode), avg(last90d, mode),
                peak7, peak30, low30, max(last90d, mode), change24, position);
    }

    private static List<Point> since(List<Point> points, Instant from) {
        return points.stream().filter(p -> !p.time().isBefore(from)).toList();
    }

    private static double avg(List<Point> points, PriceMode mode) {
        return points.stream().mapToDouble(p -> p.price(mode)).filter(v -> v > 0).average().orElse(0);
    }

    private static Mark max(List<Point> points, PriceMode mode) {
        return points.stream().filter(p -> p.price(mode) > 0).max(Comparator.comparingDouble(p -> p.price(mode)))
                .map(p -> new Mark(p.price(mode), p.time())).orElse(new Mark(0, Instant.EPOCH));
    }

    private static Mark min(List<Point> points, PriceMode mode) {
        return points.stream().filter(p -> p.price(mode) > 0).min(Comparator.comparingDouble(p -> p.price(mode)))
                .map(p -> new Mark(p.price(mode), p.time())).orElse(new Mark(0, Instant.EPOCH));
    }

    private static Point closestTo(List<Point> points, Instant when) {
        return points.stream().min(Comparator.comparingLong(p -> Math.abs(Duration.between(p.time(), when).toSeconds())))
                .orElse(null);
    }
}
