package com.dragonsoftworks.javablaze.model.web;

import org.jspecify.annotations.Nullable;

/**
 * One HTTP request a web file sends: the verb, the path as written (an unknown part is {@code {}}),
 * where it is and the function around it ("" when none). {@code type} is the TypeScript type the
 * call literally names (a generic argument, a typed result or an inferred schema), else null.
 */
public record Request(
        String verb, String url, String file, int line, String function, @Nullable String type) {

    public Request(String verb, String url, String file, int line, String function) {
        this(verb, url, file, line, function, null);
    }
}
