package com.dragonsoftworks.javablaze.index;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Answers a question once per key. A question that comes back to itself has the answer {@code none}
 * there, and what was read on the way to it is not kept: asked alone it may say more.
 */
final class Once<K, V> {

    /** How deep the questions of one typing stand in each other, and how far one came back. */
    static final class Depth {
        private int open;
        private int back = Integer.MAX_VALUE;
    }

    private final Depth depth;
    private final V none;
    private final Map<K, V> known = new HashMap<>();
    private final Map<K, Integer> open = new HashMap<>();

    Once(Depth depth, V none) {
        this.depth = Objects.requireNonNull(depth);
        this.none = Objects.requireNonNull(none);
    }

    V of(K key, Function<K, V> answer) {
        V hit = known.get(key);
        if (hit != null) {
            return hit;
        }
        Integer asked = open.get(key);
        if (asked != null) {
            depth.back = Math.min(depth.back, asked);
            return none;
        }
        int before = depth.back;
        int at = depth.open;
        depth.open++;
        depth.back = Integer.MAX_VALUE;
        open.put(key, at);
        try {
            V found = answer.apply(key);
            if (depth.back >= at) {
                known.put(key, found);
                depth.back = Integer.MAX_VALUE;
            }
            return found;
        } finally {
            open.remove(key);
            depth.open--;
            depth.back = Math.min(depth.back, before);
        }
    }
}
