package dev.gemtracker.data;

/** What the money-per-hour counter values your items as. Gems use Fine / Flawless in place of Enchanted / Refined. */
public enum MoneyForm {
    ENCHANTED("Enchanted"),
    REFINED("Refined"),
    KEYS("Keys");

    public final String displayName;

    MoneyForm(String displayName) {
        this.displayName = displayName;
    }

    /** The pricing basis for one item. Gems have no keys, so they fall back to the lower tier. */
    public Basis basis(Commodity c) {
        return switch (this) {
            case ENCHANTED -> Basis.LOW;
            case REFINED -> Basis.HIGH;
            case KEYS -> c.hasKey() ? Basis.KEYS : Basis.LOW;
        };
    }
}
