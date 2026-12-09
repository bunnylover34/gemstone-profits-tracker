package dev.gemtracker.data;

/**
 * What the HUD ranks by.
 * <ul>
 *   <li>{@link #LOW} sell everything as the lower tier (Fine / Enchanted)</li>
 *   <li>{@link #HIGH} convert everything to the upper tier (Flawless / Refined)</li>
 *   <li>{@link #HYBRID} convert a configurable share and sell the rest as-is</li>
 *   <li>{@link #KEYS} (metals only) forge Umber/Tungsten Keys: 192 Enchanted + a Bejeweled Handle each</li>
 * </ul>
 */
public enum Basis {
    LOW,
    HIGH,
    HYBRID,
    KEYS;

    /** Keys exist for the Dwarven metals only. */
    public boolean supports(Category category) {
        return this != KEYS || category == Category.DWARVEN_METALS;
    }

    public static java.util.List<Basis> available(Category category) {
        return java.util.Arrays.stream(values()).filter(b -> b.supports(category)).toList();
    }

    /** The next basis that exists for this category. */
    public Basis next(Category category) {
        java.util.List<Basis> all = available(category);
        int i = all.indexOf(this);
        return all.get((i + 1) % all.size());
    }

    public String label(Category category, int hybridSplitPercent) {
        return switch (this) {
            case LOW -> category.lowName;
            case HIGH -> category.highPerLow();
            case HYBRID -> "Hybrid " + (100 - hybridSplitPercent) + "/" + hybridSplitPercent;
            case KEYS -> "Keys";
        };
    }

    public String shortLabel(Category category, int hybridSplitPercent) {
        return switch (this) {
            case LOW -> category.lowShort;
            case HIGH -> category.highPerLowShort();
            case HYBRID -> "Hybrid " + (100 - hybridSplitPercent) + "/" + hybridSplitPercent;
            case KEYS -> "Keys";
        };
    }
}
