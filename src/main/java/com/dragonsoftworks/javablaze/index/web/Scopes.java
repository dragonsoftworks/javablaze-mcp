package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which declaration a name means at a place of a web file: the innermost block or function around
 * it that binds the name, else the top level.
 */
final class Scopes {

    private record Range(int start, int end) {
        boolean holds(int at) {
            return start <= at && at < end;
        }

        /** Scopes nest: of two around one place, the one that starts later is the inner one. */
        Range inner(Range other) {
            return start > other.start || start == other.start && end < other.end ? this : other;
        }
    }

    private static final Range TOP = new Range(-1, Integer.MAX_VALUE);

    private static final Set<String> FUNCTIONS =
            Set.of(
                    "arrow_function",
                    "function_expression",
                    "function_declaration",
                    "generator_function",
                    "generator_function_declaration",
                    "method_definition");

    /** The blocks and functions, and the names they bind ({@code var}: hoisted to a function). */
    private static final String QUERY =
            "[(statement_block) (arrow_function) (function_expression) (generator_function)"
                    + " (method_definition) (for_statement) (for_in_statement) (catch_clause)"
                    + " (class_body) (switch_body)] @span_s"
                    + " (function_declaration name: (identifier) @fname) @span_s"
                    + " (generator_function_declaration name: (identifier) @fname) @span_s"
                    + " (variable_declarator name: (identifier) @b)"
                    + " (variable_declaration (variable_declarator name: (identifier) @var))"
                    + " (shorthand_property_identifier_pattern) @b"
                    + " (pair_pattern value: (identifier) @b)"
                    + " (array_pattern (identifier) @b)"
                    + " (rest_pattern (identifier) @b)"
                    + " (assignment_pattern left: (identifier) @b)"
                    + " (required_parameter pattern: (identifier) @b)"
                    + " (optional_parameter pattern: (identifier) @b)"
                    + " (arrow_function parameter: (identifier) @b)"
                    + " (catch_clause parameter: (identifier) @b)"
                    + " (for_in_statement left: (identifier) @b)"
                    + " (class_declaration name: (type_identifier) @b)";

    private final List<Range> blocks = new ArrayList<>();
    private final List<Range> functions = new ArrayList<>();

    /** The offset of a function's name to the function: the name binds outside it. */
    private final Map<Integer, Range> named = new HashMap<>();

    private final Set<Integer> hoisted = new HashSet<>();

    /** A name to the scopes that bind it, the top level left out. */
    private final Map<String, Set<Range>> bound = new HashMap<>();

    private Scopes() {}

    static Scopes of(Syntax syntax, String file, String text) {
        Scopes out = new Scopes();
        List<WebNode> names = new ArrayList<>();
        for (Map<String, WebNode> row : syntax.query(file, text, QUERY)) {
            WebNode span = row.get("span_s");
            if (span != null) {
                Range range = new Range(span.start(), span.end());
                out.blocks.add(range);
                if (FUNCTIONS.contains(span.kind())) {
                    out.functions.add(range);
                }
                WebNode name = row.get("fname");
                if (name != null) {
                    out.named.put(name.start(), range);
                    names.add(name);
                }
            } else if (row.containsKey("var")) {
                out.hoisted.add(row.get("var").start());
                names.add(row.get("var"));
            } else {
                names.add(row.get("b"));
            }
        }
        // the homes are known only once every scope is read
        for (WebNode name : names) {
            Range home = out.home(name.start());
            // a var also matches as a plain declarator: its block does not bind it
            if (!home.equals(TOP)) {
                out.bound.computeIfAbsent(name.text(), k -> new HashSet<>()).add(home);
            }
        }
        return out;
    }

    /** The scope a declaration at this offset belongs to. */
    private Range home(int at) {
        Range own = named.get(at);
        Range best = TOP;
        for (Range r : hoisted.contains(at) ? functions : blocks) {
            if (r.holds(at) && !r.equals(own)) {
                best = r.inner(best);
            }
        }
        return best;
    }

    /** The innermost scope around a use that binds the name. */
    private Range binding(String name, int use) {
        Range best = TOP;
        for (Range r : bound.getOrDefault(name, Set.of())) {
            if (r.holds(use)) {
                best = r.inner(best);
            }
        }
        return best;
    }

    /** Whether a block or function around the use binds the name. */
    boolean local(String name, int use) {
        return !binding(name, use).equals(TOP);
    }

    /** Whether the name at the use means what is declared at {@code declared}. */
    boolean sees(String name, int declared, int use) {
        return binding(name, use).equals(home(declared));
    }

    /** Whether the name means the same at two uses. */
    boolean same(String name, int one, int other) {
        return binding(name, one).equals(binding(name, other));
    }

    /** Whether the name at the use is bound by the function of this range: its parameter. */
    boolean boundBy(String name, int start, int end, int use) {
        return binding(name, use).equals(new Range(start, end));
    }
}
