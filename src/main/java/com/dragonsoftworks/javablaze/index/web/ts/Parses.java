package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * The parsed TypeScript files, kept while their text stands and handed to the next index of the
 * same tree. Only one project uses them at a time: what it reads of the types is written on the
 * nodes, and may come from another file, so the next project starts by forgetting it.
 */
public final class Parses {

    /** A parse and the text it was made from; the source is null when the file does not parse. */
    private record Parsed(String text, @Nullable Source source) {}

    private final Map<String, Parsed> held = new ConcurrentHashMap<>();

    /** Drops the files whose text is not the given one, and what is known of types in the rest. */
    void begin(Map<String, String> texts) {
        held.entrySet()
                .removeIf(
                        e ->
                                !Declarations.holds(e.getKey())
                                        && !e.getValue().text().equals(texts.get(e.getKey())));
        held.values().parallelStream().forEach(Parses::forget);
    }

    private static void forget(Parsed p) {
        if (p.source() != null) {
            p.source().root.walk(n -> {
                n.type = null;
                n.typed = false;
            });
        }
    }

    /** The parsed file; {@code parse} makes it from its name and text on the first ask. */
    @Nullable Source source(
            String file, String text, BiFunction<String, String, @Nullable Source> parse) {
        return held.computeIfAbsent(file, f -> new Parsed(text, parse.apply(f, text))).source();
    }
}
