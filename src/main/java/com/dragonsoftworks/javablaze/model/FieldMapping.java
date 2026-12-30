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

    /** Whether each property of the source is mapped by name, as {@code target = "."} says. */
    public boolean spreads() {
        return target != null && ".".equals(target.trim()) && source != null && !ignore;
    }
}
