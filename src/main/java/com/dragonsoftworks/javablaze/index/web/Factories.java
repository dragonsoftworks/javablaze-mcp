package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Functions that return others which send a path the outer one is given: {@code createApi(path)}
 * with {@code { list: () => client.get(path) }}. The inner function cannot tell the path; a call of
 * the outer one can, so that is where the request stands.
 */
final class Factories {

    /**
     * The outer function, the inner one's name, and its URLs with the outer parameters as slots.
     */
    record Factory(FileInfo.Fn fn, String member, List<String> templates) {

        /** What a call of the factory sends with the base and verb of a request. */
        List<Wrappers.Sink> sinks(Clients.Base base, String verb) {
            boolean choice = templates.size() > 1;
            return templates.stream()
                    .map(t -> new Wrappers.Sink(base, t, verb, -1, null, false, choice, member))
                    .toList();
        }
    }

    private Factories() {}

    /**
     * The nearest function around {@code inner} whose parameter gives the path that is unknown in
     * it; null when the inner one knows its path or passes on its own. {@code read} gives the URLs
     * as a function sees them.
     */
    static @Nullable Factory around(
            FileInfo.@Nullable Fn inner,
            List<FileInfo.Fn> fns,
            List<String> own,
            Function<FileInfo.Fn, List<String>> read) {
        if (inner == null
                || own.stream().noneMatch(Factories::open)
                || own.stream().anyMatch(Slots::given)) {
            return null;
        }
        FileInfo.Fn at = FileInfo.outer(fns, inner);
        while (at != null) {
            List<String> templates = Slots.passed(read.apply(at));
            if (!templates.isEmpty()) {
                return new Factory(Objects.requireNonNull(at), inner.name(), templates);
            }
            at = FileInfo.outer(fns, at);
        }
        return null;
    }

    /** Whether a URL has a part that is not known. */
    static boolean open(String url) {
        return url.contains(Fold.ANY);
    }
}
