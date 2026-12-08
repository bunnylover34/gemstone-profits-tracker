package dev.gemtracker.suggest;

import java.util.List;

/** One AI provider (Claude or Gemini). Implementations are stateless apart from their HTTP client. */
public interface AiClient {
    /** Model reply: its text plus any web pages the provider's search tool used. */
    record Reply(String text, List<Source> sources, boolean searched) {
    }

    record Source(String title, String uri) {
    }

    /** A provider error with a message that is safe and useful to show in chat. */
    final class AiException extends Exception {
        public final int status;

        public AiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /**
     * Sends one prompt. With {@code webSearch} the provider's search tool is tried first and, if the
     * model or key refuses it, the request is repeated without it.
     */
    Reply generate(String apiKey, String model, String prompt, boolean webSearch) throws Exception;
}
