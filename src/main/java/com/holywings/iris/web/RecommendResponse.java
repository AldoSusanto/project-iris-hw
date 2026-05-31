package com.holywings.iris.web;

import com.holywings.iris.filter.GuestRequest;

import java.util.List;

/**
 * The guest-facing recommend payload: both halves of the interpretation, returned together.
 *
 * {@code interpreted} is what the parser understood (the controlled-vocabulary {@link GuestRequest});
 * {@code matches} is the ranked, trimmed venue list. Returning both is the demo's "here's what I
 * understood -> here's what I'd pick" moment, and it makes a bad result diagnosable: misparse
 * (wrong {@code interpreted}) vs mismatch (right intent, odd venues).
 */
public record RecommendResponse(
        GuestRequest interpreted,
        List<MatchResponse.Match> matches
) {}
