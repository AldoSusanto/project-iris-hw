package com.holywings.iris.web;

import com.holywings.iris.filter.ScoredVenue;

import java.util.List;

/**
 * The trimmed, prompt-/client-facing shape of a match result.
 *
 * Deliberately NOT the raw {@code List<ScoredVenue>}: that embeds the full {@link
 * com.holywings.iris.model.Venue} (all the prose fields Iris reasons over), which is far more
 * than an HTTP caller needs and bloats the payload. We expose only what identifies and ranks a
 * venue, plus the one-line hook ({@code theWowLine}) and the scoring reasons for transparency.
 *
 * Field names are camelCase in Java; the project-wide SNAKE_CASE strategy renders them as
 * snake_case on the wire (venue_id, matched_reasons, the_wow_line).
 */
public record MatchResponse(List<Match> matches) {

    /** Map matcher output to the trimmed wire shape. Single source of truth shared by the
     *  /api/match and /api/recommend controllers so the projection can't drift between them. */
    public static List<Match> toMatches(List<ScoredVenue> ranked) {
        return ranked.stream().map(Match::from).toList();
    }

    public record Match(
            String venueId,
            String name,
            String area,
            int score,
            List<String> matchedReasons,
            String theWowLine
    ) {
        static Match from(ScoredVenue sv) {
            return new Match(
                    sv.venue().id(),
                    sv.venue().name(),
                    sv.venue().area(),
                    sv.score(),
                    sv.matchedReasons(),
                    sv.venue().theWowLine());
        }
    }
}
