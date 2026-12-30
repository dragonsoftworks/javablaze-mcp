package com.dragonsoftworks.javablaze.model;

/** One property mapping a mapper annotation names: source, target, ignore and expression. */
public record FieldMapping(String source, String target, boolean ignore, String expression) {}
