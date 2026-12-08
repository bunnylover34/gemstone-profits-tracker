package dev.gemtracker.track;

import dev.gemtracker.data.Category;
import dev.gemtracker.data.Commodity;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads Hypixel's {@code [Sacks] +N items. (Last 30s.)} chat messages. The per-item amounts are in
 * the message's hover text ("Added items: +160 Umber (Mining Sack) ..."), so this reads that and
 * converts every tracked item to units of the lower tier (Enchanted metals / Fine gems).
 */
public final class SackParser {
    private static final Pattern LINE = Pattern.compile("^\\s*\\+\\s*([\\d,]+)\\s+(.+?)\\s*$");

    private SackParser() {
    }

    /** One matched item: which commodity, and how many lower-tier units one of it is worth. */
    public record Match(Commodity item, double lowUnitsEach) {
    }

    /** True for the sack summary message itself. */
    public static boolean isSackMessage(String plain) {
        return plain.stripLeading().startsWith("[Sacks]");
    }

    /** Lower-tier units added per commodity, or an empty map if this isn't a sack message with tracked items. */
    public static Map<Commodity, Double> parse(Component message) {
        Map<Commodity, Double> out = new EnumMap<>(Commodity.class);
        if (!isSackMessage(message.getString())) return out;
        StringBuilder hover = new StringBuilder();
        collectHover(message, hover);
        for (Map.Entry<Commodity, Double> e : parseHover(hover.toString()).entrySet()) out.put(e.getKey(), e.getValue());
        return out;
    }

    /** The parsing part, split out so it can be tested on plain text. */
    public static Map<Commodity, Double> parseHover(String hover) {
        Map<Commodity, Double> out = new EnumMap<>(Commodity.class);
        String text = hover;
        int removed = text.toLowerCase(Locale.ROOT).indexOf("removed items");
        if (removed >= 0) text = text.substring(0, removed); // ignore what left the sack
        for (String raw : text.split("\\R")) {
            Matcher m = LINE.matcher(raw);
            if (!m.matches()) continue;
            long amount;
            try {
                amount = Long.parseLong(m.group(1).replace(",", ""));
            } catch (NumberFormatException e) {
                continue;
            }
            Match match = match(m.group(2));
            if (match != null) out.merge(match.item(), amount * match.lowUnitsEach(), Double::sum);
        }
        return out;
    }

    /** "Umber" -> 1/160 Enchanted, "Refined Tungsten" -> 160 Enchanted, "Rough Jade Gemstone" -> 1/6400 Fine, ... */
    public static Match match(String rawName) {
        String name = rawName.replaceAll("\\(.*?\\)", "").strip().toLowerCase(Locale.ROOT);
        name = name.replaceAll("\\s+gemstone$", "").replaceAll("\\s+gem$", "");
        for (Commodity c : Commodity.values()) {
            String base = c.displayName.toLowerCase(Locale.ROOT);
            if (c.category == Category.DWARVEN_METALS) {
                if (name.equals(base)) return new Match(c, 1.0 / c.category.ratio);
                if (name.equals("enchanted " + base)) return new Match(c, 1);
                if (name.equals("refined " + base)) return new Match(c, c.category.ratio);
            } else {
                if (name.equals("rough " + base)) return new Match(c, 1.0 / (c.category.ratio * c.category.ratio));
                if (name.equals("flawed " + base)) return new Match(c, 1.0 / c.category.ratio);
                if (name.equals("fine " + base)) return new Match(c, 1);
                if (name.equals("flawless " + base)) return new Match(c, c.category.ratio);
            }
        }
        return null;
    }

    private static void collectHover(Component c, StringBuilder out) {
        if (c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText st) {
            out.append(st.value().getString()).append('\n');
        }
        for (Component sibling : c.getSiblings()) collectHover(sibling, out);
    }
}
