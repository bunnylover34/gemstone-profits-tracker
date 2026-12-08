package dev.gemtracker.data;

/**
 * What the HUD ranks by.
 * <ul>
 *   <li>{@link #LOW} sell everything as the lower tier (Fine / Enchanted)</li>
 *   <li>{@link #HIGH} convert everything to the upper tier (Flawless / Refined)</li>
 *   <li>{@link #HYBRID} convert a configurable share and sell the rest as-is</li>
 * </ul>
 */
public enum Basis {
    LOW,
    HIGH,
    HYBRID;

    public Basis next() {
        Basis[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    public String label(Category category, int hybridSplitPercent) {
        return switch (this) {
            case LOW -> category.lowName;
            case HIGH -> category.highPerLow();
            case HYBRID -> "Hybrid " + (100 - hybridSplitPercent) + "/" + hybridSplitPercent;
        };
    }

    public String shortLabel(Category category, int hybridSplitPercent) {
        return switch (this) {
            case LOW -> category.lowShort;
            case HIGH -> category.highPerLowShort();
            case HYBRID -> "Hybrid " + (100 - hybridSplitPercent) + "/" + hybridSplitPercent;
        };
    }
}
