package com.dragonsoftworks.javablaze.model;

/**
 * One route: verb, full path ("" when not a literal), the handler method name (null when none) and
 * its owner.
 */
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
        String controller) {

    /** An annotation route: no receiver, lambda range or enclosing method. */
    public Route(String verb, String path, String file, int line, String handler, String owner) {
        this(verb, path, file, line, handler, owner, null, 0, null, null);
    }

    /** The same route under another path. */
    public Route withPath(String other) {
        return new Route(
                verb, other, file, line, handler, owner, recv, endLine, enclosing, controller);
    }

    /** A functional route: written as a call chain, not an annotation. */
    public boolean functional() {
        return enclosing != null;
    }

    /** Whether the method stands at the route's line, or the route is functional. */
    public boolean at(FMethod m) {
        return functional() || m.line == line || m.annotationLines.containsValue(line);
    }
}
