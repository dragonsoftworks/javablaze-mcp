package com.dragonsoftworks.javablaze.model;

/** One route: verb, full path, the handler method name (null when none) and its owner. */
public record Route(
        String verb,
        String path,
        String file,
        int line,
        String handler,
        String owner,
        String recv,
        int endLine,
        String enclosing,
        String note) {

    /** An annotation route: no receiver, lambda range, enclosing method or note. */
    public Route(String verb, String path, String file, int line, String handler, String owner) {
        this(verb, path, file, line, handler, owner, null, 0, null, null);
    }

    /** A functional route: written as a call chain, not an annotation. */
    public boolean functional() {
        return enclosing != null;
    }
}
