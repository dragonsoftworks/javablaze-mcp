package com.dragonsoftworks.javablaze.model;

/** One property mapping a mapper annotation names: source, target and whether ignored. */
public record FieldMapping(String source, String target, boolean ignore) {}
