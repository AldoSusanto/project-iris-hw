package com.holywings.iris.loader;

import java.util.Set;

/**
 * The frozen controlled vocabulary — the code mirror of vocabulary.md.
 *
 * These are the closed value lists for the RAG-lite filter keys. They are the join keys
 * between a guest's parsed request and the venue set, so a typo or synonym = a venue
 * silently dropped from matching. VocabularyValidator checks every venue's filter-key
 * values against these on startup and fails the build loud on any miss.
 *
 * IF YOU CHANGE THESE: change vocabulary.md too. The doc is the human source of truth;
 * this is the enforced mirror. They must not drift.
 *
 * v0 frozen set, including the three blessed additions: romantic, food-focused (vibe),
 * dinner-first (occasion).
 */
public final class Vocabulary {

    private Vocabulary() {}

    /** Drives best_for / not_ideal_for, and the set Iris parses guest free-text into. */
    public static final Set<String> OCCASION = Set.of(
            "birthday",
            "milestone",
            "date-romantic",
            "date-casual",
            "group-celebration",
            "after-work",
            "bachelor-bachelorette",
            "client-entertaining",
            "tourist",
            "solo",
            "catch-up-conversation",
            "dinner-first"            // blessed addition
    );

    /** Drives vibe_tags. */
    public static final Set<String> VIBE = Set.of(
            "spectacle",
            "high-energy",
            "premium",
            "glamorous",
            "loud",
            "iconic",
            "intimate",
            "conversation-friendly",
            "beachfront",
            "rooftop",
            "live-music",
            "casual",
            "late-night",
            "romantic",              // blessed addition
            "food-focused"           // blessed addition
    );

    /** Separate flag — keeps size-matching out of free-text capacity_feel. */
    public static final Set<String> GROUP_SIZE = Set.of(
            "solo",
            "pair",
            "small-group",
            "large-group"
    );
}
