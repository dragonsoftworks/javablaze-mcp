package com.dragonsoftworks.javablaze.model;

/** A field bound to a config key; the line is the field's. */
public record Bind(String field, String key, int line) {}
