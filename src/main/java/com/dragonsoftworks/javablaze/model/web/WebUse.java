package com.dragonsoftworks.javablaze.model.web;

/**
 * A use of a TypeScript name: where, the declaration around it, and whether tests or a template
 * hold it.
 */
public record WebUse(String file, int line, String who, boolean test, boolean template) {}
