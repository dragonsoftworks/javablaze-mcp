package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A wrapper's request: the URL it sends with its parameters as slots, and where the verb is. A
 * {@code through} sink sends only when called: a method of its class that calls it becomes a
 * wrapper too and sends nothing itself. {@code omitted} is the verb of a call that leaves the
 * options parameter out, null when its default cannot be read. {@code choice} marks one of several
 * URLs the same call can send. {@code member} names the function that sends it when the wrapper
 * only makes that one ({@link Factories}), else "".
 */
record WrapperSink(
        Clients.Base base,
        String template,
        @Nullable String verb,
        int opts,
        @Nullable String omitted,
        boolean through,
        boolean choice,
        String member) {

    /** The same with the verb taken from the parameter {@code opts}. */
    WrapperSink with(int from, @Nullable String without) {
        return new WrapperSink(base, template, verb, from, without, through, choice, member);
    }

    WrapperSink behind(Clients.Base other) {
        return new WrapperSink(other, template, verb, opts, omitted, through, choice, member);
    }

    /** What the URL puts before the parameter {@code slot} it ends with, or null. */
    @Nullable String before(int slot) {
        return Slots.before(head() + template, slot);
    }

    private String head() {
        return base.prefix() ? "" : base.text();
    }

    /**
     * Whether the request takes an argument. Of a choice between a parameter as it is and one with
     * something put before it, an argument that has all of its URL takes the first.
     */
    boolean takes(Set<WrapperSink> all, List<List<String>> values) {
        int slot = Slots.last(head() + template);
        String given = slot < 0 || slot >= values.size() ? "" : values.get(slot).get(0);
        if (!choice || given.isEmpty() || Slots.leading(given) >= 0) {
            return true;
        }
        List<String> put =
                all.stream()
                        .filter(WrapperSink::choice)
                        .map(s -> s.before(slot))
                        .filter(Objects::nonNull)
                        .toList();
        boolean whole =
                HttpRules.isAbsolute(given)
                        || put.stream().anyMatch(p -> !p.isEmpty() && given.startsWith(p));
        boolean asIs = put.stream().anyMatch(String::isEmpty);
        boolean other = put.stream().anyMatch(p -> !p.isEmpty());
        return !asIs || !other || whole == "".equals(before(slot));
    }
}
