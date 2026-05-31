package com.holywings.iris.model;

import java.util.List;

/**
 * The clean, prompt-facing venue model.
 *
 * Deliberately has NO _confidence / _sources fields. Those exist in the raw JSON as
 * build-time trust metadata ("how do you know this?") and must never reach the Claude
 * prompt. By omitting them from this record entirely, they are physically incapable of
 * leaking into Iris's context, rather than relying on a convention to strip them later.
 *
 * The filter keys (vibeTags, bestFor, notIdealFor, groupSizeFit) are validated against the
 * frozen enum (see VocabularyValidator) on startup. Everything else is free-text prose that
 * Iris reasons over.
 */
// Unknown JSON keys (_confidence/_sources) are tolerated and dropped by the loader's ObjectMapper.
public record Venue(
        String id,
        String brand,
        String name,
        String city,
        String area,
        String address,
        String hours,
        String category,
        String concept,

        // ---- FILTER KEYS (validated against the enum) ----
        List<String> vibeTags,
        List<String> bestFor,
        List<String> notIdealFor,
        List<String> groupSizeFit,

        // ---- PROSE (free-text, injected for Iris to reason over) ----
        String roomFeel,
        String music,
        EnergyCurve energyCurve,
        Seating seating,
        String capacityFeel,
        String priceFeel,
        String signature,
        String theWowLine,
        String irisMatchReasoning,
        String irisUpsellGate,
        String irisEqNotes,
        String practicalNotes
) {
    public record EnergyCurve(String early, String peak) {}

    public record Seating(
            boolean hasBooths,
            boolean hasBar,
            boolean hasOutdoor,
            String bestTableNote
    ) {}
}
