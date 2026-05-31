package com.holywings.iris.conversation;

import java.util.List;

/**
 * What a venue's ops team needs when Iris hands a confirmed booking over. v0 is logged by
 * {@link LoggingBookingNotifier}; a real email/webhook impl can consume the same shape later.
 *
 * Pulled from the current interpreted intent plus the chosen (top-ranked) venue, with a short
 * free-text summary for a human to read at a glance.
 */
public record OpsBrief(
        String venueId,
        String venueName,
        List<String> occasions,
        List<String> vibes,
        String groupSize,
        String city,
        String summary
) {}
