package com.holywings.iris.parser;

import com.holywings.iris.filter.GuestRequest;
import com.holywings.iris.loader.Vocabulary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The first real Iris use of Claude: free-text guest input -> a structured {@link GuestRequest}
 * whose values are drawn ONLY from the frozen {@link Vocabulary}.
 *
 * Does exactly ONE job — text to intent. It does NOT generate Iris's conversational reply (a later
 * brick). Three guarantees keep it safe to put in front of the matcher:
 *   1. Vocabulary-injected prompt: the allowed values are read from {@link Vocabulary} at runtime
 *      and built into the system prompt, so changing the vocabulary changes the prompt automatically.
 *   2. Post-parse sanitize: any value the model emits that isn't in the frozen vocabulary is dropped
 *      (defense in depth — the matcher then only ever sees in-vocab values).
 *   3. Graceful fallback: a missing key, a failed call, or a binding error returns an empty
 *      GuestRequest (which the matcher reads as "vague guest -> all venues"), never an exception.
 *
 * Opts UP to Sonnet for THIS call via per-call options; the global default (Haiku) is unchanged and
 * stays available for cheap calls. A parsing miss silently cascades into wrong venue matches, so the
 * extra intent-extraction nuance is worth it here.
 */
@Component
public class GuestIntentParser {

    private static final Logger log = LoggerFactory.getLogger(GuestIntentParser.class);

    /** Sonnet for nuanced intent extraction. Dateless id is canonical for Claude 4.6+. */
    private static final String PARSER_MODEL = "claude-sonnet-4-6";

    private static final int PREVIEW_LEN = 60;

    private final ChatClient chatClient;
    private final String apiKey;
    private final String systemPrompt;

    public GuestIntentParser(
            ChatClient.Builder chatClientBuilder,
            @Value("${spring.ai.anthropic.api-key:}") String apiKey) {
        this.chatClient = chatClientBuilder.build();
        this.apiKey = apiKey;
        this.systemPrompt = buildSystemPrompt();
    }

    /**
     * Parse free guest text into a clean, in-vocabulary {@link GuestRequest}. Never throws:
     * blank input and any failure both degrade to the empty (all-null/empty) request.
     */
    public GuestRequest parse(String freeText) {
        if (freeText == null || freeText.isBlank()) {
            log.info("parse: (blank input) -> empty GuestRequest (no Claude call)");
            return empty();
        }
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("parse: no API key configured -> empty GuestRequest (set ANTHROPIC_API_KEY)");
            return empty();
        }

        try {
            GuestRequest raw = chatClient.prompt()
                    .options(ChatOptions.builder().model(PARSER_MODEL).temperature(0.0))
                    .system(systemPrompt)
                    .user(freeText)
                    .call()
                    .entity(GuestRequest.class);

            GuestRequest clean = sanitize(raw);
            log.info("parse: \"{}\" -> occasions={} vibes={} size={} city={}",
                    preview(freeText), clean.occasions(), clean.vibes(), clean.groupSize(), clean.city());
            return clean;
        } catch (Exception e) {
            // Full error (with stack trace) server-side; nothing sensitive in the message.
            log.warn("parse: \"{}\" -> failed ({}), returning empty GuestRequest",
                    preview(freeText), e.getClass().getSimpleName(), e);
            return empty();
        }
    }

    /**
     * Defense in depth: keep only values that are in the frozen vocabulary, so the matcher never
     * sees an off-vocab value (a hallucinated tag wouldn't match anyway, but this keeps the
     * extracted intent and the logs honest). Dropped values are logged at DEBUG for prompt tuning.
     */
    private GuestRequest sanitize(GuestRequest raw) {
        if (raw == null) {
            return empty();
        }
        List<String> occasions = keepInVocab(raw.occasions(), Vocabulary.OCCASION, "occasion");
        List<String> vibes = keepInVocab(raw.vibes(), Vocabulary.VIBE, "vibe");

        String groupSize = raw.groupSize();
        if (groupSize != null && !Vocabulary.GROUP_SIZE.contains(groupSize)) {
            log.debug("sanitize: dropped off-vocab groupSize '{}'", groupSize);
            groupSize = null;
        }

        // city is free text (not vocabulary-controlled) — pass through as-is.
        return new GuestRequest(raw.city(), occasions, vibes, groupSize);
    }

    private List<String> keepInVocab(List<String> values, java.util.Set<String> vocab, String dimension) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<String> kept = new java.util.ArrayList<>();
        for (String v : values) {
            if (v != null && vocab.contains(v)) {
                kept.add(v);
            } else {
                log.debug("sanitize: dropped off-vocab {} '{}'", dimension, v);
            }
        }
        return List.copyOf(kept);
    }

    /** Empty = vague guest. Matcher treats this as "no filters -> return all venues, score 0". */
    private static GuestRequest empty() {
        return new GuestRequest(null, List.of(), List.of(), null);
    }

    private static String preview(String text) {
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return oneLine.length() <= PREVIEW_LEN ? oneLine : oneLine.substring(0, PREVIEW_LEN) + "...";
    }

    /**
     * Build the system prompt with the allowed values injected from {@link Vocabulary} at runtime
     * (sorted for a stable, readable prompt). Editing the vocabulary updates this prompt automatically.
     */
    private static String buildSystemPrompt() {
        return """
                You extract a guest's intent for a night out into a fixed JSON structure.
                Map the guest's free text onto ONLY the controlled vocabulary below. Never invent values.

                occasions: choose zero or more values ONLY from this exact list:
                  %s
                If nothing in the text fits, return an empty list.

                vibes: choose zero or more values ONLY from this exact list:
                  %s
                Map descriptive phrases to the closest values (for example, "lively but we can still talk"
                -> high-energy AND conversation-friendly). Return an empty list if nothing fits.

                groupSize: choose exactly ONE value from this exact list:
                  %s
                based on the party size if stated or implied (solo = 1 person, pair = 2,
                small-group = 3 to 5, large-group = 6 or more). If party size is unknown, use null.

                city: return the BASE city, not a sub-region. If the guest names a district,
                neighborhood, compass-direction area, or development within a city (for example
                "North Jakarta", "South Jakarta", "PIK", "SCBD", "Kuningan", "Senayan", "Canggu"),
                return just the base city it belongs to ("Jakarta", "Bali"). These examples are
                illustrative, not exhaustive: apply the same rule to any district phrasing. Do NOT
                collapse genuinely different cities into one another (Bali stays "Bali", not
                "Jakarta"). City is free text (it is NOT from a list); only set it if a real
                city or location is mentioned, otherwise null.

                Rules:
                - Do not guess values that aren't supported by the text. Under-filling (null or empty
                  list) is correct and safe when the guest is vague.
                - Use the exact vocabulary spellings above. Output must match the requested structure.
                """
                .formatted(sorted(Vocabulary.OCCASION), sorted(Vocabulary.VIBE), sorted(Vocabulary.GROUP_SIZE));
    }

    private static String sorted(java.util.Set<String> vocab) {
        return vocab.stream().sorted().collect(java.util.stream.Collectors.joining(", "));
    }
}
