package com.holywings.iris.loader;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;
import com.holywings.iris.model.MenuItem;
import com.holywings.iris.model.Venue;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Loads venues.json and menu.json into memory on startup, validates filter keys against the
 * frozen vocabulary, and exposes clean lookups for the RAG-lite filter to read from.
 *
 * This is the "loader contract": load -> (Jackson drops _confidence/_sources because the
 * records don't declare them) -> validate -> fail loud on any bad filter key. After this
 * runs clean, downstream code can trust every venue's filter keys are in-vocabulary.
 *
 * JSON is snake_case (vibe_tags, best_for...) mapped to camelCase records via the configured
 * naming strategy, so the data files stay human-friendly and the Java stays idiomatic.
 */
@Component
public class VenueDataLoader {

    private static final Logger log = LoggerFactory.getLogger(VenueDataLoader.class);

    private static final String VENUES_FILE = "data/venues.json";
    private static final String MENU_FILE = "data/menu.json";

    // Owns the strip protection: build-time trust keys (_confidence, _sources, _meta) live in the
    // JSON but are absent from the records, so Jackson has nowhere to map them. We disable
    // FAIL_ON_UNKNOWN_PROPERTIES explicitly — it is already off by default in Jackson 3, but stating
    // it here keeps the "tolerate doc keys, never map them" intent loud and immune to a default flip.
    private final ObjectMapper mapper = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private List<Venue> venues = Collections.emptyList();
    private Map<String, List<MenuItem>> menusByVenueId = Collections.emptyMap();
    private Map<String, Venue> venuesById = Collections.emptyMap();

    @PostConstruct
    public void load() {
        this.venues = readVenues();
        this.menusByVenueId = readMenus();

        // Validate BEFORE exposing anything — a bad file should stop the app here.
        VocabularyValidator.validate(venues, Map.copyOf(menusByVenueId));

        this.venuesById = venues.stream()
                .collect(java.util.stream.Collectors.toMap(Venue::id, v -> v));

        log.info("Iris data loaded: {} venues, {} venues with menus. Filter keys validated against frozen vocabulary.",
                venues.size(), menusByVenueId.size());
    }

    private List<Venue> readVenues() {
        try (InputStream in = new ClassPathResource(VENUES_FILE).getInputStream()) {
            return mapper.readValue(in, new TypeReference<List<Venue>>() {});
        } catch (Exception e) {
            throw new DataValidationException("Failed to read " + VENUES_FILE + ": " + e.getMessage());
        }
    }

    private Map<String, List<MenuItem>> readMenus() {
        try (InputStream in = new ClassPathResource(MENU_FILE).getInputStream()) {
            // The file carries documentation keys (_meta, _confidence, _sources) alongside the
            // venue-id keys. Read the tree, then keep only real venue entries (non "_"-prefixed)
            // and deserialize each into a List<MenuItem>.
            JsonNode root = mapper.readTree(in);
            Map<String, List<MenuItem>> menus = new java.util.LinkedHashMap<>();
            root.properties().forEach(entry -> {
                String venueId = entry.getKey();
                if (venueId.startsWith("_")) {
                    return; // skip documentation keys
                }
                menus.put(venueId, mapper.treeToValue(entry.getValue(),
                        new TypeReference<List<MenuItem>>() {}));
            });
            return menus;
        } catch (Exception e) {
            throw new DataValidationException("Failed to read " + MENU_FILE + ": " + e.getMessage());
        }
    }

    // ---- read-only accessors for the RAG-lite filter / prompt builder ----

    public List<Venue> allVenues() {
        return Collections.unmodifiableList(venues);
    }

    public Venue venueById(String id) {
        return venuesById.get(id);
    }

    public List<MenuItem> menuFor(String venueId) {
        return menusByVenueId.getOrDefault(venueId, Collections.emptyList());
    }

    public int venueCount() {
        return venues.size();
    }
}
