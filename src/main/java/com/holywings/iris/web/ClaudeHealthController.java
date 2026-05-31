package com.holywings.iris.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Isolated health check that proves the Spring AI -> Claude round-trip works, with NO Iris logic
 * on top. This is the one thing we want green before the guest parser (Part 2) is built.
 *
 * Degrades gracefully by design: a missing/blank API key or any call failure returns HTTP 200
 * with {@code ok:false} and a short message — never a 500, never the API key or a stack trace in
 * the response body. The full error is logged server-side at WARN. A missing key is detected up
 * front (so the message is clear), which is also why a keyless boot is fine: the key is only
 * needed to actually call Claude, not to start the app.
 */
@RestController
public class ClaudeHealthController {

    private static final Logger log = LoggerFactory.getLogger(ClaudeHealthController.class);

    private static final String SYSTEM_PROMPT = "Reply with exactly one short sentence.";
    private static final String USER_PROMPT = "Say hello and name yourself in one sentence.";

    private final ChatClient chatClient;
    private final String model;
    private final String apiKey;

    public ClaudeHealthController(
            ChatClient.Builder chatClientBuilder,
            @Value("${spring.ai.anthropic.chat.model:unknown}") String model,
            @Value("${spring.ai.anthropic.api-key:}") String apiKey) {
        this.chatClient = chatClientBuilder.build();
        this.model = model;
        this.apiKey = apiKey;
    }

    @GetMapping(path = "/api/claude-health", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> health() {
        // No-key path: short-circuit with a clear message rather than letting the call 401.
        if (apiKey == null || apiKey.isBlank()) {
            log.info("GET /api/claude-health -> ok=false (no API key configured) model={}", model);
            return body(false, "no API key configured (set ANTHROPIC_API_KEY)", null);
        }

        try {
            String reply = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(USER_PROMPT)
                    .call()
                    .content();
            log.info("GET /api/claude-health -> ok=true model={}", model);
            return body(true, null, reply);
        } catch (Exception e) {
            // Log the full error (with stack trace) server-side; expose only the type to the client
            // so neither the key nor internals leak into the response body.
            log.warn("GET /api/claude-health -> ok=false model={}: {}", model, e.toString(), e);
            return body(false, "claude call failed: " + e.getClass().getSimpleName(), null);
        }
    }

    /** Build the JSON body. Map keys are emitted verbatim (the SNAKE_CASE strategy applies to POJO
     *  property names, not Map keys), so they stay exactly ok/model/reply/error. */
    private Map<String, Object> body(boolean ok, String error, String reply) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", ok);
        out.put("model", model);
        if (ok) {
            out.put("reply", reply);
        } else {
            out.put("error", error);
        }
        return out;
    }
}
