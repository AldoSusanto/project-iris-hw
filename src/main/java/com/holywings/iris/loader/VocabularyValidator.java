package com.holywings.iris.loader;

import com.holywings.iris.model.Venue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates venue filter keys against the frozen Vocabulary.
 *
 * Design choice: collect ALL errors across ALL venues, then throw once with the full list.
 * This means one boot tells you every typo to fix, instead of fix-one-reboot-find-the-next.
 * With 20 venues being hand-enriched, that matters.
 *
 * Also enforces a couple of structural invariants that would otherwise cause silent
 * weirdness downstream: non-blank ids, no duplicate venue ids, and every menu key pointing
 * at a real venue.
 */
public final class VocabularyValidator {

    private VocabularyValidator() {}

    public static void validate(List<Venue> venues, Map<String, List<?>> menusByVenueId) {
        List<String> errors = new ArrayList<>();
        Set<String> seenIds = new java.util.HashSet<>();

        for (Venue v : venues) {
            String label = (v.id() == null || v.id().isBlank())
                    ? "<venue with blank id, name='" + v.name() + "'>"
                    : v.id();

            if (v.id() == null || v.id().isBlank()) {
                errors.add(label + ": id is blank");
            } else if (!seenIds.add(v.id())) {
                errors.add(label + ": duplicate venue id");
            }

            checkAll(errors, label, "vibe", v.vibeTags(), Vocabulary.VIBE);
            checkAll(errors, label, "best_for (occasion)", v.bestFor(), Vocabulary.OCCASION);
            checkAll(errors, label, "not_ideal_for (occasion)", v.notIdealFor(), Vocabulary.OCCASION);
            checkAll(errors, label, "group_size_fit", v.groupSizeFit(), Vocabulary.GROUP_SIZE);
        }

        // Every menu key should map to a known venue (catches id drift between the two files).
        for (String menuKey : menusByVenueId.keySet()) {
            if (seenIds.stream().noneMatch(id -> id.equals(menuKey))) {
                errors.add("menu.json: key '" + menuKey + "' has no matching venue id in venues.json");
            }
        }

        if (!errors.isEmpty()) {
            String msg = "Iris data validation failed with " + errors.size() + " error(s):\n  - "
                    + String.join("\n  - ", errors)
                    + "\n\nFix these in the data files (filter keys must match vocabulary.md exactly) and restart.";
            throw new DataValidationException(msg);
        }
    }

    private static void checkAll(List<String> errors, String venueLabel, String fieldName,
                                 Collection<String> values, Set<String> allowed) {
        if (values == null) return; // a missing list is allowed (e.g. not every venue has not_ideal_for)
        for (String value : values) {
            if (value == null || value.isBlank()) {
                errors.add(venueLabel + ": " + fieldName + " contains a blank value");
            } else if (!allowed.contains(value)) {
                errors.add(venueLabel + ": unknown " + fieldName + " '" + value + "'");
            }
        }
    }
}
