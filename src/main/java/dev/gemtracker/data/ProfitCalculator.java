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
 * <p>{@link Commodity#HYBRID} is Umber and Tungsten mixed: every value for it is the blend
 * {@code umberShare * umber + (1 - umberShare) * tungsten}.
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

    /** Price of an arbitrary Bazaar product (a key or the handle), or NaN if it isn't loaded. */
    private static double product(PriceFetcher prices, String tag, PriceMode mode) {
        BazaarPrice p = tag == null ? null : prices.get(tag);
        if (p == null) return Double.NaN;
        double price = p.get(mode);
        return price > 0 ? price : Double.NaN;
    }

    /**
     * Net coins per Enchanted metal when forging keys: {@code (key * (1 - tax) - handle) / 192}. The
     * handle is bought, so it is charged at the instant-buy price and carries no tax.
     */
    private static double keysNetPerLow(PriceFetcher prices, Commodity c, PriceMode mode, double taxPercent) {
        if (!c.hasKey()) return Double.NaN;
        double key = product(prices, c.keyTag(), mode);
        BazaarPrice handle = prices.get(Commodity.HANDLE_TAG);
        if (Double.isNaN(key) || handle == null || handle.buyPrice() <= 0) return Double.NaN;
        return (key * (1.0 - taxPercent / 100.0) - handle.buyPrice()) / Commodity.KEY_ENCHANTED;
    }

    /** Blend of the two metals' values; if one is missing it still works when its share is 0. */
    private static double blend(double umberShare, double umber, double tungsten) {
        if (Double.isNaN(umber) && umberShare <= 0) return tungsten;
        if (Double.isNaN(tungsten) && umberShare >= 1) return umber;
        if (Double.isNaN(umber) || Double.isNaN(tungsten)) return Double.NaN;
        return umberShare * umber + (1.0 - umberShare) * tungsten;
    }

    private static double highPerLow(PriceFetcher prices, Commodity c, PriceMode mode) {
        return single(prices, c, Tier.HIGH, mode) / c.category.ratio;
    }

    /** Gross coins per lower-tier unit for a basis, or NaN if any needed price is missing. */
    public static double grossPerLow(PriceFetcher prices, Commodity c, Basis basis, PriceMode mode, double umberShare) {
        if (c.isHybrid()) {
            return blend(umberShare, grossPerLow(prices, Commodity.UMBER, basis, mode, umberShare),
                    grossPerLow(prices, Commodity.TUNGSTEN, basis, mode, umberShare));
        }
        double low = single(prices, c, Tier.LOW, mode);
        double high = highPerLow(prices, c, mode);
        return switch (basis) {
            case LOW -> low;
            case HIGH -> high;
            // Before the handle cost: key price spread over its 192 Enchanted. Use netPerLow for real value.
            case KEYS -> product(prices, c.keyTag(), mode) / Commodity.KEY_ENCHANTED;
        };
    }

    public static double netPerLow(PriceFetcher prices, Commodity c, Basis basis, PriceMode mode,
                                   double taxPercent, double umberShare) {
        if (c.isHybrid()) {
            return blend(umberShare, netPerLow(prices, Commodity.UMBER, basis, mode, taxPercent, umberShare),
                    netPerLow(prices, Commodity.TUNGSTEN, basis, mode, taxPercent, umberShare));
        }
        if (basis == Basis.KEYS) return keysNetPerLow(prices, c, mode, taxPercent);
        return grossPerLow(prices, c, basis, mode, umberShare) * (1.0 - taxPercent / 100.0);
    }

    /**
     * Coins per hour for everything {@code ratePerHour} says you collect, valued in one form. Items
     * whose prices aren't loaded yet are skipped.
     */
    public static double moneyPerHour(PriceFetcher prices, MoneyForm form, PriceMode mode, double taxPercent,
                                      java.util.function.ToDoubleFunction<Commodity> ratePerHour) {
        double total = 0;
        for (Commodity c : Commodity.real()) {
            double rate = ratePerHour.applyAsDouble(c);
            if (rate <= 0) continue;
            double value = netPerLow(prices, c, form.basis(c), mode, taxPercent, 0.5);
            if (!Double.isNaN(value)) total += rate * value;
        }
        return total;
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
    public record Ranking(List<Entry> entries, double leadCoins, double leadPercent, Commodity runnerUp) {
        public Entry best() {
            return entries.isEmpty() || !entries.getFirst().loaded() ? null : entries.getFirst();
        }
    }

    public static Ranking rank(PriceFetcher prices, Category category, Basis basis, PriceMode mode,
                               double taxPercent, double umberShare) {
        List<Entry> list = new ArrayList<>();
        for (Commodity c : category.commodities()) {
            list.add(new Entry(c, netPerLow(prices, c, basis, mode, taxPercent, umberShare)));
        }
        return finish(list);
    }

    /**
     * Ranks by each item's <i>best</i> selling route (max of lower tier and upper ÷ ratio): what a
     * miner earns per lower-tier unit if they always pick the better route.
     */
    public static Ranking rankBestRoute(PriceFetcher prices, Category category, PriceMode mode, double taxPercent, double umberShare) {
        List<Entry> list = new ArrayList<>();
        for (Commodity c : category.commodities()) {
            double low = netPerLow(prices, c, Basis.LOW, mode, taxPercent, umberShare);
            double high = netPerLow(prices, c, Basis.HIGH, mode, taxPercent, umberShare);
            double best = Double.isNaN(low) ? high : Double.isNaN(high) ? low : Math.max(low, high);
            double keys = netPerLow(prices, c, Basis.KEYS, mode, taxPercent, umberShare);
            if (!Double.isNaN(keys) && (Double.isNaN(best) || keys > best)) best = keys;
            list.add(new Entry(c, best));
        }
        return finish(list);
    }

    private static Ranking finish(List<Entry> list) {
        list.sort(Comparator.comparingDouble((Entry e) -> e.loaded() ? -e.netPerLow() : Double.MAX_VALUE));

        // The lead is the real best over the real runner-up: Hybrid always sits between the two metals.
        List<Entry> real = list.stream().filter(e -> !e.item().isHybrid()).toList();
        double lead = Double.NaN;
        double pct = Double.NaN;
        Commodity runnerUp = null;
        if (real.size() >= 2 && real.get(0).loaded() && real.get(1).loaded()) {
            lead = real.get(0).netPerLow() - real.get(1).netPerLow();
            pct = real.get(1).netPerLow() > 0 ? lead / real.get(1).netPerLow() * 100.0 : Double.NaN;
            runnerUp = real.get(1).item();
        }
        return new Ranking(list, lead, pct, runnerUp);
    }

    /**
     * Lower tier vs upper tier for one item and one price mode, all values net of tax.
     *
     * @param low          net coins from selling one lower-tier unit directly
     * @param high         net coins per lower-tier unit when converting and selling the upper tier
     * @param diffPerLow   high - low (positive means converting wins)
     * @param diffPerHigh  the same difference for one whole upper-tier item (diffPerLow * ratio)
     * @param diffPercent  diffPerLow as a percentage of low
     */
    public record CraftComparison(double low, double high, double diffPerLow,
                                  double diffPerHigh, double diffPercent, double keys) {
        /** NaN for gems, or while the key prices are loading. */
        public boolean hasKeys() {
            return !Double.isNaN(keys);
        }

        public boolean loaded() {
            return !Double.isNaN(diffPerLow);
        }

        public boolean convertingWins() {
            return diffPerLow > 0;
        }
    }

    public static CraftComparison compare(PriceFetcher prices, Commodity c, PriceMode mode,
                                          double taxPercent, double umberShare) {
        double low = netPerLow(prices, c, Basis.LOW, mode, taxPercent, umberShare);
        double high = netPerLow(prices, c, Basis.HIGH, mode, taxPercent, umberShare);
        double diff = high - low;
        double pct = low > 0 ? diff / low * 100.0 : Double.NaN;
        double keys = netPerLow(prices, c, Basis.KEYS, mode, taxPercent, umberShare);
        return new CraftComparison(low, high, diff, diff * c.category.ratio, pct, keys);
    }
}
