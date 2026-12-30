package com.dragonsoftworks.javablaze.model.web;

/**
 * A TypeScript declaration: {@code Name} at the top of a file or {@code Type.member}. The kind is
 * class, type, enum, function, const or member.
 */
public record WebSymbol(String name, String file, int line, String kind) {}
