package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FType;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a JPQL query names: the entities it reads, the members on the paths from their aliases and
 * the classes it constructs. What cannot be told is left out.
 */
final class Jpql {

    /**
     * One name at a place in the query: an entity or constructed class, or a member of the type
     * that declares it. {@code arguments} is -1 but for a construction.
     */
    record Use(int at, FType type, @Nullable String member, int arguments) {}

    private record Token(String text, int at) {
        boolean is(String word) {
            return text.equalsIgnoreCase(word);
        }

        boolean name() {
            return Character.isJavaIdentifierStart(text.charAt(0));
        }
    }

    // regex: a string literal, a parameter, a name, a number or any one other character
    private static final Pattern TOKEN =
            Pattern.compile("'(?:[^']|'')*'|[:?]\\w+|[\\p{L}_$][\\p{L}\\p{N}_$]*|\\d+|\\S");

    /** Words that may follow an entity or a path and are no alias. */
    private static final Set<String> KEYWORDS =
            Set.of(
                    "where",
                    "join",
                    "left",
                    "right",
                    "inner",
                    "outer",
                    "on",
                    "set",
                    "group",
                    "order",
                    "having",
                    "union",
                    "intersect",
                    "except",
                    "with",
                    "as",
                    "fetch");

    private final Function<String, @Nullable FType> entities;
    private final Function<String, @Nullable FType> classes;
    private final TypeScope scope;
    private final List<Token> tokens = new ArrayList<>();
    private final List<Use> uses = new ArrayList<>();

    /** The type of each alias; null for one that cannot be told. */
    private final Map<String, FType> aliases = new HashMap<>();

    private Jpql(
            Function<String, @Nullable FType> entities,
            Function<String, @Nullable FType> classes,
            TypeScope scope) {
        this.entities = Objects.requireNonNull(entities);
        this.classes = Objects.requireNonNull(classes);
        this.scope = Objects.requireNonNull(scope);
    }

    static List<Use> uses(
            String query,
            Function<String, @Nullable FType> entities,
            Function<String, @Nullable FType> classes,
            TypeScope scope) {
        Jpql q = new Jpql(entities, classes, scope);
        Matcher m = TOKEN.matcher(query);
        while (m.find()) {
            q.tokens.add(new Token(m.group(), m.start()));
        }
        q.declarations();
        q.paths();
        return q.uses;
    }

    /** The aliases of from, join, update and delete, in the order written. */
    private void declarations() {
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.is("from") || t.is("update")) {
                int next = declaration(i + 1);
                while (is(next, ",")) {
                    next = declaration(next + 1);
                }
            } else if (t.is("join")) {
                declaration(is(i + 1, "fetch") ? i + 2 : i + 1);
            }
        }
    }

    /** Reads {@code Entity [as] alias} or {@code alias.path [as] alias}; gives what follows. */
    private int declaration(int from) {
        int end = pathEnd(from);
        if (end == from) {
            return from;
        }
        String first = tokens.get(from).text();
        FType type;
        if (aliases.containsKey(first)) {
            type = walk(from, end, false);
        } else {
            type = entities.apply(text(from, end));
            if (type != null) {
                uses.add(new Use(tokens.get(from).at(), type, null, -1));
            }
        }
        int alias = is(end, "as") ? end + 1 : end;
        if (alias >= tokens.size() || !tokens.get(alias).name() || keyword(alias)) {
            return end;
        }
        String name = tokens.get(alias).text().toLowerCase(Locale.ROOT);
        // a subquery that reuses a name for another type leaves it unknown
        aliases.put(name, aliases.containsKey(name) && aliases.get(name) != type ? null : type);
        return alias + 1;
    }

    /** Every path that starts at an alias, and every constructor expression. */
    private void paths() {
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.is("new")) {
                construction(i + 1);
            } else if (t.name() && is(i + 1, ".") && !is(i - 1, ".")) {
                walk(i, pathEnd(i), true);
            }
        }
    }

    /** Follows a path from its alias; gives the type it ends in, or null when that is unknown. */
    private @Nullable FType walk(int from, int end, boolean record) {
        FType type = aliases.get(tokens.get(from).text().toLowerCase(Locale.ROOT));
        for (int i = from + 2; i < end && type != null; i += 2) {
            String name = tokens.get(i).text();
            FType declaring = scope.declarer(type, name).orElse(null);
            if (declaring == null) {
                return null;
            }
            if (record) {
                uses.add(new Use(tokens.get(i).at(), declaring, name, -1));
            }
            type = held(declaring, declaring.member(name));
        }
        return type;
    }

    /** The type of a member, or what it holds when it is a collection or map. */
    private @Nullable FType held(FType declaring, @Nullable FMember member) {
        if (member == null || member.type() == null) {
            return null;
        }
        List<String> args = member.args();
        String written = args.isEmpty() ? member.type() : args.get(args.size() - 1);
        List<FType> named = scope.named(written, declaring.file, declaring);
        return named.size() == 1 ? named.get(0) : null;
    }

    private void construction(int from) {
        int end = pathEnd(from);
        if (end == from || !is(end, "(")) {
            return;
        }
        FType type = classes.apply(text(from, end));
        if (type == null) {
            return;
        }
        int depth = 0;
        int commas = 0;
        for (int i = end; i < tokens.size(); i++) {
            if (is(i, "(")) {
                depth++;
            } else if (is(i, ")") && --depth == 0) {
                int count = i == end + 1 ? 0 : commas + 1;
                uses.add(new Use(tokens.get(from).at(), type, null, count));
                return;
            } else if (is(i, ",") && depth == 1) {
                commas++;
            }
        }
    }

    /** The index after the dotted name that starts at {@code from}; {@code from} for none. */
    private int pathEnd(int from) {
        if (from >= tokens.size() || !tokens.get(from).name()) {
            return from;
        }
        int end = from + 1;
        while (is(end, ".") && end + 1 < tokens.size() && tokens.get(end + 1).name()) {
            end += 2;
        }
        return end;
    }

    private String text(int from, int end) {
        StringBuilder out = new StringBuilder();
        tokens.subList(from, end).forEach(t -> out.append(t.text()));
        return out.toString();
    }

    private boolean is(int i, String word) {
        return i >= 0 && i < tokens.size() && tokens.get(i).is(word);
    }

    private boolean keyword(int i) {
        return KEYWORDS.contains(tokens.get(i).text().toLowerCase(Locale.ROOT));
    }
}
