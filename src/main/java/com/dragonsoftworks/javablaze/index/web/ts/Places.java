package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/** The types that patterns and parameters take from where they stand, and what a place asks for. */
final class Places {

    private final Types types;

    Places(Types types) {
        this.types = Objects.requireNonNull(types);
    }

    /** The type of a pattern or of a name inside one. */
    @Nullable Ty pattern(Node p) {
        if (p.typed) {
            return p.type;
        }
        if (p.busy) {
            return null;
        }
        p.busy = true;
        try {
            p.type = readPattern(p);
            p.typed = true;
            return p.type;
        } finally {
            p.busy = false;
        }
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
                : Types.union(pattern(up), types.of(up.get("right")));
    }

    private @Nullable Ty item(Node p, Node up) {
        Ty all = pattern(up);
        int at = up.parts().indexOf(p);
        if (all instanceof Ty.Tuple t) {
            return at < t.of().size() ? t.of().get(at) : null;
        }
        return p.is("rest_pattern") ? all : types.element(all, null);
    }

    private @Nullable Ty declaredParameter(Node up) {
        if (up.get("type") != null) {
            return types.type(up.get("type"), Types.NO_ENV);
        }
        return up.get("value") != null ? types.of(up.get("value")) : parameter(up);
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
                out = Types.union(out, parameterOf(t, at));
            }
            return out;
        }
        if (f instanceof Ty.Ext e
                && ("FC".equals(e.name()) || "FunctionComponent".equals(e.name()))) {
            return at == 0 ? e.arg(0) : null;
        }
        if (f instanceof Ty.Callback c) {
            return at >= 0 && at < c.params().size() ? c.params().get(at) : null;
        }
        return f instanceof Ty.Fn g ? writtenParameter(g, at) : null;
    }

    private @Nullable Ty writtenParameter(Ty.Fn g, int at) {
        List<Node> ps = Scopes.parameters(g.node());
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
        if (tag == null || Character.isLowerCase(tag.text.charAt(0)) && tag.is("identifier")) {
            return null;
        }
        return parameterOf(types.of(tag), 0);
    }

    /** The type the place of an expression asks for, or null. */
    @Nullable Ty expected(Node e) {
        Node up = e.parent;
        if (up == null) {
            return null;
        }
        return switch (up.kind) {
            case "arguments" -> argument(up.parent, up.parts().indexOf(e));
            case "pair" -> pairValue(e, up);
            case "array" -> types.element(expected(up), null);
            case "variable_declarator",
                    "public_field_definition",
                    "required_parameter",
                    "optional_parameter" ->
                    annotation(up);
            case "parenthesized_expression", "non_null_expression", "ternary_expression" ->
                    passedOn(e, up);
            case "binary_expression" -> operand(e, up);
            case "as_expression", "satisfies_expression" -> asserted(up);
            case "return_statement" -> returnedTo(up);
            case "arrow_function" -> "body".equals(e.field) ? wanted(up) : null;
            case "assignment_expression" -> assigned(e, up);
            default -> null;
        };
    }

    private @Nullable Ty pairValue(Node e, Node pair) {
        return "value".equals(e.field)
                ? types.member(expected(pair.parent), Scopes.nameText(pair.get("key")))
                : null;
    }

    private @Nullable Ty annotation(Node declaration) {
        Node written = declaration.get("type");
        return written == null ? null : types.type(written, Types.NO_ENV);
    }

    private @Nullable Ty passedOn(Node e, Node up) {
        return "condition".equals(e.field) ? null : expected(up);
    }

    private @Nullable Ty assigned(Node e, Node up) {
        return "right".equals(e.field) ? types.of(up.get("left")) : null;
    }

    private @Nullable Ty operand(Node e, Node up) {
        boolean passed = "right".equals(e.field) || up.get("operator").is("??", "||");
        return passed ? expected(up) : null;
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
        boolean async = f.of("async") != null;
        Ty out;
        if (f.get("return_type") != null) {
            out = types.type(f.get("return_type"), Types.NO_ENV);
        } else if (f.is("arrow_function", "function_expression")
                && expected(f) instanceof Ty.Fn g
                && g.node().get("return_type") != null) {
            out = types.type(g.node().get("return_type"), g.env());
        } else {
            return null;
        }
        return async ? Types.unwrap(out, "Promise") : out;
    }

    private @Nullable Ty argument(@Nullable Node call, int at) {
        if (call == null || at < 0) {
            return null;
        }
        boolean made = call.is("new_expression");
        Node fn = made ? call.get("constructor") : call.get("function");
        if (fn == null) {
            return null;
        }
        List<Node> args = Types.arguments(call);
        if (made) {
            return constructorArgument(fn, at);
        }
        if (fn.is("member_expression")) {
            Ty o = types.of(fn.get("object"));
            Ty known = Library.argument(types, o, fn.get("property").text, call, args, at);
            if (known != null) {
                return known;
            }
        }
        // rxjs: an operator inside pipe(...) gets what the operator before it gives
        Ty op = operator(call);
        return op != null ? op : calledArgument(types.of(fn), call, args, at);
    }

    private @Nullable Ty constructorArgument(Node fn, int at) {
        if (!(types.of(fn) instanceof Ty.Stat s)) {
            return null;
        }
        List<Node> ctor = Scopes.members(s.decl(), "constructor");
        return ctor.isEmpty()
                ? null
                : parameterOf(new Ty.Fn(ctor.get(ctor.size() - 1), Types.NO_ENV), at);
    }

    /** What the function a value stands for takes at a place. */
    private @Nullable Ty calledArgument(@Nullable Ty f, Node call, List<Node> args, int at) {
        if (f instanceof Ty.Ext e && e.name().startsWith("library:")) {
            return Library.libraryArgument(types, e.name().substring(8), call, args, at);
        }
        if (f instanceof Ty.Ext e && "Signal".equals(e.name())) {
            return null;
        }
        if (f instanceof Ty.Fn g) {
            return parameterOf(types.instantiated(g, call, args, args.get(at)), at);
        }
        return null;
    }

    private @Nullable Ty operator(Node call) {
        Node list = call.parent;
        if (list == null || !list.is("arguments") || list.parent == null) {
            return null;
        }
        Node outer = list.parent;
        Node fn = outer.get("function");
        if (fn == null || !fn.is("member_expression") || !"pipe".equals(fn.get("property").text)) {
            return null;
        }
        if (!(types.of(fn.get("object")) instanceof Ty.Ext o) || !"Observable".equals(o.name())) {
            return null;
        }
        List<Node> operators = Types.arguments(outer);
        Ty in = stage(o, operators, operators.indexOf(call));
        return in instanceof Ty.Ext i ? new Ty.Callback(Types.listOf(i.arg(0))) : null;
    }

    /** What an observable is after the first operators of a pipe. */
    Ty stage(Ty.Ext source, List<Node> operators, int until) {
        Ty now = source;
        for (int i = 0; i < until; i++) {
            Node op = operators.get(i);
            Node f = op.is("call_expression") ? op.get("function") : null;
            now =
                    f == null || !f.is("identifier")
                            ? new Ty.Ext("Observable", Types.listOf(null))
                            : Library.operator(types, now, f.text, Types.arguments(op));
        }
        return now;
    }
}
