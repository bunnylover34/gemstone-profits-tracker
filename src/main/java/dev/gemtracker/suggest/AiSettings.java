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
    public static final String DEFAULT_CLAUDE_MODEL = "claude-sonnet-5-5";

    /** Which provider answers. */
    public enum Provider {
        CLAUDE("Claude"), GEMINI("Gemini");

        public final String displayName;

        Provider(String displayName) {
            this.displayName = displayName;
        }
    }

    /** The active provider: Claude if it has a key, otherwise Gemini. Set with /api use. */
    public Provider provider = Provider.CLAUDE;

    /** Gemini key and model (field names unchanged so existing config files keep working). */
    public String apiKey = "";
    public String model = DEFAULT_MODEL;
    public String claudeKey = "";
    public String claudeModel = DEFAULT_CLAUDE_MODEL;
    /** Let the model use web search to look up news, patch notes and events. */
    public boolean webSearch = true;

    public String key(Provider p) {
        String k = p == Provider.CLAUDE ? claudeKey : apiKey;
        return k == null ? "" : k.trim();
    }

    public void setKey(Provider p, String key) {
        if (p == Provider.CLAUDE) claudeKey = key; else apiKey = key;
    }

    public String model(Provider p) {
        return p == Provider.CLAUDE ? claudeModel : model;
    }

    public void setModel(Provider p, String name) {
        if (p == Provider.CLAUDE) claudeModel = name; else model = name;
    }

    public boolean hasKey(Provider p) {
        return !key(p).isBlank();
    }

    /** The provider /suggest will use: the chosen one if it has a key, else the other one if it does. */
    public Provider active() {
        if (hasKey(provider)) return provider;
        Provider other = provider == Provider.CLAUDE ? Provider.GEMINI : Provider.CLAUDE;
        return hasKey(other) ? other : provider;
    }

    public boolean hasKey() {
        return hasKey(active());
    }

    /** "sk-a…x7Q" – enough to recognise the key without revealing it. */
    public String maskedKey(Provider p) {
        if (!hasKey(p)) return "not set";
        String k = key(p);
        return k.length() <= 8 ? "set" : k.substring(0, 4) + "…" + k.substring(k.length() - 3);
    }

    public static AiSettings load() {
        if (Files.exists(PATH)) {
            try (Reader reader = Files.newBufferedReader(PATH)) {
                AiSettings s = GSON.fromJson(reader, AiSettings.class);
                if (s != null) {
                    if (s.model == null || s.model.isBlank()) s.model = DEFAULT_MODEL;
                    if (s.apiKey == null) s.apiKey = "";
                    if (s.claudeKey == null) s.claudeKey = "";
                    if (s.claudeModel == null || s.claudeModel.isBlank()) s.claudeModel = DEFAULT_CLAUDE_MODEL;
                    if (s.provider == null) s.provider = Provider.CLAUDE;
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
