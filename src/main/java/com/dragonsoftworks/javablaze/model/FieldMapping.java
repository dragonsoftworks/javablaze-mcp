package com.dragonsoftworks.javablaze.model;

/**
 * One property mapping a mapper annotation names: source, target, ignore, expression, the qualifier
 * that picks its conversion method and the expression used when the source gives nothing.
 */
public record FieldMapping(
        String source,
        String target,
        boolean ignore,
        String expression,
        String qualifiedByName,
        String defaultExpression) {

    public FieldMapping(String source, String target, boolean ignore, String expression) {
        this(source, target, ignore, expression, null, null);
    }

    /** Whether each property of the source is mapped by name, as {@code target = "."} says. */
    public boolean spreads() {
        return target != null && ".".equals(target.trim()) && source != null && !ignore;
    }
}
