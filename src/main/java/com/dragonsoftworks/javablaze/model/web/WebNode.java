package com.dragonsoftworks.javablaze.model.web;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * One node of a parsed web file, plain data with no native handle. {@code field} is the name the
 * parent gives it ("" when none); {@code text} is held for leaves only; offsets are UTF-8 bytes.
 */
public record WebNode(
        String kind,
        String field,
        boolean named,
        boolean error,
        int start,
        int end,
        int line,
        @Nullable String text,
        List<WebNode> children) {

    /** The first child under {@code name}, or null. */
    public @Nullable WebNode child(String name) {
        for (WebNode c : children) {
            if (c.field.equals(name)) {
                return c;
            }
        }
        return null;
    }

    /** Whether this node or any node under it is a syntax error or a missing token. */
    public boolean hasError() {
        return error;
    }
}
