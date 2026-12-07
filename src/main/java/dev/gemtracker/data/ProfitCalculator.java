package dev.gemtracker.data;

import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Gemstone.Tier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * All profit math, expressed <b>per Fine gemstone</b> so Fine and Flawless prices are directly
 * comparable: a Flawless price is divided by 80 because 80 Fine craft into 1 Flawless.
 *
 * <p>Bazaar tax is charged on the coins you receive when selling (both Insta-Sell and filled
 * Sell Offers), so every "net" value is {@code gross * (1 - tax)}.
 */
public final class ProfitCalculator {
    private ProfitCalculator() {
    }

    /** Gross price of one Fine-equivalent, or NaN if not loaded yet. */
    public static double grossPerFine(PriceFetcher prices, Gemstone gem, Tier tier, PriceMode mode) {
        BazaarPrice p = prices.get(gem, tier);
        if (p == null) return Double.NaN;
        double price = p.get(mode);
        if (price <= 0) return Double.NaN;
        return tier == Tier.FLAWLESS ? price / Gemstone.FINE_PER_FLAWLESS : price;
    }

    public static double netPerFine(PriceFetcher prices, Gemstone gem, Tier tier, PriceMode mode, double taxPercent) {
        return grossPerFine(prices, gem, tier, mode) * (1.0 - taxPercent / 100.0);
    }

    /** One gem's value under a given tier + price mode. */
    public record Entry(Gemstone gem, double netPerFine) {
        public boolean loaded() {
            return !Double.isNaN(netPerFine);
        }
    }

    /**
     * Gems ranked best → worst for the given tier & mode.
     *
     * @param entries  every gem, loaded ones first in descending value, unloaded (NaN) last
     * @param leadCoins coins per Fine by which #1 beats #2 (NaN if fewer than 2 loaded)
     * @param leadPercent the same lead as a percentage of #2's value
     */
    public record Ranking(List<Entry> entries, double leadCoins, double leadPercent) {
        public Entry best() {
            return entries.isEmpty() || !entries.getFirst().loaded() ? null : entries.getFirst();
        }
    }

    public static Ranking rank(PriceFetcher prices, Tier tier, PriceMode mode, double taxPercent) {
        List<Entry> list = new ArrayList<>();
        for (Gemstone gem : Gemstone.values()) {
            list.add(new Entry(gem, netPerFine(prices, gem, tier, mode, taxPercent)));
        }
        return finish(list);
    }

    private static Ranking finish(List<Entry> list) {
        list.sort(Comparator.comparingDouble((Entry e) -> e.loaded() ? -e.netPerFine() : Double.MAX_VALUE));

        double lead = Double.NaN;
        double pct = Double.NaN;
        if (list.size() >= 2 && list.get(0).loaded() && list.get(1).loaded()) {
            lead = list.get(0).netPerFine() - list.get(1).netPerFine();
            pct = list.get(1).netPerFine() > 0 ? lead / list.get(1).netPerFine() * 100.0 : Double.NaN;
        }
        return new Ranking(list, lead, pct);
    }

    /**
     * Ranks gems by their <i>best</i> selling route (max of Fine direct and Flawless ÷ 80), i.e.
     * what a miner actually earns per Fine-equivalent if they always pick the better route.
     */
    public static Ranking rankBestRoute(PriceFetcher prices, PriceMode mode, double taxPercent) {
        List<Entry> list = new ArrayList<>();
        for (Gemstone gem : Gemstone.values()) {
            double fine = netPerFine(prices, gem, Tier.FINE, mode, taxPercent);
            double flawless = netPerFine(prices, gem, Tier.FLAWLESS, mode, taxPercent);
            double best = Double.isNaN(fine) ? flawless : Double.isNaN(flawless) ? fine : Math.max(fine, flawless);
            list.add(new Entry(gem, best));
        }
        return finish(list);
    }

    /**
     * Fine-direct vs craft-into-Flawless for one gem and one price mode, all values net of tax.
     *
     * @param finePerFine     net coins from selling one Fine directly
     * @param flawlessPerFine net coins per Fine when crafting 80 → 1 Flawless and selling that
     * @param diffPerFine     flawlessPerFine - finePerFine (positive ⇒ crafting wins)
     */
    public record CraftComparison(double finePerFine, double flawlessPerFine, double diffPerFine,
                                  double diffPerFlawless, double diffPercent) {
        public boolean loaded() {
            return !Double.isNaN(diffPerFine);
        }

        public boolean craftingWins() {
            return diffPerFine > 0;
        }
    }

    public static CraftComparison compareCraft(PriceFetcher prices, Gemstone gem, PriceMode mode, double taxPercent) {
        double fine = netPerFine(prices, gem, Tier.FINE, mode, taxPercent);
        double flawless = netPerFine(prices, gem, Tier.FLAWLESS, mode, taxPercent);
        double diff = flawless - fine;
        double pct = fine > 0 ? diff / fine * 100.0 : Double.NaN;
        return new CraftComparison(fine, flawless, diff, diff * Gemstone.FINE_PER_FLAWLESS, pct);
    }
}
