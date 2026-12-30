package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The parts of classic NgRx whose shapes come from their arguments rather than a declaration. */
final class NgRx {

    private NgRx() {}

    /** The object an action group gives: an event creator for each camel cased event. */
    static @Nullable Ty actionGroup(Node call, List<Node> args) {
        if (args.isEmpty() || !args.get(0).is("object")) {
            return null;
        }
        Node events = Components.value(args.get(0), "events");
        if (events == null || !events.is("object")) {
            return null;
        }
        Node object = leaf(call, call, "object_type", "", "");
        for (Node p : events.parts()) {
            if (p.is("pair")) {
                Node creator = actionCreator(call, p.get("value"));
                if (creator != null) {
                    member(call, object, actionName(Scopes.nameText(p.get("key"))), creator);
                }
            }
        }
        return object.children.isEmpty() ? null : new Ty.Obj(object, Types.NO_ENV);
    }

    /**
     * The feature a createFeature call gives: its state selector, property selectors and extra
     * selectors.
     */
    static @Nullable Ty feature(Types types, List<Node> args) {
        Node object = base(types, args);
        if (object == null) {
            return null;
        }
        addExtra(args.get(0), object);
        return new Ty.Obj(object, Types.NO_ENV);
    }

    /** What createFeature asks of its config: what {@code extraSelectors} is handed. */
    static @Nullable Ty config(Types types, List<Node> args) {
        Node base = base(types, args);
        if (base == null) {
            return null;
        }
        Node at = args.get(0);
        Node object = leaf(at, at, "object_type", "", "");
        Node any = leaf(at, at, "predefined_type", "", "any");
        member(at, object, "extraSelectors", functionType(at, base, any));
        return new Ty.Obj(object, Types.NO_ENV);
    }

    /** The feature as it stands before its extra selectors. */
    private static @Nullable Node base(Types types, List<Node> args) {
        if (args.isEmpty() || !args.get(0).is("object")) {
            return null;
        }
        Node config = args.get(0);
        Node nameNode = Components.value(config, "name");
        String name = null;
        if (nameNode != null) {
            name = nameNode.string();
        }
        if (name == null || name.isEmpty()) {
            return null;
        }
        Node object = leaf(config, config, "object_type", "", "");
        member(config, object, "name", leaf(config, config, "predefined_type", "", "string"));
        member(config, object, "reducer", leaf(config, config, "predefined_type", "", "any"));
        Ty state = reducerState(types, config);
        Node stateType = stateType(config, state);
        if (stateType != null) {
            member(
                    config,
                    object,
                    "select" + capitalized(name) + "State",
                    selector(config, stateType));
        }
        Map<String, Node> props = new LinkedHashMap<>();
        collectState(types, state, props, 0);
        props.forEach((prop, type) ->
                member(config, object, "select" + capitalized(prop), selector(config, type)));
        return object;
    }

    /** A member for each selector {@code extraSelectors} returns, typed as what it is set to. */
    private static void addExtra(Node config, Node object) {
        Node function = Components.value(config, "extraSelectors");
        if (function == null) {
            return;
        }
        List<Node> returned = new ArrayList<>();
        Library.addReturned(function, returned);
        for (Node m : returned) {
            Node name = Scopes.memberName(m);
            Node value = m.is("pair") ? m.get("value") : name;
            if (name != null && value != null) {
                Node prop = leaf(config, object, "property_signature", "", "");
                leaf(config, prop, "property_identifier", "name", Scopes.nameText(name));
                Node annotation = leaf(config, prop, "type_annotation", "type", "");
                // the expression itself, not a copy: its names are read where it stands
                leaf(config, annotation, "type_query", "", "").children.add(value);
            }
        }
    }

    private static @Nullable Node actionCreator(Node at, @Nullable Node value) {
        if (value == null || !value.is("call_expression")) {
            return null;
        }
        Node fn = value.get("function");
        String name = fn != null && fn.is("identifier") ? fn.text : "";
        if ("emptyProps".equals(name)) {
            return functionType(at, null, actionObject(at));
        }
        if (!"props".equals(name)) {
            return null;
        }
        Node args = value.get("type_arguments");
        Node payload = args != null && !args.parts().isEmpty() ? args.parts().get(0) : null;
        return payload == null
                ? functionType(at, null, actionObject(at))
                : functionType(at, payload, payload);
    }

    private static Node actionObject(Node at) {
        Node object = leaf(at, at, "object_type", "", "");
        member(at, object, "type", leaf(at, at, "predefined_type", "", "string"));
        return object;
    }

    private static @Nullable Ty reducerState(Types types, Node config) {
        Node reducer = Components.value(config, "reducer");
        Ty type = null;
        if (reducer != null) {
            type = types.of(reducer);
        }
        if (!(type instanceof Ty.Fn fn)) {
            return null;
        }
        Ty state = types.parameter(fn, 0);
        return state != null ? state : types.returned(fn);
    }

    private static @Nullable Node stateType(Node at, @Nullable Ty state) {
        if (state instanceof Ty.Inst i && i.decl().get("name") != null) {
            return leaf(at, at, "type_identifier", "", i.decl().get("name").text);
        }
        if (state instanceof Ty.Obj o && o.node().is("object_type")) {
            return o.node();
        }
        return state instanceof Ty.Union u ? everyArm(at, u) : null;
    }

    /** The type of a state of several arms, written as one that reads them all. */
    private static @Nullable Node everyArm(Node at, Ty.Union state) {
        Node all = leaf(at, at, "intersection_type", "", "");
        for (Ty arm : state.of()) {
            Node type = stateType(at, arm);
            if (type != null) {
                all.children.add(copy(type, all));
            }
        }
        return all.children.isEmpty() ? null : all;
    }

    private static void collectState(
            Types types, @Nullable Ty state, Map<String, Node> out, int depth) {
        if (state == null || depth > Types.DEPTH) {
            return;
        }
        if (state instanceof Ty.Inst i) {
            collectInstance(types, i, out, depth);
        } else if (state instanceof Ty.Obj o) {
            collectObject(o, out);
        } else if (state instanceof Ty.Union u) {
            // an intersection or a union: a member of either is read off it, as elsewhere
            u.of().forEach(arm -> collectState(types, arm, out, depth + 1));
        }
    }

    private static void collectInstance(Types types, Ty.Inst i, Map<String, Node> out, int depth) {
        collectMembers(Scopes.members(i.decl()), out);
        Map<String, Ty> env = WrittenTypes.environment(i.decl(), i.args());
        for (Types.Base b : types.bases(i.decl(), env, false)) {
            collectState(types, new Ty.Inst(b.decl(), b.args()), out, depth + 1);
        }
    }

    private static void collectObject(Ty.Obj o, Map<String, Node> out) {
        Node node = o.node();
        if (node.is("object_type")) {
            collectMembers(Scopes.members(node), out);
            return;
        }
        if (!node.is("object")) {
            return;
        }
        for (Node p : node.parts()) {
            Node type = p.is("pair") ? valueType(p.get("value")) : null;
            if (type != null) {
                out.putIfAbsent(Scopes.nameText(p.get("key")), type);
            }
        }
    }

    private static void collectMembers(List<Node> members, Map<String, Node> out) {
        for (Node m : members) {
            Node name = Scopes.memberName(m);
            Node type = memberType(m);
            if (name != null && type != null) {
                out.putIfAbsent(Scopes.nameText(name), type);
            }
        }
    }

    private static @Nullable Node memberType(Node member) {
        Node type = member.get("type");
        return type == null ? null : type.is("type_annotation") ? type.first() : type;
    }

    private static @Nullable Node valueType(@Nullable Node value) {
        if (value == null || !value.is("as_expression", "satisfies_expression")) {
            return null;
        }
        List<Node> parts = value.parts();
        return parts.size() < 2 ? null : parts.get(1);
    }

    private static Node selector(Node at, Node type) {
        return functionType(at, leaf(at, at, "predefined_type", "", "any"), type);
    }

    private static Node functionType(Node at, @Nullable Node paramType, Node returnType) {
        Node fn = leaf(at, at, "function_type", "", "");
        Node params = leaf(at, fn, "formal_parameters", "parameters", "");
        if (paramType != null) {
            Node param = leaf(at, params, "required_parameter", "", "");
            leaf(at, param, "identifier", "pattern", "props");
            Node annotation = leaf(at, param, "type_annotation", "type", "");
            annotation.children.add(copy(paramType, annotation));
        }
        Node type = leaf(at, fn, "type_annotation", "return_type", "");
        type.children.add(copy(returnType, type));
        return fn;
    }

    private static void member(Node at, Node object, String name, Node type) {
        Node prop = leaf(at, object, "property_signature", "", "");
        leaf(at, prop, "property_identifier", "name", name);
        Node annotation = leaf(at, prop, "type_annotation", "type", "");
        annotation.children.add(copy(type, annotation));
    }

    private static Node leaf(Node at, Node parent, String kind, String field, String text) {
        Node n = new Node(at.source, parent, kind, field, true);
        n.start = at.start;
        n.end = at.end;
        n.line = at.line;
        n.text = text;
        if (parent != at) {
            parent.children.add(n);
        }
        return n;
    }

    private static Node copy(Node n, Node parent) {
        Node c = new Node(n.source, parent, n.kind, n.field, n.named);
        c.start = n.start;
        c.end = n.end;
        c.line = n.line;
        c.text = n.text;
        for (Node child : n.children) {
            c.children.add(copy(child, c));
        }
        return c;
    }

    private static String actionName(String event) {
        String[] words = event.trim().split(" ");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String word = words[i];
            if (word.isEmpty()) {
                continue;
            }
            char first = word.charAt(0);
            out.append(i == 0 ? Character.toLowerCase(first) : Character.toUpperCase(first))
                    .append(word.substring(1));
        }
        return out.toString();
    }

    private static String capitalized(String name) {
        return name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
