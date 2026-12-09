package dev.gemtracker.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.gemtracker.GemTrackerClient;
import dev.gemtracker.data.Basis;
import dev.gemtracker.data.BazaarPrice.PriceMode;
import dev.gemtracker.data.Category;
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

    public Category category = Category.MF_GEMS;
    public Basis basis = Basis.LOW;

    /** Hybrid basis: percentage of lower-tier units converted to the upper tier (rest sold as-is). 0–100. */
    public int hybridSplit = 50;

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

    private void sanitize() {
        hudX = clamp01(hudX);
        hudY = clamp01(hudY);
        counterX = clamp01(counterX);
        counterY = clamp01(counterY);
        if (!(counterScale >= MIN_SCALE && counterScale <= MAX_SCALE)) counterScale = 1.0f;
        if (!(scale >= MIN_SCALE && scale <= MAX_SCALE)) scale = Math.clamp(Float.isNaN(scale) ? 1f : scale, MIN_SCALE, MAX_SCALE);
        if (category == null) category = Category.MF_GEMS;
        if (visibility == null) visibility = Visibility.INVENTORY;
        if (counterVisibility == null) counterVisibility = Visibility.ALWAYS;
        if (basis == null) basis = Basis.LOW;
        hybridSplit = Math.clamp(hybridSplit, 0, 100);
        if (priceMode == null) priceMode = PriceMode.INSTA_SELL;
        decimals = Math.clamp(decimals, 0, 2);
        if (!(taxPercent >= 0 && taxPercent < 100)) taxPercent = 1.25;
    }

    private static double clamp01(double v) {
        return Double.isNaN(v) ? 0 : Math.clamp(v, 0.0, 1.0);
    }
}
