package dev.gemtracker.track;

import dev.gemtracker.GemTrackerClient;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.gemtracker.data.Category;
import dev.gemtracker.data.Commodity;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.HitResult;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.EnumSet;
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

    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("gemtracker-rates.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long SAVE_INTERVAL_MS = 30_000;

    /** Lifetime totals in lower-tier units. Saved to disk and only cleared by {@link #reset()}. */
    private static final Map<Commodity, Double> totals = new EnumMap<>(Commodity.class);
    /** Lifetime mining time per category, so gems and metals each get their own per-hour rate. */
    private static final Map<Category, Long> activeByCategory = new EnumMap<>(Category.class);
    /** Mining time not yet assigned to a category (before the first drop of a session). */
    private static long pendingMillis;
    private static Category currentCategory;
    /** Items collected since the game started: only these get a line on the HUD. */
    private static final EnumSet<Commodity> seen = EnumSet.noneOf(Commodity.class);
    private static boolean dirty;
    private static long lastSave;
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
            debug("sack message -> " + (added.isEmpty() ? "no tracked items (net zero)" : "net " + added));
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
        seen.add(c);
        dirty = true;
        if (currentCategory != c.category) {
            currentCategory = c.category;
        }
        if (pendingMillis > 0) {
            activeByCategory.merge(currentCategory, pendingMillis, Long::sum);
            pendingMillis = 0;
        }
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
            for (Commodity c : Commodity.real()) {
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

        if (isActive(now)) {
            if (currentCategory == null) pendingMillis += step;
            else activeByCategory.merge(currentCategory, step, Long::sum);
            dirty = true;
        }
        if (dirty && now - lastSave > SAVE_INTERVAL_MS) save();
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

    /**
     * Lower-tier units per hour for one commodity: its lifetime total over the time you spent mining
     * its category (Hybrid = Umber + Tungsten). 0 if none were ever collected.
     */
    public static double ratePerHour(Commodity c) {
        if (c.isHybrid()) return ratePerHour(Commodity.UMBER) + ratePerHour(Commodity.TUNGSTEN);
        double total = totals.getOrDefault(c, 0.0);
        if (total <= 0) return 0;
        long millis = activeByCategory.getOrDefault(c.category, 0L);
        if (c.category == currentCategory) millis += pendingMillis;
        return total / (Math.max(millis, MIN_WINDOW_MS) / 3_600_000.0);
    }

    /** Units per hour measured over all your mining time (gems and metals together): for the money line. */
    public static double overallRatePerHour(Commodity c) {
        double total = totals.getOrDefault(c, 0.0);
        if (total <= 0) return 0;
        long millis = pendingMillis;
        for (long m : activeByCategory.values()) millis += m;
        return total / (Math.max(millis, MIN_WINDOW_MS) / 3_600_000.0);
    }

    /** Whether this item has been collected since the game started (so it earns a HUD line). */
    public static boolean hasData(Commodity c) {
        if (c.isHybrid()) return hasData(Commodity.UMBER) && hasData(Commodity.TUNGSTEN);
        return seen.contains(c) && totals.getOrDefault(c, 0.0) > 0;
    }

    /** Umber's share (0–1) of everything Umber + Tungsten you ever collected, or NaN if one is missing. */
    public static double umberShare() {
        double u = totals.getOrDefault(Commodity.UMBER, 0.0);
        double t = totals.getOrDefault(Commodity.TUNGSTEN, 0.0);
        return u > 0 && t > 0 ? u / (u + t) : Double.NaN;
    }

    public static double total(Commodity c) {
        return totals.getOrDefault(c, 0.0);
    }

    public static long activeSeconds() {
        long millis = pendingMillis;
        for (long m : activeByCategory.values()) millis += m;
        return millis / 1000;
    }

    /** Forget every average (e.g. after a gear upgrade). */
    public static void reset() {
        totals.clear();
        activeByCategory.clear();
        seen.clear();
        pendingMillis = 0;
        currentCategory = null;
        lastActivity = Long.MIN_VALUE;
        invMissing.clear();
        save();
    }

    // ---------------------------------------------------------------------------------------------
    // Persistence: the averages survive restarts and only /resetrates clears them
    // ---------------------------------------------------------------------------------------------

    private static final class Saved {
        Map<String, Double> totals = new java.util.HashMap<>();
        Map<String, Long> activeMillis = new java.util.HashMap<>();
    }

    public static void load() {
        if (!Files.exists(PATH)) return;
        try (Reader reader = Files.newBufferedReader(PATH)) {
            Saved saved = GSON.fromJson(reader, Saved.class);
            if (saved == null) return;
            for (Commodity c : Commodity.real()) {
                Double v = saved.totals == null ? null : saved.totals.get(c.name());
                if (v != null && v > 0 && Double.isFinite(v)) totals.put(c, v);
            }
            for (Category cat : Category.values()) {
                Long v = saved.activeMillis == null ? null : saved.activeMillis.get(cat.name());
                if (v != null && v > 0) activeByCategory.put(cat, v);
            }
        } catch (Exception e) {
            GemTrackerClient.LOGGER.error("[Price Comparison] Could not read {}", PATH, e);
        }
    }

    public static void save() {
        dirty = false;
        lastSave = System.currentTimeMillis();
        Saved saved = new Saved();
        totals.forEach((c, v) -> saved.totals.put(c.name(), v));
        activeByCategory.forEach((c, v) -> saved.activeMillis.put(c.name(), v));
        long pending = pendingMillis;
        if (pending > 0 && currentCategory != null) saved.activeMillis.merge(currentCategory.name(), pending, Long::sum);
        try {
            Files.createDirectories(PATH.getParent());
            Path tmp = PATH.resolveSibling(PATH.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                GSON.toJson(saved, writer);
            }
            Files.move(tmp, PATH, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            GemTrackerClient.LOGGER.error("[Price Comparison] Could not save {}", PATH, e);
        }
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
