package com.holywings.iris.model;

import java.util.List;

/**
 * A single menu item. menu.json is an object keyed by venue id, each value a list of these.
 * good_for / tags drive matching; price_idr is soft (Iris always says "prices may change").
 */
// Unknown JSON keys (_confidence/_sources) are tolerated and dropped by the loader's ObjectMapper.
public record MenuItem(
        String id,
        String name,
        String category,      // cocktail | mocktail | food | bottle | dessert
        String description,
        long priceIdr,
        String serves,         // "1" | "2-3" | "3-4"
        List<String> goodFor,
        List<String> tags
) {}
