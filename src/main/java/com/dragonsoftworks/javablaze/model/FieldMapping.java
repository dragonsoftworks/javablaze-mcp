package com.dragonsoftworks.javablaze.model;

/**
 * One property mapping a mapper annotation names: source, target, ignore, expression and the
 * qualifier that picks its conversion method.
 */
public record FieldMapping(
        String source, String target, boolean ignore, String expression, String qualifiedByName) {

    public FieldMapping(String source, String target, boolean ignore, String expression) {
        this(source, target, ignore, expression, null);
    }
}
