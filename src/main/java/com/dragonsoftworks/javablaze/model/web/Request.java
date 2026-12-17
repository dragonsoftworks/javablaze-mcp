package com.dragonsoftworks.javablaze.model.web;

/**
 * One HTTP request a web file sends: the verb, the path as written (an unknown part is {@code {}}),
 * where it is and the function around it ("" when none).
 */
public record Request(String verb, String url, String file, int line, String function) {}
