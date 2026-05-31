package com.holywings.iris.web;

import com.holywings.iris.filter.GuestRequest;
import com.holywings.iris.filter.ScoredVenue;
import com.holywings.iris.filter.VenueMatcher;
import com.holywings.iris.parser.GuestIntentParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The guest-facing endpoint: free text in -> interpreted intent + ranked venues out. It simply
 * composes the two already-proven halves — {@link GuestIntentParser} then {@link VenueMatcher} —
 * adding no parsing or scoring logic of its own.
 *
 * Graceful by composition, not by extra handling here: blank/absent text and any parser failure
 * (missing key, call/binding error) make the parser return an empty {@link GuestRequest}, which the
 * matcher reads as "vague guest -> all venues at score 0". So this endpoint never 500s on a parse
 * failure and never calls Claude on blank input. Malformed bodies are handled by
 * {@link WebExceptionHandler} (400). Stateless: the only fields are the two injected singletons.
 */
@RestController
public class RecommendController {

    private static final Logger log = LoggerFactory.getLogger(RecommendController.class);

    private static final int PREVIEW_LEN = 60;

    private final GuestIntentParser parser;
    private final VenueMatcher matcher;

    public RecommendController(GuestIntentParser parser, VenueMatcher matcher) {
        this.parser = parser;
        this.matcher = matcher;
    }

    /** Minimal request shape: {"text": "<free guest text>"}. */
    public record RecommendRequest(String text) {}

    @PostMapping(
            path = "/api/recommend",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public RecommendResponse recommend(@RequestBody RecommendRequest request) {
        String text = request == null ? null : request.text();

        GuestRequest interpreted = parser.parse(text);          // free text -> structured intent
        List<ScoredVenue> ranked = matcher.match(interpreted);   // structured intent -> ranked venues
        List<MatchResponse.Match> matches = MatchResponse.toMatches(ranked);

        if (log.isInfoEnabled()) {
            String top = matches.isEmpty()
                    ? "none"
                    : matches.getFirst().venueId() + "(" + matches.getFirst().score() + ")";
            log.info("POST /api/recommend \"{}\" -> occasions={} vibes={} size={} city={} | {} matches, top={}",
                    preview(text), interpreted.occasions(), interpreted.vibes(),
                    interpreted.groupSize(), interpreted.city(), matches.size(), top);
        }

        return new RecommendResponse(interpreted, matches);
    }

    private static String preview(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String oneLine = text.strip().replaceAll("\\s+", " ");
        return oneLine.length() <= PREVIEW_LEN ? oneLine : oneLine.substring(0, PREVIEW_LEN) + "...";
    }
}
