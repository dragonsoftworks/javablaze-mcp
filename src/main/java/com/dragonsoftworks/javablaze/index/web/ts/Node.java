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

    /** The text of the child under a field name, "" when there is none. */
    String textAt(String name) {
        for (Node c : children) {
            if (c.field.equals(name)) {
                return c.text;
            }
        }
        return "";
    }

    /** The kind of the child under a field name, "" when there is none. */
    String kindAt(String name) {
        for (Node c : children) {
            if (c.field.equals(name)) {
                return c.kind;
            }
        }
        return "";
    }

    /** The first part of the child under a field name, or null. */
    @Nullable Node firstAt(String name) {
        for (Node c : children) {
            if (c.field.equals(name)) {
                return c.first();
            }
        }
        return null;
    }

    /** The string literal under a field name, or null when there is none. */
    @Nullable String stringAt(String name) {
        for (Node c : children) {
            if (c.field.equals(name)) {
                return c.string();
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
            if (c.named && !"comment".equals(c.kind)) {
                out.add(c);
            }
        }
        return out;
    }

    /** The first part, or null. */
    @Nullable Node first() {
        for (Node c : children) {
            if (c.named && !"comment".equals(c.kind)) {
                return c;
            }
        }
        return null;
    }

    /** The text of a string literal, or null when it is none. */
    @Nullable String string() {
        Node literal = this;
        while (literal != null && literal.is("literal_type")) {
            literal = literal.first();
        }
        if (literal == null
                || !literal.is("string", "template_string")
                || literal.of("template_substitution") != null) {
            return null;
        }
        StringBuilder b = new StringBuilder();
        for (Node c : literal.children) {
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
