package dev.gemtracker.suggest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal client for Anthropic's Messages API. Needs an API key from console.anthropic.com. */
public final class ClaudeClient implements AiClient {
    private static final String ENDPOINT = "https://api.anthropic.com/v1/messages";
    private static final String VERSION = "2023-06-01";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    @Override
    public Reply generate(String apiKey, String model, String prompt, boolean webSearch) throws Exception {
        if (webSearch) {
            try {
                return send(apiKey, model, prompt, true);
            } catch (AiException e) {
                // 400: search not enabled for this org/model; 429: rate limited. Retry without search.
                if (e.status != 400 && e.status != 429) throw e;
            }
        }
        return send(apiKey, model, prompt, false);
    }

    private Reply send(String apiKey, String model, String prompt, boolean webSearch) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("model", model.trim());
        body.addProperty("max_tokens", 2048);
        body.addProperty("temperature", 0.3);
        JsonArray messages = new JsonArray();
        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        user.addProperty("content", prompt);
        messages.add(user);
        body.add("messages", messages);
        if (webSearch) {
            JsonArray tools = new JsonArray();
            JsonObject tool = new JsonObject();
            tool.addProperty("type", "web_search_20250305");
            tool.addProperty("name", "web_search");
            tool.addProperty("max_uses", 3);
            tools.add(tool);
            body.add("tools", tools);
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .header("x-api-key", apiKey.trim())
                .header("anthropic-version", VERSION)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        int code = response.statusCode();
        if (code != 200) throw new AiException(code, describeError(code, response.body()));

        JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
        StringBuilder text = new StringBuilder();
        Map<String, Source> sources = new LinkedHashMap<>();
        JsonArray content = root.getAsJsonArray("content");
        if (content != null) {
            for (JsonElement el : content) {
                JsonObject block = el.getAsJsonObject();
                String type = block.has("type") ? block.get("type").getAsString() : "";
                if (type.equals("text") && block.has("text")) {
                    text.append(block.get("text").getAsString());
                    JsonArray citations = block.getAsJsonArray("citations");
                    if (citations != null) {
                        for (JsonElement c : citations) addSource(sources, c.getAsJsonObject());
                    }
                } else if (type.equals("web_search_tool_result") && block.get("content") != null && block.get("content").isJsonArray()) {
                    for (JsonElement r : block.getAsJsonArray("content")) addSource(sources, r.getAsJsonObject());
                }
            }
        }
        if (text.isEmpty()) {
            String stop = root.has("stop_reason") && !root.get("stop_reason").isJsonNull() ? root.get("stop_reason").getAsString() : "unknown";
            throw new AiException(200, "Claude returned an empty answer (stop reason: " + stop + ")");
        }
        return new Reply(text.toString(), new ArrayList<>(sources.values()), webSearch);
    }

    private static void addSource(Map<String, Source> sources, JsonObject o) {
        if (!o.has("url") || o.get("url").isJsonNull()) return;
        String url = o.get("url").getAsString();
        String title = o.has("title") && !o.get("title").isJsonNull() ? o.get("title").getAsString() : url;
        sources.putIfAbsent(url, new Source(title, url));
    }

    private static String describeError(int code, String body) {
        String message = "";
        try {
            JsonObject error = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("error");
            if (error != null && error.has("message")) message = error.get("message").getAsString();
        } catch (Exception ignored) {
            // not JSON
        }
        String lower = message.toLowerCase();
        return switch (code) {
            case 401 -> "Anthropic rejected the API key. Check it and set it again with /api claude <key>.";
            case 403 -> "Anthropic refused the request (HTTP 403). " + message;
            case 404 -> "Unknown Claude model. Reset it with /api model " + AiSettings.DEFAULT_CLAUDE_MODEL + ".";
            case 429 -> "Anthropic rate limit reached. Wait a minute and try again.";
            case 400 -> lower.contains("credit balance")
                    ? "Your Anthropic account has no credit. Add some at console.anthropic.com (Plans & Billing)."
                    : "Claude refused the request: " + message;
            case 529 -> "Anthropic is overloaded right now. Try again in a moment.";
            default -> "Claude error HTTP " + code + (message.isEmpty() ? "" : ": " + message);
        };
    }
}
