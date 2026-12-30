package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;
import com.dragonsoftworks.javablaze.rules.web.Schemas;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The type a call literally names: a generic argument ({@code get<Order>(...)}), the annotated
 * variable it is assigned to, a {@code schema} option, or an inferred schema ({@code z.infer<typeof
 * S>} names S). Keyed by the offset where the called function starts. Never a guess from field
 * names or shapes.
 */
final class CallTypes {

    private static final String CALLED = HttpRules.called("(_) @span_fn");

    private static final String PATTERN =
            "(call_expression "
                    + CALLED
                    + " type_arguments: (type_arguments) @t)"
                    + " (variable_declarator type: (type_annotation) @t"
                    + " value: (call_expression "
                    + CALLED
                    + "))"
                    + " (variable_declarator type: (type_annotation) @t"
                    + " value: (await_expression (call_expression "
                    + CALLED
                    + ")))";

    /**
     * A schema passed as the {@code schema} option of the call: {@code useQuery({url, schema: S})}.
     */
    private static final String SCHEMA =
            "(call_expression "
                    + CALLED
                    + " arguments: (arguments . (object (pair key:"
                    + " (property_identifier) @k (#eq? @k \"schema\") value: (identifier) @t))))";

    private CallTypes() {}

    /** The named type of each call in a file, by the start of its function. */
    static Map<Integer, String> of(Syntax syntax, String file, String text) {
        Map<Integer, String> out = new HashMap<>();
        for (Map<String, WebNode> row : syntax.query(file, text, PATTERN)) {
            String name = name(row.get("t"));
            if (name != null) {
                out.putIfAbsent(row.get("span_fn").start(), name);
            }
        }
        // a named type of the call itself wins over the schema option
        for (Map<String, WebNode> row : syntax.query(file, text, SCHEMA)) {
            out.putIfAbsent(row.get("span_fn").start(), row.get("t").text());
        }
        return out;
    }

    private static @Nullable String name(@Nullable WebNode n) {
        if (n == null) {
            return null;
        }
        switch (n.kind()) {
            case "type_identifier":
                return Schemas.WRAPPERS.contains(n.text()) ? null : n.text();
            case "type_query":
                return n.children().stream()
                        .filter(c -> "identifier".equals(c.kind()))
                        .map(WebNode::text)
                        .findFirst()
                        .orElse(null);
            case "generic_type":
                WebNode head = n.child("name");
                if (head != null
                        && "type_identifier".equals(head.kind())
                        && !Schemas.WRAPPERS.contains(head.text())) {
                    return head.text();
                }
                return first(n.child("type_arguments"));
            case "array_type", "type_annotation", "type_arguments", "parenthesized_type":
                return first(n);
            default:
                return null;
        }
    }

    /** The first named child that names a type. */
    private static @Nullable String first(@Nullable WebNode n) {
        List<WebNode> kids = n == null ? List.of() : n.children();
        for (WebNode c : kids) {
            String name = c.named() ? name(c) : null;
            if (name != null) {
                return name;
            }
        }
        return null;
    }
}
