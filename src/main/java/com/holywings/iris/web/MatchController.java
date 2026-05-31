package com.holywings.iris.web;

import com.holywings.iris.filter.GuestRequest;
import com.holywings.iris.filter.ScoredVenue;
import com.holywings.iris.filter.VenueMatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * HTTP entry point for venue matching: proves the path HTTP -> {@link VenueMatcher} -> ranked
 * venues with structured, predictable input.
 *
 * This endpoint intentionally takes an already-parsed {@link GuestRequest} (the controlled
 * vocabulary), NOT free text. The free-text -> GuestRequest parser (the first LLM call) is a
 * later brick; keeping this endpoint structured lets us validate scoring deterministically.
 *
 * Stateless singleton: the only field is the injected matcher, so it is safe to call
 * concurrently. Null fields in the body are valid (a vague guest) and are handled by the
 * matcher, so there is deliberately no bean-validation here.
 */
@RestController
public class MatchController {

    private static final Logger log = LoggerFactory.getLogger(MatchController.class);

    private final VenueMatcher venueMatcher;

    public MatchController(VenueMatcher venueMatcher) {
        this.venueMatcher = venueMatcher;
    }

    @PostMapping(
            path = "/api/match",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public MatchResponse match(@RequestBody GuestRequest request) {
        List<ScoredVenue> ranked = venueMatcher.match(request);

        List<MatchResponse.Match> matches = MatchResponse.toMatches(ranked);

        if (log.isInfoEnabled()) {
            String top = matches.isEmpty()
                    ? "none"
                    : matches.getFirst().venueId() + "(" + matches.getFirst().score() + ")";
            log.info("POST /api/match city={} occasions={} -> {} matches, top={}",
                    request.city(), request.occasions(), matches.size(), top);
        }

        return new MatchResponse(matches);
    }
}
