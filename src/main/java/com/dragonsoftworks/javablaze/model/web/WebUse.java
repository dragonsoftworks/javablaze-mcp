package com.dragonsoftworks.javablaze.model.web;

/** A web file's use of a declared name: the line and the function around it ("" when none). */
public record WebUse(String file, int line, String who) {}
