package com.dragonsoftworks.javablaze.index.web.ts;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * The members {@code withEntities} gives a signal store. No source declares them, since a
 * collection names them: they are written here as properties that stand at the call.
 */
final class EntityMembers {

    private final Node call;

    private EntityMembers(Node call) {
        this.call = Objects.requireNonNull(call);
    }

    /** The members of one call; none when the name of its collection cannot be read. */
    static List<Node> of(Types types, Node call) {
        List<Node> written = typeArguments(call);
        List<Node> args = TyValues.arguments(call);
        Node entity = written.isEmpty() ? null : written.get(0);
        String collection = "";
        if (!args.isEmpty()) {
            if (!(types.of(args.get(0)) instanceof Ty.Obj config)) {
                return List.of();
            }
            Node made = Components.value(config.node(), "entity");
            List<Node> given = made == null ? List.of() : typeArguments(made);
            entity = given.isEmpty() ? entity : given.get(0);
            List<Node> name = Scopes.members(config.node(), "collection");
            collection = name.isEmpty() ? "" : name.get(0).stringAt("value");
        }
        return collection == null ? List.of() : new EntityMembers(call).all(entity, collection);
    }

    private static List<Node> typeArguments(Node call) {
        Node a = call.get("type_arguments");
        return a == null ? List.of() : a.parts();
    }

    private List<Node> all(@Nullable Node entity, String collection) {
        Node one = entity == null ? any() : entity;
        Node map = node(call, "generic_type", "", "");
        node(map, "type_identifier", "name", "Record");
        node(map, "type_arguments", "type_arguments", "").children.addAll(List.of(any(), one));
        return List.of(
                property(name(collection, "entityMap"), map),
                property(name(collection, "ids"), listOf(any())),
                property(name(collection, "entities"), listOf(one)));
    }

    /** {@code entities}, or {@code orderEntities} in a collection {@code order}. */
    private static String name(String collection, String plain) {
        return collection.isEmpty()
                ? plain
                : collection + Character.toUpperCase(plain.charAt(0)) + plain.substring(1);
    }

    private Node any() {
        return node(call, "predefined_type", "", "any");
    }

    private Node listOf(Node one) {
        Node list = node(call, "array_type", "", "");
        list.children.add(one);
        return list;
    }

    private Node property(String name, Node type) {
        Node p = node(call, "property_signature", "", "");
        node(p, "property_identifier", "name", name);
        node(p, "type_annotation", "type", "").children.add(type);
        return p;
    }

    /** A node that stands where the call does; the tree of the file does not hold it. */
    private Node node(Node parent, String kind, String field, String text) {
        Node n = new Node(call.source, parent, kind, field, true);
        n.start = call.start;
        n.end = call.end;
        n.line = call.line;
        n.text = text;
        if (parent != call) {
            parent.children.add(n);
        }
        return n;
    }
}
