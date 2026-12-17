package com.dragonsoftworks.javablaze.model.web;

import org.jspecify.annotations.Nullable;

/** One screen route: the full path, the component and its file, and where the route is written. */
public record UiRoute(
        String path, String component, @Nullable String componentFile, String file, int line) {}
