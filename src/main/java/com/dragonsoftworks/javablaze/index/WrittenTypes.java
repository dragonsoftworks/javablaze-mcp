package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Turns a type as written, type arguments and type variables included, into a {@link T}. */
final class WrittenTypes {

    private final TypeScope scope;

    WrittenTypes(TypeScope scope) {
        this.scope = Objects.requireNonNull(scope);
    }

    static final String ARRAY = "[]";

    /** The name of a type variable without a bound: no class can have it. */
    static final String UNBOUNDED = "?";

    // regex: matches a Java type-variable name read from the index, not code text.
    private static final Pattern VARIABLE_NAME = Pattern.compile("[A-Z][A-Z0-9]{0,2}");

    /**
     * The type of a constant of an outside type that is not known: it may be any type but one of
     * the project, which no library can name.
     */
    static final T OUTSIDE_CONSTANT = new T("<constant>", null);

    static T arrayOf(List<T> elem) {
        return new T(ARRAY, null, Collections.singletonList(elem.size() == 1 ? elem.get(0) : null));
    }

    List<T> resolveName(String simple, Ctx ctx) {
        return simple == null ? List.of() : resolveName(simple, ctx, new HashSet<>());
    }

    private List<T> resolveName(String name, Ctx ctx, Set<String> variables) {
        Optional<Map<String, List<String>>> declared = declaring(name, ctx.method, ctx.type);
        if (declared.isPresent()) {
            // bounds that lead back to a variable name no type
            if (!variables.add(name)) {
                return List.of();
            }
            List<String> bounds = declared.orElseThrow().get(name);
            if (bounds == null || bounds.isEmpty() || ctx.file.library) {
                return List.of(new T(UNBOUNDED, null));
            }
            List<T> out = new ArrayList<>();
            for (String bound : bounds) {
                out.addAll(resolveName(bound, ctx, new HashSet<>(variables)));
            }
            return out;
        }
        if (name.endsWith("[]")) {
            List<T> elem = resolveName(name.substring(0, name.length() - 2), ctx, variables);
            return List.of(arrayOf(elem));
        }
        List<FType> decls = named(name, ctx.file, ctx.type);
        return decls.isEmpty()
                ? List.of(outside(name, ctx.file))
                : decls.stream().map(d -> new T(d.simple, d)).toList();
    }

    /** No source declares a library's types. */
    private List<FType> named(String name, FFile file, FType from) {
        return file.library ? List.of() : scope.named(name, file, from);
    }

    /** Whether a dotted name stands for a type there. */
    boolean namesType(String name, Ctx ctx) {
        return scope.library(name, ctx.file) != null || !named(name, ctx.file, ctx.type).isEmpty();
    }

    private T outside(String name, FFile file) {
        return new T(Names.simple(name), null, List.of(), scope.library(name, file));
    }

    /** The type a declaration writes, its type variables read through what is known of them. */
    List<T> declared(String name, List<String> args, Ctx at, Substitution known) {
        if (name != null && known.of(name.replace("[]", "")) != null) {
            return List.of(argument(name, at.method, at.file, at.type, known));
        }
        if (name != null && name.endsWith("[]") && !args.isEmpty()) {
            int dims = name.indexOf('[');
            List<T> elem = declared(name.substring(0, dims), args, at, known);
            for (int i = dims; i < name.length(); i += 2) {
                elem = List.of(arrayOf(elem));
            }
            return elem;
        }
        List<T> types = resolveName(name, at);
        if (args.isEmpty()) {
            return types;
        }
        List<T> resolved = new ArrayList<>();
        for (String arg : args) {
            resolved.add(argument(arg, at.method, at.file, at.type, known));
        }
        return types.stream().map(t -> t.with(resolved)).toList();
    }

    /** A type argument as written, its own arguments included; null when it names no one type. */
    T argument(String written, FMethod method, FFile file, FType from, Substitution known) {
        if (written == null || "?".equals(written)) {
            return null;
        }
        if (written.endsWith("[]")) {
            T elem =
                    argument(written.substring(0, written.length() - 2), method, file, from, known);
            return new T(ARRAY, null, Collections.singletonList(elem));
        }
        int open = written.indexOf('<');
        T head =
                onlyType(
                        open < 0 ? written : written.substring(0, open), method, file, from, known);
        if (head == null || open < 0) {
            return head;
        }
        List<T> inner = new ArrayList<>();
        for (String part : topLevelArguments(written, open)) {
            inner.add(argument(part, method, file, from, known));
        }
        return head.with(inner);
    }

    /** A type written with its type arguments, without them; the brackets of an array stay. */
    static String head(String written) {
        int open = written.indexOf('<');
        return open < 0
                ? written
                : written.substring(0, open) + written.substring(written.lastIndexOf('>') + 1);
    }

    /** The type arguments of a written type, each as written. */
    static List<String> arguments(String written) {
        int open = written.indexOf('<');
        return open < 0
                ? List.of()
                : topLevelArguments(written.substring(0, written.lastIndexOf('>') + 1), open);
    }

    /** The arguments between the outer angle brackets, each as written. */
    private static List<String> topLevelArguments(String written, int open) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = open + 1;
        for (int i = start; i < written.length(); i++) {
            char c = written.charAt(i);
            if (depth == 0 && (c == ',' || i == written.length() - 1)) {
                parts.add(written.substring(start, i));
                start = i + 1;
            }
            depth += c == '<' ? 1 : c == '>' ? -1 : 0;
        }
        return parts;
    }

    /** The one type a written name stands for there; a type variable, what is known of it. */
    private T onlyType(String name, FMethod method, FFile file, FType from, Substitution known) {
        if (name == null) {
            return null;
        }
        if (declaring(name, method, from).isPresent()) {
            T given = known.of(name);
            return given == null ? sourceBound(name, new Ctx(file, from, method)) : given;
        }
        List<FType> d = named(name, file, from);
        if (d.size() == 1) {
            return new T(d.get(0).simple, d.get(0));
        }
        return d.isEmpty() && name.length() > 2 ? outside(name, file) : null;
    }

    /** The one source type a variable extends, or null. */
    private T sourceBound(String variable, Ctx at) {
        List<T> bound = resolveName(variable, at);
        return bound.size() == 1 && bound.get(0).decl() != null ? bound.get(0).asBound() : null;
    }

    /**
     * The type parameters that declare the name as a variable in scope (the method's, then the
     * enclosing types'), else none. Each name has the bound written on it, or null.
     */
    private static Optional<Map<String, List<String>>> declaring(
            String name, FMethod method, FType type) {
        if (method != null && method.typeParams.containsKey(name)) {
            return Optional.of(method.typeParams);
        }
        for (FType t = type; t != null; t = t.outer) {
            if (t.typeParams.containsKey(name)) {
                return Optional.of(t.typeParams);
            }
        }
        return Optional.empty();
    }

    static T typeArg(T r, int i) {
        return i >= 0 && i < r.args().size() ? r.args().get(i) : null;
    }

    static boolean allTypeVariables(List<T> types, FFile file) {
        return types.stream()
                .allMatch(t ->
                        t.decl() == null
                                && t.simple() != null
                                // an imported one is a class: URI
                                && !file.single.containsKey(t.simple())
                                && (UNBOUNDED.equals(t.simple())
                                        || VARIABLE_NAME.matcher(t.simple()).matches()));
    }
}
