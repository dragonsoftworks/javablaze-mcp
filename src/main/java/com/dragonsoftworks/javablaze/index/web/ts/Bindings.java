package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The inputs, outputs and models of an Angular class, and the attributes that bind them. */
final class Bindings {

    private Bindings() {}

    /** Whether an attribute binds one of the names; {@code [(x)]} binds x and its change. */
    static boolean binds(String attribute, Set<String> names) {
        String plain = Selector.plain(attribute);
        return names.contains(plain)
                || attribute.startsWith("[(") && names.contains(plain + "Change");
    }

    /** The member of a class or of one above it that an attribute binds, or null. */
    static @Nullable String member(Types types, Node type, String attribute, int depth) {
        for (Node d : Scopes.members(type)) {
            Node name = Scopes.memberName(d);
            if (name != null && names(Scopes.nameText(name), Set.of(d)).contains(attribute)) {
                return Scopes.nameText(name);
            }
        }
        if (depth < Types.DEPTH) {
            for (Types.Base b : types.bases(type, Types.NO_ENV, false)) {
                String above = member(types, b.decl(), attribute, depth + 1);
                if (above != null) {
                    return above;
                }
            }
        }
        return null;
    }

    /** The types as written that the inputs of a class itself take under an attribute name. */
    static List<Node> taken(Node type, String attribute) {
        List<Node> out = new ArrayList<>();
        for (Node d : Scopes.members(type)) {
            Node name = Scopes.memberName(d);
            if (name != null && names(Scopes.nameText(name), Set.of(d)).contains(attribute)) {
                Node t = taken(d);
                if (t != null) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    private static @Nullable Node taken(Node d) {
        if (d.is("method_definition")) {
            List<Node> ps = Scopes.parameters(d);
            return ps.isEmpty() ? d.get("return_type") : ps.get(0).get("type");
        }
        Node call = d.get("value");
        if (d.get("type") != null || call == null || call.get("type_arguments") == null) {
            return d.get("type");
        }
        List<Node> given = call.get("type_arguments").parts();
        // the second of two is what an input with a transform takes
        return given.get(given.size() - 1);
    }

    /**
     * The attribute names that bind a member: its alias or its name, and the change event of a
     * model.
     */
    static Set<String> names(String name, Set<Node> decls) {
        Set<String> out = new HashSet<>();
        for (Node d : decls) {
            Binding b = binding(d);
            if (Set.of("input", "output", "model", "outputFromObservable").contains(b.maker())) {
                String bound = b.alias() == null ? name : b.alias();
                out.add(bound);
                if ("model".equals(b.maker())) {
                    out.add(bound + "Change");
                }
            }
        }
        return out;
    }

    /** What makes a property, and the alias it is bound by when one is written. */
    private record Binding(String maker, @Nullable String alias) {}

    /** Read from the call that gives a property its value, then from its decorators. */
    private static Binding binding(Node d) {
        Node call = d.get("value");
        String maker = "";
        String as = null;
        if (call != null && call.is("call_expression")) {
            Node f = call.get("function");
            maker = f.is("member_expression") ? f.get("object").text : f.text;
            as = optionAlias(call);
        }
        for (Node deco : decorators(d)) {
            Node in = deco.first();
            if (in != null && isInput(in)) {
                maker = "input";
                String option = decoratorAlias(in);
                as = option == null ? as : option;
            }
        }
        return new Binding(maker, as);
    }

    private static boolean isInput(Node call) {
        return call.is("call_expression") && call.get("function").text.matches("Input|Output");
    }

    /** {@code @Input('name')} or {@code @Input({alias: 'name'})}, or null. */
    private static @Nullable String decoratorAlias(Node call) {
        List<Node> args = TyValues.arguments(call);
        String written = args.isEmpty() ? null : args.get(0).string();
        return written == null ? optionAlias(call) : written;
    }

    /** A field holds its decorators; those of a method or accessor stand before it in the body. */
    private static List<Node> decorators(Node d) {
        List<Node> out = new ArrayList<>(d.children);
        List<Node> siblings = d.parent.children;
        for (int i = siblings.indexOf(d) - 1; i >= 0; i--) {
            Node before = siblings.get(i);
            if (!before.is("decorator", "comment")) {
                break;
            }
            out.add(before);
        }
        out.removeIf(n -> !n.is("decorator"));
        return out;
    }

    /** The {@code alias} option of a call, or null. */
    private static @Nullable String optionAlias(Node call) {
        String as = null;
        for (Node a : TyValues.arguments(call)) {
            Node alias = a.is("object") ? Components.value(a, "alias") : null;
            as = alias == null ? as : alias.string();
        }
        return as;
    }
}
