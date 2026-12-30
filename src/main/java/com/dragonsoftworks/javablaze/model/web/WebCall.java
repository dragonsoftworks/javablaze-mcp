package com.dragonsoftworks.javablaze.model.web;

/**
 * A call written in web code: where it is, the declaration it reaches and how many levels below the
 * asked one.
 */
public record WebCall(String file, int line, String callee, int depth, boolean generated) {}
