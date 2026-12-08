package dev.gemtracker.data;

import java.util.Arrays;
import java.util.List;

/**
 * A group of related items that share one conversion: {@code ratio} units of the lower tier make
 * one unit of the upper tier. Prices are always normalised <b>per lower-tier unit</b>.
 */
public enum Category {
    /** 80 Fine gemstones craft into 1 Flawless gemstone (instant crafting). */
    MF_GEMS("MF Gems", 80, "Fine", "Fine", "Flawless", "Flawless"),
    /** 160 Enchanted metal is refined into 1 Refined metal in the Forge (1 hour). */
    DWARVEN_METALS("Dwarven Metals", 160, "Enchanted", "Ench", "Refined", "Refined");

    public final String title;
    public final int ratio;
    public final String lowName;
    public final String lowShort;
    public final String highName;
    public final String highShort;

    Category(String title, int ratio, String lowName, String lowShort, String highName, String highShort) {
        this.title = title;
        this.ratio = ratio;
        this.lowName = lowName;
        this.lowShort = lowShort;
        this.highName = highName;
        this.highShort = highShort;
    }

    /** e.g. "Flawless ÷80": the upper tier's price expressed per lower-tier unit. */
    public String highPerLow() {
        return highName + " ÷" + ratio;
    }

    public String highPerLowShort() {
        return highShort + "/" + ratio;
    }

    public Category next() {
        Category[] all = values();
        return all[(ordinal() + 1) % all.length];
    }

    public List<Commodity> commodities() {
        return Arrays.stream(Commodity.values()).filter(c -> c.category == this).toList();
    }
}
