package dev.gemtracker.track;

import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.data.Commodity;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.HitResult;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Items mined per hour, in lower-tier units (Enchanted metals / Fine gems).
 *
 * <p>Amounts come from the {@code [Sacks]} chat messages. The clock only runs while you are mining:
 * it stops {@link #OUTSIDE_TIMEOUT_MS} after you last broke/hit a block (or last received a tracked
 * item, from a sack message or straight into your inventory), or {@link #SHAFT_TIMEOUT_MS} when you are in a Glacite Mineshaft, and resumes as soon as
 * you mine again. All methods run on the client thread.
 */
public final class MiningCounter {
    public static final long OUTSIDE_TIMEOUT_MS = 5_000;
    public static final long SHAFT_TIMEOUT_MS = 15_000;
    /** Don't divide by less than this, so the first drop doesn't show an absurd rate. */
    private static final long MIN_WINDOW_MS = 30_000;
    /** One drop/message worth more than this many lower-tier units is a bulk transfer, not mining. */
    private static final double MAX_SINGLE_EVENT = 5_000;
    /** An inventory increase right after a decrease of the same item is a resync/move, not a drop. */
    private static final long RESTORE_WINDOW_MS = 5_000;
    private static final long MAX_TICK_STEP_MS = 250;

    private static final Map<Commodity, Double> totals = new EnumMap<>(Commodity.class);
    private static long activeMillis;
    private static long lastActivity = Long.MIN_VALUE;
    private static long lastTick;
    private static boolean inShaft;
    private static int ticks;
    private static boolean debug;

    private MiningCounter() {
    }

    // ---------------------------------------------------------------------------------------------
    // Inputs
    // ---------------------------------------------------------------------------------------------

    public static void onChat(Component message, boolean overlay) {
        if (overlay) return;
        Map<Commodity, Double> added = SackParser.parse(message);
        if (SackParser.isSackMessage(message.getString())) {
            debug("sack message -> " + (added.isEmpty() ? "no tracked items" : added));
        }
        if (added.isEmpty()) return;
        boolean any = false;
        for (Map.Entry<Commodity, Double> e : added.entrySet()) any |= credit(e.getKey(), e.getValue(), "sack");
        if (any) touch(); // a drop means you were mining: resume the clock
    }

    /** Adds to the totals unless it looks like a bulk transfer. Returns whether it was counted. */
    private static boolean credit(Commodity c, double units, String source) {
        if (units <= 0) return false;
        if (units > MAX_SINGLE_EVENT) {
            debug(source + ": ignored " + c + " +" + Math.round(units) + " (too big for one drop, bulk transfer?)");
            return false;
        }
        totals.merge(c, units, Double::sum);
        debug(source + ": +" + Math.round(units * 100) / 100.0 + " " + c);
        return true;
    }

    // Mob drops, corpse loot and anything else that lands straight in the inventory (not a sack).
    private static final Map<Commodity, Double> invLast = new EnumMap<>(Commodity.class);
    private static final Map<Commodity, Double> invMissing = new EnumMap<>(Commodity.class);
    private static long invMissingAt;
    private static boolean invReady;

    private static Map<Commodity, Double> scanInventory(Minecraft mc) {
        Map<Commodity, Double> out = new EnumMap<>(Commodity.class);
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var stack = inv.getItem(i);
            if (stack.isEmpty()) continue;
            SackParser.Match m = SackParser.match(stack.getHoverName().getString());
            if (m != null) out.merge(m.item(), stack.getCount() * m.lowUnitsEach(), Double::sum);
        }
        return out;
    }

    private static void trackInventory(Minecraft mc, long now) {
        Map<Commodity, Double> cur = scanInventory(mc);
        boolean countable = mc.gui.screen() == null; // chests/menus move items around: don't count those
        if (invReady && countable) {
            boolean any = false;
            for (Commodity c : Commodity.values()) {
                double d = cur.getOrDefault(c, 0.0) - invLast.getOrDefault(c, 0.0);
                if (Math.abs(d) < 1e-9) continue;
                if (d < 0) {
                    invMissing.merge(c, -d, Double::sum);
                    invMissingAt = now;
                } else {
                    double missing = now - invMissingAt <= RESTORE_WINDOW_MS ? invMissing.getOrDefault(c, 0.0) : 0;
                    double used = Math.min(missing, d);
                    if (used > 0) invMissing.put(c, missing - used);
                    any |= credit(c, d - used, "inventory");
                }
            }
            if (any) touch();
        }
        if (now - invMissingAt > RESTORE_WINDOW_MS) invMissing.clear();
        invLast.clear();
        invLast.putAll(cur);
        invReady = true;
    }

    /** Call every client tick. */
    public static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        long step = lastTick == 0 ? 0 : Math.min(now - lastTick, MAX_TICK_STEP_MS);
        lastTick = now;

        if (mc.player == null || mc.level == null) {
            invReady = false;
            return;
        }
        trackInventory(mc, now);
        if (++ticks % 20 == 0) updateArea(mc);

        boolean mining = mc.gui.screen() == null
                && mc.options.keyAttack.isDown()
                && mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.BLOCK;
        if (mining) touch();

        if (isActive(now)) activeMillis += step;
    }

    private static void touch() {
        lastActivity = System.currentTimeMillis();
    }

    private static void updateArea(Minecraft mc) {
        if (mc.getConnection() == null) return;
        for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
            Component name = info.getTabListDisplayName();
            if (name == null) continue;
            String s = name.getString().strip();
            if (s.regionMatches(true, 0, "Area:", 0, 5)) {
                boolean shaft = s.toLowerCase(Locale.ROOT).contains("mineshaft");
                if (shaft != inShaft) debug("area: " + s + " -> " + (shaft ? "mineshaft (15s timeout)" : "outside (5s timeout)"));
                inShaft = shaft;
                return;
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // State
    // ---------------------------------------------------------------------------------------------

    public static long timeoutMillis() {
        return inShaft ? SHAFT_TIMEOUT_MS : OUTSIDE_TIMEOUT_MS;
    }

    private static boolean isActive(long now) {
        return lastActivity != Long.MIN_VALUE && now - lastActivity <= timeoutMillis();
    }

    public static boolean isActive() {
        return isActive(System.currentTimeMillis());
    }

    public static boolean inShaft() {
        return inShaft;
    }

    /** Lower-tier units per hour for one commodity, or 0 if none were collected yet. */
    public static double ratePerHour(Commodity c) {
        double total = totals.getOrDefault(c, 0.0);
        if (total <= 0) return 0;
        double hours = Math.max(activeMillis, MIN_WINDOW_MS) / 3_600_000.0;
        return total / hours;
    }

    public static boolean hasData(Commodity c) {
        return totals.getOrDefault(c, 0.0) > 0;
    }

    public static double total(Commodity c) {
        return totals.getOrDefault(c, 0.0);
    }

    public static long activeSeconds() {
        return activeMillis / 1000;
    }

    public static void reset() {
        totals.clear();
        activeMillis = 0;
        lastActivity = Long.MIN_VALUE;
        invMissing.clear();
    }

    // ---------------------------------------------------------------------------------------------
    // Debug (/tracker counter debug)
    // ---------------------------------------------------------------------------------------------

    public static boolean toggleDebug() {
        debug = !debug;
        return debug;
    }

    private static void debug(String message) {
        if (!debug) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(dev.gemtracker.command.GemCommands.prefix()
                    .append(Component.literal("[counter] " + message).withStyle(ChatFormatting.DARK_GRAY)));
        }
        GemTrackerClient.LOGGER.info("[Price Comparison] [counter] {}", message);
    }
}
