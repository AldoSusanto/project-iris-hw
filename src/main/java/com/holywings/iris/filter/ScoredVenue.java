package com.holywings.iris.filter;

import com.holywings.iris.model.Venue;

import java.util.List;

/**
 * One ranked row of {@link VenueMatcher} output: a venue, its integer match
 * score, and the human-readable reasons that produced that score.
 *
 * {@code matchedReasons} is for debugging/logging and will later help the prompt
 * builder explain fit. Each entry follows a consistent, short format:
 * {@code "<dimension>:<value> <signedPoints>"}, e.g. {@code "occasion:birthday +3"},
 * {@code "vibe:spectacle +1"}, {@code "size:large-group +2"},
 * {@code "not-ideal:date-romantic -4"}.
 */
public record ScoredVenue(
        Venue venue,
        int score,
        List<String> matchedReasons
) {
}
