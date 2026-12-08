package dev.gemtracker.suggest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal client for Google's Gemini {@code generateContent} REST endpoint. */
public final class GeminiClient {
    private static final String ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent";

    /** Model reply: its text plus any web pages Google Search grounding used. */
    public record Reply(String text, List<Source> sources, boolean searched) {
    }

    public record Source(String title, String uri) {
    }

    public static final class GeminiException extends Exception {
        public final int status;

        GeminiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /**
     * Sends one prompt. With {@code webSearch}, Google Search grounding is tried first and, if the
     * model or key refuses it, the request is repeated without it.
     */
    public Reply generate(String apiKey, String model, String prompt, boolean webSearch) throws Exception {
        if (webSearch) {
            try {
                return send(apiKey, model, prompt, true);
            } catch (GeminiException e) {
                // 400: tool not supported by this model; 429: search quota used up. Retry plain.
                if (e.status != 400 && e.status != 429) throw e;
            }
        }
        return send(apiKey, model, prompt, false);
    }

    private Reply send(String apiKey, String model, String prompt, boolean webSearch) throws Exception {
        JsonObject body = new JsonObject();
        JsonArray contents = new JsonArray();
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");
        JsonArray parts = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("text", prompt);
        parts.add(part);
        content.add("parts", parts);
        contents.add(content);
        body.add("contents", contents);

        if (webSearch) {
            JsonArray tools = new JsonArray();
            JsonObject tool = new JsonObject();
            tool.add("google_search", new JsonObject());
            tools.add(tool);
            body.add("tools", tools);
        }
        JsonObject generation = new JsonObject();
        generation.addProperty("temperature", 0.4);
        generation.addProperty("maxOutputTokens", 4096);
        body.add("generationConfig", generation);

        String url = ENDPOINT.formatted(URLEncoder.encode(model.trim(), StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(90))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey.trim())
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        int code = response.statusCode();
        if (code != 200) throw new GeminiException(code, describeError(code, response.body()));

        JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
        JsonArray candidates = root.getAsJsonArray("candidates");
        if (candidates == null || candidates.isEmpty()) {
            String reason = root.has("promptFeedback") ? root.get("promptFeedback").toString() : "no candidates";
            throw new GeminiException(200, "Gemini returned no answer (" + reason + ")");
        }
        JsonObject first = candidates.get(0).getAsJsonObject();
        StringBuilder text = new StringBuilder();
        JsonObject c = first.getAsJsonObject("content");
        if (c != null && c.has("parts")) {
            for (JsonElement p : c.getAsJsonArray("parts")) {
                JsonObject po = p.getAsJsonObject();
                if (po.has("text") && !(po.has("thought") && po.get("thought").getAsBoolean())) {
                    text.append(po.get("text").getAsString());
                }
            }
        }
        if (text.isEmpty()) {
            String finish = first.has("finishReason") ? first.get("finishReason").getAsString() : "unknown";
            throw new GeminiException(200, "Gemini returned an empty answer (finish reason: " + finish + ")");
        }

        Map<String, Source> sources = new LinkedHashMap<>();
        JsonObject grounding = first.getAsJsonObject("groundingMetadata");
        if (grounding != null && grounding.has("groundingChunks")) {
            for (JsonElement chunk : grounding.getAsJsonArray("groundingChunks")) {
                JsonObject web = chunk.getAsJsonObject().getAsJsonObject("web");
                if (web == null || !web.has("uri")) continue;
                String uri = web.get("uri").getAsString();
                String title = web.has("title") ? web.get("title").getAsString() : uri;
                sources.putIfAbsent(title, new Source(title, uri));
            }
        }
        return new Reply(text.toString(), new ArrayList<>(sources.values()), webSearch);
    }

    private static String describeError(int code, String body) {
        String message = "";
        try {
            JsonObject error = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("error");
            if (error != null && error.has("message")) message = error.get("message").getAsString();
        } catch (Exception ignored) {
            // not JSON
        }
        return switch (code) {
            case 400 -> message.toLowerCase().contains("api key")
                    ? "Gemini rejected the API key. Check it and set it again with /api <key>."
                    : "Gemini refused the request: " + message;
            case 401, 403 -> "Gemini rejected the API key (HTTP " + code + "). " + message;
            case 404 -> "Unknown Gemini model. Reset it with /api model " + AiSettings.DEFAULT_MODEL + ".";
            case 429 -> "Gemini free-tier rate limit reached. Wait a minute and try again.";
            default -> "Gemini error HTTP " + code + (message.isEmpty() ? "" : ": " + message);
        };
    }
}
