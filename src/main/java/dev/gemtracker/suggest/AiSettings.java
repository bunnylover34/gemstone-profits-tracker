package dev.gemtracker.suggest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.gemtracker.GemTrackerClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * Gemini settings, kept apart from {@code gemtracker.json} in {@code config/gemtracker-ai.json}
 * so the main config can be shared without leaking the API key.
 */
public final class AiSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("gemtracker-ai.json");

    public static final String DEFAULT_MODEL = "gemini-flash-latest";

    public String apiKey = "";
    public String model = DEFAULT_MODEL;
    /** Let Gemini use Google Search to look up news, patch notes and events. */
    public boolean webSearch = true;

    public boolean hasKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    /** "AIza…x7Q" – enough to recognise the key without revealing it. */
    public String maskedKey() {
        if (!hasKey()) return "not set";
        String k = apiKey.trim();
        return k.length() <= 8 ? "set" : k.substring(0, 4) + "…" + k.substring(k.length() - 3);
    }

    public static AiSettings load() {
        if (Files.exists(PATH)) {
            try (Reader reader = Files.newBufferedReader(PATH)) {
                AiSettings s = GSON.fromJson(reader, AiSettings.class);
                if (s != null) {
                    if (s.model == null || s.model.isBlank()) s.model = DEFAULT_MODEL;
                    if (s.apiKey == null) s.apiKey = "";
                    return s;
                }
            } catch (Exception e) {
                GemTrackerClient.LOGGER.warn("[Price Comparison] Could not read {}", PATH, e);
            }
        }
        return new AiSettings();
    }

    public void save() {
        try {
            Files.createDirectories(PATH.getParent());
            Path tmp = PATH.resolveSibling(PATH.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp)) {
                GSON.toJson(this, writer);
            }
            try {
                Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException | IOException ignored) {
                // Windows: no POSIX permissions
            }
            Files.move(tmp, PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            GemTrackerClient.LOGGER.warn("[Price Comparison] Could not save {}", PATH, e);
        }
    }
}
