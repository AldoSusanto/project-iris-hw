package com.holywings.iris.loader;

/**
 * Thrown when a venue's filter-key value isn't in the frozen vocabulary, or when data is
 * otherwise malformed. Intentionally fails app startup — a typo'd tag surfaces the moment
 * you boot ("Venue 'phoenix-pik': unknown vibe 'romatic'"), not silently as a venue that
 * mysteriously never gets recommended.
 */
public class DataValidationException extends RuntimeException {
    public DataValidationException(String message) {
        super(message);
    }
}
