package com.dragonsoftworks.javablaze.model.web;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** One screen route: the full path, the component and its file, and where the route is written. */
public record UiRoute(
        String path,
        String component,
        @Nullable String componentFile,
        String file,
        int line,
        List<String> guards,
        boolean notMounted) {

    /** A route with no guards and mounted. */
    public UiRoute(
            String path, String component, @Nullable String componentFile, String file, int line) {
        this(path, component, componentFile, file, line, List.of(), false);
    }
}
