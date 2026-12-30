package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The types that patterns and parameters take from where they stand, and what a place asks for. */
final class Places {

    private final Types types;

    Places(Types types) {
        this.types = Objects.requireNonNull(types);
    }

    /** The type of a pattern or of a name inside one. */
    @Nullable Ty pattern(Node p) {
        return types.once(p, this::readPattern);
    }

    private @Nullable Ty readPattern(Node p) {
        Node up = p.parent;
        if (up == null) {
            return null;
        }
        return switch (up.kind) {
            case "object_pattern" -> property(p, up);
            case "pair_pattern" -> types.member(pattern(up.parent), Scopes.nameText(up.get("key")));
            case "object_assignment_pattern", "assignment_pattern" -> defaulted(up);
            case "array_pattern" -> item(p, up);
            case "rest_pattern" -> pattern(up);
            case "required_parameter", "optional_parameter" -> declaredParameter(up);
            case "variable_declarator" ->
                    up.get("type") != null
                            ? types.type(up.get("type"), Types.NO_ENV)
                            : types.of(up.get("value"));
            case "for_in_statement" -> loopVariable(up);
            case "arrow_function" -> parameter(p);
            case "assignment_expression" -> types.of(up.get("right"));
            default -> null;
        };
    }

    /** A name in an object pattern: the member of that name, the rest being the whole. */
    private @Nullable Ty property(Node p, Node up) {
        if (p.is("rest_pattern")) {
            return pattern(up);
        }
        Node name = p.is("object_assignment_pattern") ? p.get("left") : p;
        return name.is("shorthand_property_identifier_pattern")
                ? types.member(pattern(up), name.text)
                : null;
    }

    private @Nullable Ty defaulted(Node up) {
        return up.parent.is("pair_pattern", "array_pattern")
                ? pattern(up)
                : TyValues.union(pattern(up), types.of(up.get("right")));
    }

    private @Nullable Ty item(Node p, Node up) {
        Ty all = pattern(up);
        if (all instanceof Ty.Tuple t) {
            // a place may be left empty: [, second]
            int at = 0;
            for (Node c : up.children.subList(0, up.children.indexOf(p))) {
                at += c.is(",") ? 1 : 0;
            }
            List<Ty> rest = t.of().subList(Math.min(at, t.of().size()), t.of().size());
            if (p.is("rest_pattern")) {
                return TyValues.widened(new Ty.Tuple(rest));
            }
            return rest.isEmpty() ? null : rest.get(0);
        }
        return p.is("rest_pattern") ? all : types.element(all, null);
    }

    private @Nullable Ty declaredParameter(Node up) {
        if (up.get("type") != null) {
            return types.type(up.get("type"), Types.NO_ENV);
        }
        Ty asked = parameter(up);
        return asked == null && up.get("value") != null ? types.of(up.get("value")) : asked;
    }

    private @Nullable Ty loopVariable(Node up) {
        return up.of("in") != null
                ? Types.ext("string")
                : types.element(types.of(up.get("right")), null);
    }

    /** The type a parameter without its own takes from where its function stands. */
    private @Nullable Ty parameter(Node p) {
        Node fn = p.is("identifier") ? p.parent : p.parent.parent;
        int at = p.is("identifier") ? 0 : Scopes.parameters(fn).indexOf(p);
        return parameterOf(expected(fn), at);
    }

    private @Nullable Ty parameterOf(@Nullable Ty f, int at) {
        if (f instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = TyValues.union(out, parameterOf(t, at));
            }
            return out;
        }
        if (f instanceof Ty.Callback c) {
            return at >= 0 && at < c.params().size() ? c.params().get(at) : null;
        }
        Ty.Fn g = types.callable(f, "call_signature");
        return g == null ? null : writtenParameter(g, at);
    }

    /** What a stream or an output hands to those who subscribe to it, or null. */
    @Nullable Ty emitted(@Nullable Ty t) {
        if (t instanceof Ty.Ext e) {
            return e.arg(0);
        }
        return parameterOf(parameterOf(types.member(t, "subscribe"), 0), 0);
    }

    @Nullable Ty writtenParameter(Ty.Fn g, int at) {
        List<Node> ps = Scopes.parameters(g.node());
        int last = ps.size() - 1;
        if (last >= 0 && at >= last && Scopes.pattern(ps.get(last)).is("rest_pattern")) {
            Ty rest = types.type(ps.get(last).get("type"), g.env());
            return rest instanceof Ty.Tuple t && at - last < t.of().size()
                    ? t.of().get(at - last)
                    : types.element(rest, null);
        }
        return at >= 0 && at < ps.size() && ps.get(at).get("type") != null
                ? types.type(ps.get(at).get("type"), g.env())
                : null;
    }

    // ---- what a place wants

    /** The props of the component whose JSX element an attribute name stands on, or null. */
    @Nullable Ty props(Node name) {
        Node attribute = name.parent;
        if (attribute == null || !attribute.is("jsx_attribute") || attribute.first() != name) {
            return null;
        }
        Node tag = attribute.parent.get("name");
        // a lower-case tag is an element of the page, not a component
        if (tag == null || tag.is("identifier") && Character.isLowerCase(tag.text.charAt(0))) {
            return null;
        }
        return parameterOf(types.of(tag), 0);
    }

    /** The type the place of an expression asks for, or null. */
    @Nullable Ty expected(Node e) {
        return expected(e, e);
    }

    /** What the place of an expression asks for, when a node inside it asks. */
    private @Nullable Ty expected(Node e, Node asking) {
        Node up = e.parent;
        if (up == null) {
            return null;
        }
        return switch (up.kind) {
            case "arguments" -> argument(up.parent, up.parts().indexOf(e), asking);
            case "pair" -> pairValue(e, up, asking);
            case "object" ->
                    e.is("method_definition")
                            ? types.member(expected(up, asking), Scopes.nameText(e.get("name")))
                            : null;
            case "array" -> item(expected(up, asking), up.parts().indexOf(e));
            case "variable_declarator",
                    "public_field_definition",
                    "required_parameter",
                    "optional_parameter" ->
                    annotation(up);
            case "parenthesized_expression", "non_null_expression", "ternary_expression" ->
                    passedOn(e, up, asking);
            case "binary_expression" -> operand(e, up, asking);
            case "spread_element" ->
                    up.parent.is("object", "array") ? expected(up.parent, asking) : null;
            case "await_expression" -> orPromised(expected(up, asking));
            case "as_expression", "satisfies_expression" -> asserted(up);
            case "type_assertion" -> types.type(up.first().first(), Types.NO_ENV);
            case "return_statement" -> returnedTo(up);
            case "arrow_function" -> "body".equals(e.field) ? wanted(up) : null;
            case "assignment_expression" -> assigned(e, up);
            default -> null;
        };
    }

    /** What a list asks of the item at a place. */
    private @Nullable Ty item(@Nullable Ty list, int at) {
        if (list instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = TyValues.union(out, item(t, at));
            }
            return out;
        }
        return list instanceof Ty.Tuple t && at < t.of().size()
                ? t.of().get(at)
                : types.element(list, null);
    }

    private @Nullable Ty pairValue(Node e, Node pair, Node asking) {
        return "value".equals(e.field)
                ? types.member(expected(pair.parent, asking), Scopes.nameText(pair.get("key")))
                : null;
    }

    private @Nullable Ty annotation(Node declaration) {
        Node written = declaration.get("type");
        return written == null ? null : types.type(written, Types.NO_ENV);
    }

    private @Nullable Ty passedOn(Node e, Node up, Node asking) {
        return "condition".equals(e.field) ? null : expected(up, asking);
    }

    private @Nullable Ty assigned(Node e, Node up) {
        return "right".equals(e.field) ? types.of(up.get("left")) : null;
    }

    private @Nullable Ty operand(Node e, Node up, Node asking) {
        boolean passed = "right".equals(e.field) || up.get("operator").is("??", "||");
        return passed ? expected(up, asking) : null;
    }

    private @Nullable Ty asserted(Node up) {
        List<Node> p = up.parts();
        return p.size() < 2 ? null : types.type(p.get(1), Types.NO_ENV);
    }

    private @Nullable Ty returnedTo(Node statement) {
        Node f = Scopes.around(statement, Scopes.FUNCTIONS);
        return f == null ? null : wanted(f);
    }

    /** What a function is to return: its own annotation, or what its place wants. */
    private @Nullable Ty wanted(Node f) {
        Ty out = null;
        if (f.get("return_type") != null) {
            out = types.type(f.get("return_type"), Types.NO_ENV);
        } else if (f.is("arrow_function", "function_expression", "method_definition")) {
            out = givenBy(expected(f));
        }
        return f.of("async") == null ? out : orPromised(promised(out));
    }

    /** What the functions among the types of a place give as they are written. */
    private @Nullable Ty givenBy(@Nullable Ty f) {
        if (f instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = TyValues.union(out, givenBy(t));
            }
            return out;
        }
        Ty.Fn g = types.callable(f, "call_signature");
        Node written = g == null ? null : Types.returnType(g.node());
        return written == null ? null : types.type(written, g.env());
    }

    /** What an async function gives where a type is asked for: the inside of each promise. */
    private static @Nullable Ty promised(@Nullable Ty t) {
        if (!(t instanceof Ty.Union u)) {
            return TyValues.unwrap(t, "Promise");
        }
        Ty out = null;
        for (Ty one : u.of()) {
            out = TyValues.union(out, TyValues.unwrap(one, "Promise"));
        }
        return out;
    }

    /** A place that waits for its value takes a promise of it too. */
    private static @Nullable Ty orPromised(@Nullable Ty t) {
        return t == null ? null : TyValues.union(t, Types.ext("Promise", t));
    }

    private @Nullable Ty argument(@Nullable Node call, int at, Node asking) {
        if (call == null || at < 0) {
            return null;
        }
        boolean made = call.is("new_expression");
        Node fn = made ? call.get("constructor") : call.get("function");
        if (fn == null) {
            return null;
        }
        List<Node> args = TyValues.arguments(call);
        if (made) {
            return constructorArgument(call, fn, at, asking);
        }
        return calledArgument(types.of(fn), call, args, at, asking);
    }

    private @Nullable Ty constructorArgument(Node call, Node fn, int at, Node asking) {
        Ty made = types.of(fn);
        if (!(made instanceof Ty.Stat s)) {
            Ty.Fn signature = types.callable(made, "construct_signature");
            return signature == null
                    ? null
                    : parameterOf(
                            types.instantiated(signature, call, TyValues.arguments(call), asking),
                            at);
        }
        Map<String, Ty> env = WrittenTypes.environment(s.decl(), types.typeArguments(call));
        List<Node> ctor = Scopes.members(s.decl(), "constructor");
        return ctor.isEmpty() ? null : parameterOf(new Ty.Fn(ctor.get(ctor.size() - 1), env), at);
    }

    /** What the function a value stands for takes at a place. */
    private @Nullable Ty calledArgument(
            @Nullable Ty f, Node call, List<Node> args, int at, Node asking) {
        if (f instanceof Ty.Union u) {
            Ty out = null;
            for (Ty t : u.of()) {
                out = TyValues.union(out, calledArgument(t, call, args, at, asking));
            }
            return out;
        }
        if (f instanceof Ty.Ext e && e.name().startsWith("library:")) {
            return Library.libraryArgument(types, e.name().substring(8), call, args, at);
        }
        Ty.Fn g = types.callable(f, "call_signature");
        return g == null ? null : parameterOf(types.instantiated(g, call, args, asking), at);
    }
}
