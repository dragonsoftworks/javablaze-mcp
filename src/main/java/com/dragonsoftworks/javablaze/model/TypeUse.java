package com.dragonsoftworks.javablaze.model;

/**
 * A use of a type: {@code path} is the name as written up to the type, ending in {@code simple};
 * {@code expression} marks a name in value position, where a field of that name wins.
 */
public record TypeUse(Ctx ctx, int line, String simple, String path, boolean expression) {}
