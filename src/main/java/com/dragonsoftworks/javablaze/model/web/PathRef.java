package com.dragonsoftworks.javablaze.model.web;

import com.dragonsoftworks.javablaze.model.Route;

/** A string or template in web code that equals the path of a Java route: not a verified call. */
public record PathRef(String path, String file, int line, Route route) {}
