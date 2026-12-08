package dev.gemtracker.data;

import dev.gemtracker.data.BazaarPrice.PriceMode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * All profit math, expressed <b>per lower-tier unit</b> (per Fine gemstone, per Enchanted metal) so
 * the two tiers are directly comparable: an upper-tier price is divided by the category's ratio
 * (80 for gems, 160 for metals).
 *
 * <p>Bazaar tax is charged on the coins you receive when selling (both Insta-Sell and filled Sell
 * Offers), so every "net" value is {@code gross * (1 - tax)}.
 *
 * <p>The hybrid basis converts {@code splitPercent}% of your lower-tier units into the upper tier
 * and sells the rest as-is: {@code (1 - s) * low + s * high / ratio}.
 */
public final class ProfitCalculator {
    private ProfitCalculator() {
    }

    /** Price of one item of one tier, or NaN if it isn't loaded yet. */
    private static double single(PriceFetcher prices, Commodity c, Tier tier, PriceMode mode) {
        BazaarPrice p = prices.get(c, tier);
        if (p == null) return Double.NaN;
        double price = p.get(mode);
        return price > 0 ? price : Double.NaN;
    }

    private static double highPerLow(PriceFetcher prices, Commodity c, PriceMode mode) {
        return single(prices, c, Tier.HIGH, mode) / c.category.ratio;
    }

    /** Gross coins per lower-tier unit for a basis, or NaN if any needed price is missing. */
    public static double grossPerLow(PriceFetcher prices, Commodity c, Basis basis, PriceMode mode, int splitPercent) {
        double low = single(prices, c, Tier.LOW, mode);
        double high = highPerLow(prices, c, mode);
        return switch (basis) {
            case LOW -> low;
            case HIGH -> high;
            case HYBRID -> {
                if (splitPercent <= 0) yield low;
                if (splitPercent >= 100) yield high;
                double s = splitPercent / 100.0;
                yield (1.0 - s) * low + s * high;
            }
        };
    }

    public static double netPerLow(PriceFetcher prices, Commodity c, Basis basis, PriceMode mode,
                                   double taxPercent, int splitPercent) {
        return grossPerLow(prices, c, basis, mode, splitPercent) * (1.0 - taxPercent / 100.0);
    }

    /** One item's value under a given basis + price mode. */
    public record Entry(Commodity item, double netPerLow) {
        public boolean loaded() {
            return !Double.isNaN(netPerLow);
        }
    }

    /**
     * Items ranked best → worst.
     *
     * @param entries     loaded items first in descending value, unloaded (NaN) last
     * @param leadCoins   coins per lower-tier unit by which #1 beats #2 (NaN if fewer than 2 loaded)
     * @param leadPercent the same lead as a percentage of #2's value
     */
    public record Ranking(List<Entry> entries, double leadCoins, double leadPercent) {
        public Entry best() {
            return entries.isEmpty() || !entries.getFirst().loaded() ? null : entries.getFirst();
        }
    }

    public static Ranking rank(PriceFetcher prices, Category category, Basis basis, PriceMode mode,
                               double taxPercent, int splitPercent) {
        List<Entry> list = new ArrayList<>();
        for (Commodity c : category.commodities()) {
            list.add(new Entry(c, netPerLow(prices, c, basis, mode, taxPercent, splitPercent)));
        }
        return finish(list);
    }

    /**
     * Ranks by each item's <i>best</i> selling route (max of lower tier and upper ÷ ratio): what a
     * miner earns per lower-tier unit if they always pick the better route.
     */
    public static Ranking rankBestRoute(PriceFetcher prices, Category category, PriceMode mode, double taxPercent) {
        List<Entry> list = new ArrayList<>();
        for (Commodity c : category.commodities()) {
            double low = netPerLow(prices, c, Basis.LOW, mode, taxPercent, 0);
            double high = netPerLow(prices, c, Basis.HIGH, mode, taxPercent, 100);
            double best = Double.isNaN(low) ? high : Double.isNaN(high) ? low : Math.max(low, high);
            list.add(new Entry(c, best));
        }
        return finish(list);
    }

    private static Ranking finish(List<Entry> list) {
        list.sort(Comparator.comparingDouble((Entry e) -> e.loaded() ? -e.netPerLow() : Double.MAX_VALUE));

        double lead = Double.NaN;
        double pct = Double.NaN;
        if (list.size() >= 2 && list.get(0).loaded() && list.get(1).loaded()) {
            lead = list.get(0).netPerLow() - list.get(1).netPerLow();
            pct = list.get(1).netPerLow() > 0 ? lead / list.get(1).netPerLow() * 100.0 : Double.NaN;
        }
        return new Ranking(list, lead, pct);
    }

    /**
     * Lower tier vs upper tier for one item and one price mode, all values net of tax.
     *
     * @param low          net coins from selling one lower-tier unit directly
     * @param high         net coins per lower-tier unit when converting and selling the upper tier
     * @param hybrid       the configured split of the two
     * @param diffPerLow   high - low (positive means converting wins)
     * @param diffPerHigh  the same difference for one whole upper-tier item (diffPerLow * ratio)
     * @param diffPercent  diffPerLow as a percentage of low
     */
    public record CraftComparison(double low, double high, double hybrid, double diffPerLow,
                                  double diffPerHigh, double diffPercent) {
        public boolean loaded() {
            return !Double.isNaN(diffPerLow);
        }

        public boolean convertingWins() {
            return diffPerLow > 0;
        }
    }

    public static CraftComparison compare(PriceFetcher prices, Commodity c, PriceMode mode,
                                          double taxPercent, int splitPercent) {
        double low = netPerLow(prices, c, Basis.LOW, mode, taxPercent, splitPercent);
        double high = netPerLow(prices, c, Basis.HIGH, mode, taxPercent, splitPercent);
        double hybrid = netPerLow(prices, c, Basis.HYBRID, mode, taxPercent, splitPercent);
        double diff = high - low;
        double pct = low > 0 ? diff / low * 100.0 : Double.NaN;
        return new CraftComparison(low, high, hybrid, diff, diff * c.category.ratio, pct);
    }
}
