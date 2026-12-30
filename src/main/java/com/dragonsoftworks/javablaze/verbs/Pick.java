package com.dragonsoftworks.javablaze.verbs;

import java.util.List;

/** A suggestion and how close it is; lower tier, rank and distance are closer. */
record Pick(Suggestion s, int tier, int rank, int distance, int shared) {

    /** How many real names a reply offers. */
    static final int SHOWN = 5;

    /** From this tier on a name is only spelled like the one asked. */
    static final int FAR = 4;

    static List<Pick> first(List<Pick> sorted) {
        return sorted.size() > SHOWN ? List.copyOf(sorted.subList(0, SHOWN)) : sorted;
    }
}
