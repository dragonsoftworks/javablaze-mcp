package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.Fold;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A name that a destructuring with a default binds, as in {@code const {a = "x"} = from}. The
 * default counts only where {@code from} is an object literal that lacks the property.
 */
final class Defaults {

    private static final String KIND = "defaulted";

    /** How many names and properties are followed to find an object literal. */
    private static final int DEPTH = 8;

    private Defaults() {}

    /** A value found, and the file that declares it. */
    private record Found(String file, WebNode node) {}

    /** The node that stands for {@code read}, a member expression, with {@code fallback}. */
    static WebNode of(WebNode read, WebNode fallback) {
        List<WebNode> parts = new ArrayList<>(read.children());
        parts.add(fallback);
        return new WebNode(
                KIND,
                read.field(),
                true,
                false,
                read.start(),
                read.end(),
                read.line(),
                null,
                parts);
    }

    /** The expression a name holds: the default when its property is absent, else the read. */
    static WebNode value(Resolve resolve, String file, WebNode node) {
        if (!KIND.equals(node.kind())) {
            return plain(node);
        }
        Found from = object(resolve, new Found(file, node.children().get(0)), DEPTH);
        String key = node.children().get(1).text();
        return from != null && key != null && absent(from.node(), key)
                ? node.children().get(2)
                : plain(node);
    }

    /** The node with each default below it read as the property it is for. */
    private static WebNode plain(WebNode node) {
        boolean read = KIND.equals(node.kind()) || "member_expression".equals(node.kind());
        if (!read || node.children().size() < 2) {
            return node;
        }
        return new WebNode(
                "member_expression",
                node.field(),
                true,
                false,
                node.start(),
                node.end(),
                node.line(),
                node.text(),
                List.of(plain(node.children().get(0)), node.children().get(1)));
    }

    /** Whether an object literal surely has no value for a key. */
    private static boolean absent(WebNode object, String key) {
        for (WebNode c : FileInfo.named(object)) {
            String name =
                    switch (c.kind()) {
                        case "pair" -> Requests.keyOf(c.child("key"));
                        case "method_definition" -> Requests.keyOf(c.child("name"));
                        case "shorthand_property_identifier" -> c.text();
                        default -> null;
                    };
            // a spread or a computed key may hold any name
            if (name == null) {
                return false;
            }
        }
        WebNode value = Requests.pair(object, key);
        return value == null || "undefined".equals(value.kind());
    }

    /** The object literal an expression is, through names and properties; else null. */
    private static @Nullable Found object(Resolve resolve, Found at, int depth) {
        if (depth == 0) {
            return null;
        }
        WebNode node = Fold.unwrap(at.node());
        return switch (node.kind()) {
            case "object" -> new Found(at.file(), node);
            case "identifier" -> {
                Resolve.Binding b =
                        node.text() == null ? null : resolve.bind(at.file(), node.text());
                WebNode held = b == null ? null : resolve.stored(b);
                yield held == null ? null : object(resolve, new Found(b.file(), held), depth - 1);
            }
            case "member_expression", KIND -> property(resolve, at.file(), node, depth - 1);
            default -> null;
        };
    }

    private static @Nullable Found property(Resolve resolve, String file, WebNode read, int depth) {
        Found from = object(resolve, new Found(file, read.children().get(0)), depth);
        String key = read.children().get(1).text();
        if (from == null || key == null) {
            return null;
        }
        WebNode value = Requests.pair(from.node(), key);
        if (value != null && !"undefined".equals(value.kind())) {
            return object(resolve, new Found(from.file(), value), depth);
        }
        return KIND.equals(read.kind()) && absent(from.node(), key)
                ? object(resolve, new Found(file, read.children().get(2)), depth)
                : null;
    }
}
