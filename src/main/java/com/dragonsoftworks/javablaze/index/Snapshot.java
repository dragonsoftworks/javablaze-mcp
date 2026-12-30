package com.dragonsoftworks.javablaze.index;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What one index read of its tree. The next index of the same root takes over every file whose
 * content has not changed, and derives everything else again, so it equals one built from nothing.
 * A parsed file is never written to after its parse.
 */
public final class Snapshot {
    final Sources.Listing listing;
    final Freshness freshness;

    /** Every Java file that could be read, by path. */
    final Map<String, SourceIndex.Parsed> parsed;

    final WebFacts web;

    Snapshot(
            Sources.Listing listing,
            Freshness freshness,
            Map<String, SourceIndex.Parsed> parsed,
            WebFacts web) {
        this.listing = Objects.requireNonNull(listing);
        this.freshness = Objects.requireNonNull(freshness);
        this.parsed = Map.copyOf(parsed);
        this.web = Objects.requireNonNull(web);
    }

    /** Whether the same web files and settings are listed, so equal content means equal facts. */
    boolean sameWeb(Sources.Listing now) {
        return web(listing).equals(web(now));
    }

    private static List<List<String>> web(Sources.Listing l) {
        return List.of(l.web(), l.webTests(), l.settings());
    }
}
