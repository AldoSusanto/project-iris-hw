package com.holywings.iris.filter;

import java.util.List;

/**
 * The parsed guest intent fed into the {@link VenueMatcher}.
 *
 * All list fields use the SAME controlled vocabulary as the venue filter keys
 * (see {@code Vocabulary.java}). This record is intentionally permissive: the
 * guest parser that produces it (built later) may emit a vague guest — a null
 * city, null/empty lists, a null groupSize. That is a valid, expected state.
 *
 * No null-rejection and no vocabulary validation happen here. Normalization and
 * graceful "no match" behavior are the matcher's responsibility: a stray
 * out-of-vocabulary value simply scores zero rather than throwing.
 */
public record GuestRequest(
        String city,              // nullable; e.g. "Jakarta". Matched case-insensitively.
        List<String> occasions,   // vocabulary OCCASION values; may be null or empty
        List<String> vibes,       // vocabulary VIBE values; may be null or empty
        String groupSize          // nullable; one of vocabulary GROUP_SIZE values
) {
}
