package dev.gemtracker.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.data.Basis;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Category;
import dev.gemtracker.data.MoneyForm;
import dev.gemtracker.hud.Visibility;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Persisted to {@code .minecraft/config/gemtracker.json}. */
public final class GemTrackerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("gemtracker.json");

    public static final float MIN_SCALE = 0.5f;
    public static final float MAX_SCALE = 3.0f;

    public boolean enabled = true;

    /** Where the HUD shows up: only in your inventory (default), in any menu, or always. */
    public Visibility visibility = Visibility.INVENTORY;

    /**
     * Top-left corner of the HUD as a fraction (0.0–1.0) of the GUI-scaled window size, so the
     * element stays in the same relative place for every GUI Scale and window resolution.
     */
    public double hudX = 0.01;
    public double hudY = 0.25;
    public float scale = 1.0f;

    /** The items-per-hour counter: its own on-screen position (fractions of the screen) and scale. */
    public boolean counterEnabled = true;
    /** Where the counter shows up (independent of the comparison panel): always by default. */
    public Visibility counterVisibility = Visibility.ALWAYS;
    public double counterX = 0.01;
    public double counterY = 0.60;
    public float counterScale = 1.0f;

    /** The coins-per-hour line: plain white "56.7M/h", its own position, scale and Show setting. */
    public boolean moneyEnabled = true;
    public Visibility moneyVisibility = Visibility.ALWAYS;
    public double moneyX = 0.01;
    public double moneyY = 0.72;
    public float moneyScale = 1.0f;
    /** Sell Offer or Insta-Sell prices. */
    public PriceMode moneyPrice = PriceMode.SELL_OFFER;
    /** Value your items as Enchanted/Fine, Refined/Flawless or Keys. */
    public MoneyForm moneyForm = MoneyForm.ENCHANTED;

    public Category category = Category.MF_GEMS;
    public Basis basis = Basis.LOW;

    /** Hybrid metal: Umber share (0–100) used when {@link #hybridAuto} is off or there is no mining data yet. */
    public int hybridUmber = 50;
    /** Hybrid metal: use the Umber/Tungsten split you actually mine (from the counter) when it is known. */
    public boolean hybridAuto = true;

    public PriceMode priceMode = PriceMode.INSTA_SELL;
    public boolean compact = false;

    /** true ⇒ 27.3k / 36.5M, false ⇒ 27,344.2 */
    public boolean shortNumbers = true;
    /** 0–2 decimal places. */
    public int decimals = 1;

    /** Bazaar sell tax in percent. 1.25 by default, 1.125 / 1.0 with the Bazaar Flipper upgrade. */
    public double taxPercent = 1.25;

    public static GemTrackerConfig load() {
        if (Files.exists(PATH)) {
            try (Reader reader = Files.newBufferedReader(PATH)) {
                GemTrackerConfig cfg = GSON.fromJson(reader, GemTrackerConfig.class);
                if (cfg != null) {
                    cfg.sanitize();
                    return cfg;
                }
            } catch (Exception e) {
                GemTrackerClient.LOGGER.error("[Price Comparison] Could not read {}, using defaults", PATH, e);
            }
        }
        GemTrackerConfig cfg = new GemTrackerConfig();
        cfg.save();
        return cfg;
    }

    public void save() {
        sanitize();
        try {
            Files.createDirectories(PATH.getParent());
            Path tmp = PATH.resolveSibling(PATH.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                GSON.toJson(this, writer);
            }
            Files.move(tmp, PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            GemTrackerClient.LOGGER.error("[Price Comparison] Could not save {}", PATH, e);
        }
    }

    /** Umber's share (0–1) of the Hybrid metal: your measured split if known and enabled, else the chosen one. */
    public double umberShare() {
        if (hybridAuto) {
            double measured = dev.gemtracker.track.MiningCounter.umberShare();
            if (!Double.isNaN(measured)) return measured;
        }
        return hybridUmber / 100.0;
    }

    /** "Auto" or "60% Umber". */
    public String hybridLabel() {
        return hybridAuto ? "Auto" : hybridUmber + "% Umber";
    }

    /** Auto → 0% → 10% … → 100% → Auto. */
    public void cycleHybrid() {
        if (hybridAuto) {
            hybridAuto = false;
            hybridUmber = 0;
        } else if (hybridUmber >= 100) {
            hybridAuto = true;
        } else {
            hybridUmber = Math.min(100, (hybridUmber / 10 + 1) * 10);
        }
    }

    /** Keys exist for metals only: fall back to the lower tier when the category has none. */
    public void fixBasis() {
        if (basis != null && category != null && !basis.supports(category)) basis = Basis.LOW;
    }

    private void sanitize() {
        hudX = clamp01(hudX);
        hudY = clamp01(hudY);
        counterX = clamp01(counterX);
        counterY = clamp01(counterY);
        moneyX = clamp01(moneyX);
        moneyY = clamp01(moneyY);
        if (!(moneyScale >= MIN_SCALE && moneyScale <= MAX_SCALE)) moneyScale = 1.0f;
        if (moneyVisibility == null) moneyVisibility = Visibility.ALWAYS;
        if (moneyPrice == null) moneyPrice = PriceMode.SELL_OFFER;
        if (moneyForm == null) moneyForm = MoneyForm.ENCHANTED;
        if (!(counterScale >= MIN_SCALE && counterScale <= MAX_SCALE)) counterScale = 1.0f;
        if (!(scale >= MIN_SCALE && scale <= MAX_SCALE)) scale = Math.clamp(Float.isNaN(scale) ? 1f : scale, MIN_SCALE, MAX_SCALE);
        if (category == null) category = Category.MF_GEMS;
        if (visibility == null) visibility = Visibility.INVENTORY;
        if (counterVisibility == null) counterVisibility = Visibility.ALWAYS;
        if (basis == null) basis = Basis.LOW;
        fixBasis();
        hybridUmber = Math.clamp(hybridUmber, 0, 100);
        if (priceMode == null) priceMode = PriceMode.INSTA_SELL;
        decimals = Math.clamp(decimals, 0, 2);
        if (!(taxPercent >= 0 && taxPercent < 100)) taxPercent = 1.25;
    }

    private static double clamp01(double v) {
        return Double.isNaN(v) ? 0 : Math.clamp(v, 0.0, 1.0);
    }
}
