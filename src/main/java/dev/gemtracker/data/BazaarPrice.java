package dev.gemtracker.data;

import java.time.Instant;

/**
 * One Coflnet bazaar snapshot.
 *
 * @param sellPrice price you receive when you <b>Insta-Sell</b> (the highest buy order)
 * @param buyPrice  price an <b>Insta-Buy</b> costs, i.e. the lowest sell offer: what a new
 *                  <b>Sell Offer</b> realistically lists at
 * @param fetchedAt when this mod received the snapshot
 */
public record BazaarPrice(double sellPrice, double buyPrice, Instant fetchedAt) {

    public double get(PriceMode mode) {
        return mode == PriceMode.INSTA_SELL ? sellPrice : buyPrice;
    }

    public enum PriceMode {
        INSTA_SELL("Insta-Sell"),
        SELL_OFFER("Sell Offer");

        public final String displayName;

        PriceMode(String displayName) {
            this.displayName = displayName;
        }
    }
}
