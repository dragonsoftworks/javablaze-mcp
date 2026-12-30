package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** What an expression is, as far as it can be read from source; null stands for unknown. */
sealed interface Ty {

    /** A value of a class, interface or enum declared in the project. */
    record Inst(Node decl, List<Ty> args) implements Ty {}

    /** A class or enum itself, as a value. */
    record Stat(Node decl) implements Ty {}

    /** A type from a library, by its simple name; close relatives share one name. */
    record Ext(String name, List<Ty> args) implements Ty {
        Ty arg(int i) {
            return i < args.size() ? args.get(i) : null;
        }
    }

    /** A function, method or function type, with what its type parameters stand for. */
    record Fn(Node node, Map<String, Ty> env) implements Ty {}

    /** An object literal or an object type. */
    record Obj(Node node, Map<String, Ty> env) implements Ty {}

    /** A library's callback: the types it hands to its parameters. */
    record Callback(List<Ty> params) implements Ty {}

    /** A whole file, as {@code import()} or {@code import * as} gives it. */
    record Module(String file) implements Ty {}

    /** One of several. */
    record Union(List<Ty> of) implements Ty {}

    /** A tuple or an array literal of unlike values. */
    record Tuple(List<Ty> of) implements Ty {}

    /**
     * A value whose members are gathered from declarations elsewhere; those that are state are read
     * as signals.
     */
    record Group(Node owner, List<Node> decls, Set<Node> state) implements Ty {}
}
