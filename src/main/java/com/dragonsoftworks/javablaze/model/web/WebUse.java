package com.dragonsoftworks.javablaze.model.web;

/**
 * A use of a TypeScript name: where, the declaration around it and the file that declares that one
 * (a template stands in its own file), and whether tests or a template hold it.
 */
public record WebUse(
        String file, int line, String who, String home, boolean test, boolean template) {}
