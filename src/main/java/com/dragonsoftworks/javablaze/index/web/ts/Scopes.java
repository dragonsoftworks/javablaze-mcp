package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Which declaration a name stands for inside a file. */
final class Scopes {

    static final String[] CLASSES = {"class_declaration", "abstract_class_declaration", "class"};
    static final String[] FUNCTIONS = {
        "arrow_function",
        "function_expression",
        "function_declaration",
        "generator_function_declaration",
        "generator_function",
        "method_definition"
    };
    private static final String[] SIGNATURES = {
        "function_type",
        "method_signature",
        "abstract_method_signature",
        "function_signature",
        "construct_signature",
        "constructor_type",
        "call_signature"
    };

    private Scopes() {}

    /** The names a pattern binds, as the nodes that hold them. */
    static List<Node> bound(Node pattern) {
        List<Node> out = new ArrayList<>();
        bound(pattern, out);
        return out;
    }

    private static void bound(Node p, List<Node> out) {
        switch (p.kind) {
            case "identifier", "shorthand_property_identifier_pattern" -> out.add(p);
            case "pair_pattern" -> bound(p.get("value"), out);
            case "object_assignment_pattern", "assignment_pattern" -> bound(p.get("left"), out);
            case "object_pattern", "array_pattern", "rest_pattern" ->
                    p.parts().forEach(c -> bound(c, out));
            default -> {}
        }
    }

    /**
     * The local declaration of a name seen from a node: a pattern leaf, a type parameter, or a
     * declaration in a block. Null when the name is declared at the top of the file or not at all.
     */
    static @Nullable Node local(Node at, String name) {
        for (Node n = at.parent; n != null && n.parent != null; n = n.parent) {
            Node hit = names(n).get(name);
            if (hit != null) {
                return hit;
            }
        }
        return null;
    }

    private static Map<String, Node> names(Node n) {
        if (n.names != null) {
            return n.names;
        }
        Map<String, Node> out = new HashMap<>();
        switch (n.kind) {
            case "statement_block", "switch_case", "switch_default", "for_statement" ->
                    n.children.forEach(s -> statement(s, out));
            case "for_in_statement" -> bind(n.get("left"), out);
            case "catch_clause" -> bind(n.get("parameter"), out);
            default -> parameterNames(n, out);
        }
        Node types = n.get("type_parameters");
        if (types != null) {
            types.parts().forEach(t -> out.put(t.get("name").text, t));
        }
        n.names = out.isEmpty() ? Map.of() : out;
        return n.names;
    }

    private static void bind(@Nullable Node pattern, Map<String, Node> out) {
        if (pattern != null) {
            bound(pattern).forEach(b -> out.put(b.text, b));
        }
    }

    /** The parameters of a function or signature, and the name of a function expression. */
    private static void parameterNames(Node n, Map<String, Node> out) {
        if (!n.is(FUNCTIONS) && !n.is(SIGNATURES)) {
            return;
        }
        parameters(n).forEach(p -> bind(pattern(p), out));
        if (n.is("function_expression") && n.get("name") != null) {
            out.putIfAbsent(n.get("name").text, n);
        }
    }

    private static void statement(Node s, Map<String, Node> out) {
        if (s.is("lexical_declaration", "variable_declaration")) {
            for (Node d : s.parts()) {
                if (d.get("name") != null) {
                    bound(d.get("name")).forEach(b -> out.put(b.text, b));
                }
            }
        } else if (s.get("name") != null && s.kind.endsWith("_declaration")) {
            out.put(s.get("name").text, s);
        }
    }

    /** The parameters of a function: parameter nodes, or the bare name of {@code x => ...}. */
    static List<Node> parameters(Node fn) {
        Node one = fn.get("parameter");
        if (one != null) {
            return List.of(one);
        }
        Node many = fn.get("parameters");
        if (many == null) {
            return List.of();
        }
        List<Node> out = many.parts();
        out.removeIf(p ->
                p.is("decorator") || (p.get("pattern") != null && p.get("pattern").is("this")));
        return out;
    }

    static Node pattern(Node parameter) {
        Node p = parameter.get("pattern");
        return p == null ? parameter : p;
    }

    /** The nearest node around of one of the kinds, or null. */
    static @Nullable Node around(Node at, String... kinds) {
        for (Node n = at.parent; n != null; n = n.parent) {
            if (n.is(kinds)) {
                return n;
            }
        }
        return null;
    }

    /** The class {@code this} stands for at a node: a plain function in between hides it. */
    static @Nullable Node self(Node at) {
        for (Node n = at; n != null; n = n.parent) {
            if (n.is(CLASSES)) {
                return n;
            }
            if (n.is("function_expression", "function_declaration")) {
                return null;
            }
            if (n.parent == null) {
                return n.source.component;
            }
        }
        return null;
    }

    /** The declared members of a class, interface, enum, object or object type by one name. */
    static List<Node> members(Node owner, String name) {
        List<Node> out = new ArrayList<>();
        for (Node m : members(owner)) {
            Node n = memberName(m);
            if (n != null && nameText(n).equals(name)) {
                out.add(m);
            }
        }
        return out;
    }

    static String nameText(Node n) {
        String s = n.string();
        return s == null ? n.text : s;
    }

    static @Nullable Node memberName(Node m) {
        if (m.is("property_identifier", "shorthand_property_identifier")) {
            return m;
        }
        if (m.is("pair")) {
            return m.get("key");
        }
        return m.is("required_parameter", "optional_parameter") ? m.get("pattern") : m.get("name");
    }

    /** The member nodes of a class, interface, enum, object or object type, in source order. */
    static List<Node> members(Node owner) {
        Node body = owner.is("object", "object_type", "interface_body") ? owner : owner.get("body");
        if (body == null) {
            return List.of();
        }
        List<Node> out = new ArrayList<>();
        for (Node m : body.parts()) {
            if (m.is("decorator", "spread_element", "index_signature", "class_static_block")) {
                continue;
            }
            out.add(m);
            if (m.is("method_definition") && "constructor".equals(m.get("name").text)) {
                parameterProperties(m, out);
            }
        }
        return out;
    }

    /** The parameters of a constructor that declare a property. */
    private static void parameterProperties(Node constructor, List<Node> out) {
        for (Node p : parameters(constructor)) {
            if (p.of("accessibility_modifier") != null || p.of("readonly") != null) {
                out.add(p);
            }
        }
    }
}
