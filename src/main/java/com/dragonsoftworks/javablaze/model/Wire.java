package com.dragonsoftworks.javablaze.model;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What fills a field: the field itself, or the parameter that the method {@code by} assigns to it;
 * with its name and the annotations written on it.
 */
public record Wire(String name, List<Marker> markers, @Nullable FMethod by) {}
