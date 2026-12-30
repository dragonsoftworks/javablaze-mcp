package com.dragonsoftworks.javablaze.model.web;

/** The lines a web declaration takes, with its comment and decorators. */
public record WebSpan(String name, String file, int first, int last) {}
