package com.holywings.iris.filter;

import com.holywings.iris.loader.VenueDataLoader;
import com.holywings.iris.model.Venue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The RAG-lite venue filter: scores every venue against a parsed {@link GuestRequest}
 * and returns the handful of best candidates, so the eventual Claude prompt stays
 * small and focused instead of dumping all venues in.
 *
 * Scoring is deterministic (integer points + stable tie-break) and exhaustively
 * null-safe, so a vague/under-populated guest request never throws and the same
 * request always yields the same ranking. The only hard filter is city; every
 * other dimension is additive scoring.
 *
 * Singleton {@code @Component}: {@link #match} is stateless — the only instance
 * field is the read-only loader, and all working state is local — so it is safe
 * to call concurrently from multiple web requests.
 */
@Component
public class VenueMatcher {

    private static final Logger log = LoggerFactory.getLogger(VenueMatcher.class);

    /** Default number of candidates returned to the prompt builder. */
    private static final int DEFAULT_LIMIT = 5;

    private static final int OCCASION_POINTS = 3;
    private static final int VIBE_POINTS = 1;
    private static final int GROUP_SIZE_POINTS = 2;
    private static final int NOT_IDEAL_PENALTY = -4;

    private final VenueDataLoader loader;

    public VenueMatcher(VenueDataLoader loader) {
        this.loader = loader;
    }

    public List<ScoredVenue> match(GuestRequest request) {
        // Normalize request inputs once (de-duplicated, trimmed, blanks dropped).
        List<String> occasions = clean(request.occasions());
        List<String> vibes = clean(request.vibes());
        String groupSize = trimToNull(request.groupSize());
        String requestCity = trimToNull(request.city());

        List<ScoredVenue> scored = new ArrayList<>();
        for (Venue venue : loader.allVenues()) {
            // Step A — city hard filter (the ONLY hard filter).
            if (requestCity != null && !cityMatches(requestCity, venue.city())) {
                continue;
            }

            // Step B — score the survivor.
            int score = 0;
            List<String> reasons = new ArrayList<>();

            List<String> bestFor = safe(venue.bestFor());
            List<String> vibeTags = safe(venue.vibeTags());
            List<String> groupSizeFit = safe(venue.groupSizeFit());
            List<String> notIdealFor = safe(venue.notIdealFor());

            for (String occasion : occasions) {
                if (bestFor.contains(occasion)) {
                    score += OCCASION_POINTS;
                    reasons.add("occasion:" + occasion + " +" + OCCASION_POINTS);
                }
            }
            for (String vibe : vibes) {
                if (vibeTags.contains(vibe)) {
                    score += VIBE_POINTS;
                    reasons.add("vibe:" + vibe + " +" + VIBE_POINTS);
                }
            }
            if (groupSize != null && groupSizeFit.contains(groupSize)) {
                score += GROUP_SIZE_POINTS;
                reasons.add("size:" + groupSize + " +" + GROUP_SIZE_POINTS);
            }
            for (String occasion : occasions) {
                if (notIdealFor.contains(occasion)) {
                    score += NOT_IDEAL_PENALTY;
                    reasons.add("not-ideal:" + occasion + " " + NOT_IDEAL_PENALTY);
                }
            }

            scored.add(new ScoredVenue(venue, score, List.copyOf(reasons)));
        }

        // Step C — rank (score DESC, then venue id ASC) and take the top N.
        scored.sort(Comparator.comparingInt(ScoredVenue::score).reversed()
                .thenComparing(sv -> sv.venue().id()));
        List<ScoredVenue> result = scored.size() > DEFAULT_LIMIT
                ? new ArrayList<>(scored.subList(0, DEFAULT_LIMIT))
                : scored;

        if (log.isDebugEnabled()) {
            String summary = result.stream()
                    .map(sv -> sv.venue().id() + "=" + sv.score())
                    .collect(Collectors.joining(", "));
            log.debug("match: city={} occasions={} vibes={} groupSize={} -> [{}]",
                    requestCity, occasions, vibes, groupSize, summary);
        }

        return result;
    }

    /** Case-insensitive city compare; null venue city never matches a specified request city. */
    private static boolean cityMatches(String requestCity, String venueCity) {
        if (venueCity == null) {
            return false;
        }
        return requestCity.equalsIgnoreCase(venueCity.trim());
    }

    /** Coalesce a possibly-null list to an empty one before iterating/{@code contains}. */
    private static List<String> safe(List<String> list) {
        return list == null ? List.of() : list;
    }

    /**
     * Normalize a request list for scoring: coalesce null, trim values, drop null/blank
     * entries, and de-duplicate while preserving order (so a duplicated occasion can't
     * double-count). Never mutates the caller's list.
     */
    private static List<String> clean(List<String> list) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String value : safe(list)) {
            String trimmed = trimToNull(value);
            if (trimmed != null) {
                out.add(trimmed);
            }
        }
        return new ArrayList<>(out);
    }

    /** Trim a string, returning null if it is null or blank after trimming. */
    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
