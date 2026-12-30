package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One node of a parsed TypeScript file with the way up. A punctuation token keeps its kind only:
 * its offsets are 0.
 */
public final class Node {

    final Source source;
    final String kind;
    final String field;
    final boolean named;
    final @Nullable Node parent;
    final List<Node> children = new ArrayList<>(2);
    int start;
    int end;
    int line;

    /** The text of a leaf, "" for a node with children. */
    String text = "";

    /** The names a scope declares, read once. */
    @Nullable Map<String, Node> names;

    Ty type;
    boolean typed;
    boolean busy;

    Node(Source source, @Nullable Node parent, String kind, String field, boolean named) {
        this.source = source;
        this.parent = parent;
        this.kind = kind;
        this.field = field;
        this.named = named;
    }

    boolean is(String... kinds) {
        for (String k : kinds) {
            if (kind.equals(k)) {
                return true;
            }
        }
        return false;
    }

    /** The first child under a field name, or null. */
    @Nullable Node get(String name) {
        for (Node c : children) {
            if (c.field.equals(name)) {
                return c;
            }
        }
        return null;
    }

    /** The first child of a kind, or null. */
    @Nullable Node of(String wanted) {
        for (Node c : children) {
            if (c.kind.equals(wanted)) {
                return c;
            }
        }
        return null;
    }

    /** The children that are no punctuation and no comment. */
    List<Node> parts() {
        List<Node> out = new ArrayList<>(children.size());
        for (Node c : children) {
            if (c.named && !c.kind.equals("comment")) {
                out.add(c);
            }
        }
        return out;
    }

    /** The first part, or null. */
    @Nullable Node first() {
        for (Node c : children) {
            if (c.named && !c.kind.equals("comment")) {
                return c;
            }
        }
        return null;
    }

    /** The text of a string literal, or null when it is none. */
    @Nullable String string() {
        if (is("literal_type")) {
            Node in = first();
            return in == null ? null : in.string();
        }
        if (is("template_string") && of("template_substitution") != null) {
            return null;
        }
        if (!is("string", "template_string")) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        for (Node c : children) {
            if (c.named) {
                b.append(c.text);
            }
        }
        return b.toString();
    }

    void walk(Consumer<Node> visit) {
        visit.accept(this);
        for (Node c : children) {
            c.walk(visit);
        }
    }
}
