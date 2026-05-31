package com.holywings.iris.web;

import com.holywings.iris.filter.GuestRequest;
import com.holywings.iris.parser.GuestIntentParser;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Isolated probe for the guest parser: free text -> structured {@link GuestRequest}, so we can
 * eyeball the extraction ALONE before chaining parser -> matcher (same discipline that proved the
 * structured /api/match before any LLM was involved).
 *
 * Deliberately does NOT call the matcher. Stateless. Graceful by construction: blank/absent text
 * yields the empty GuestRequest (the parser short-circuits without calling Claude); a malformed
 * body is handled by {@link WebExceptionHandler} (400, not 500).
 */
@RestController
public class ParseController {

    private final GuestIntentParser parser;

    public ParseController(GuestIntentParser parser) {
        this.parser = parser;
    }

    /** Minimal request shape: {"text": "<free text>"}. */
    public record ParseRequest(String text) {}

    @PostMapping(
            path = "/api/parse",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public GuestRequest parse(@RequestBody ParseRequest request) {
        String text = request == null ? null : request.text();
        return parser.parse(text);
    }
}
