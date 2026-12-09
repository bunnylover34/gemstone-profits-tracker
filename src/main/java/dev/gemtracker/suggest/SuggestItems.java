package dev.gemtracker.suggest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Turns what the player types after {@code /suggest} into a Bazaar product id, and back into a name. */
public final class SuggestItems {
    private static final String[] GEM_TIERS = {"ROUGH", "FLAWED", "FINE", "FLAWLESS", "PERFECT"};
    private static final String[] GEMS = {"AMBER", "SAPPHIRE", "JADE", "AMETHYST", "TOPAZ", "RUBY", "JASPER",
            "OPAL", "AQUAMARINE", "CITRINE", "ONYX", "PERIDOT"};

    /** Tab-completion suggestions: everything the HUD tracks, plus the raw items they are made from. */
    public static final List<String> SUGGESTIONS;

    static {
        List<String> s = new ArrayList<>();
        for (String gem : new String[]{"amber", "sapphire", "jade", "amethyst"}) {
            s.add("fine_" + gem);
            s.add("flawless_" + gem);
            s.add("flawed_" + gem);
            s.add("rough_" + gem);
        }
        for (String metal : new String[]{"umber", "tungsten"}) {
            s.add(metal);
            s.add("enchanted_" + metal);
            s.add("refined_" + metal);
        }
        s.add("metals");
        s.add("umber_key");
        s.add("tungsten_key");
        s.add("glacite");
        s.add("enchanted_glacite");
        SUGGESTIONS = List.copyOf(s);
    }

    private SuggestItems() {
    }

    /** "Fine Jade", "fine_jade", "FINE_JADE_GEM", "fine jade gemstone" → FINE_JADE_GEM. */
    public static String toTag(String input) {
        String tag = input.trim().toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9:]+", "_")
                .replaceAll("^_+|_+$", "");
        tag = tag.replaceAll("_GEMSTONE$", "_GEM");
        String[] parts = tag.split("_");
        if (parts.length == 2 && isGemTier(parts[0]) && isGem(parts[1])) {
            tag += "_GEM";
        }
        return tag;
    }

    /** FINE_JADE_GEM → "Fine Jade Gemstone", ENCHANTED_UMBER → "Enchanted Umber". */
    public static String displayName(String tag) {
        String t = tag.endsWith("_GEM") ? tag.substring(0, tag.length() - 4) + "_GEMSTONE" : tag;
        StringBuilder sb = new StringBuilder();
        for (String word : t.split("_")) {
            if (word.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    private static boolean isGemTier(String s) {
        for (String t : GEM_TIERS) if (t.equals(s)) return true;
        return false;
    }

    private static boolean isGem(String s) {
        for (String g : GEMS) if (g.equals(s)) return true;
        return false;
    }
}
