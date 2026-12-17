package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.TypeUse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** {@code search}: declarations, members, uses and listeners whose name matches a pattern. */
record Search(Lookup lookup) {

    /** Rows each section shows; the rest is counted, never dropped silently. */
    private static final int ROWS = 40;

    String of(String pattern) {
        boolean glob = pattern.contains("*") || pattern.contains("?");
        Pattern exact = glob(pattern);
        String needle = pattern.toLowerCase(Locale.ROOT);
        List<FType> named = new ArrayList<>();
        List<FType> near = new ArrayList<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                if (matches(exact, t.simple) || matches(exact, t.display())) {
                    named.add(t);
                } else if (!glob && t.simple.toLowerCase(Locale.ROOT).contains(needle)) {
                    near.add(t);
                }
            }
        }
        near.sort(
                Comparator.comparingInt((FType t) -> t.simple.length()).thenComparing(t -> t.fqn));
        List<String> types = new ArrayList<>();
        Stream.concat(named.stream(), near.stream())
                .forEach(t -> types.add(Lookup.at(t.file.path, t.line, "type " + t.fqn)));
        List<String> members = members(named, exact);
        List<String> uses = uses(named);
        List<String> listeners = new ArrayList<>();
        named.forEach(t -> listeners.addAll(listenerRows(t)));
        boolean nothing =
                types.isEmpty() && members.isEmpty() && uses.isEmpty() && listeners.isEmpty();
        if (nothing && !glob && lookup.config.known(pattern)) {
            return lookup.configKey(pattern, "search");
        }
        StringBuilder out = new StringBuilder("Read as: search " + pattern + "\n");
        section(out, "declarations", new ArrayList<>(new LinkedHashSet<>(types)));
        section(out, "members", sortedUnique(members));
        section(out, "uses (by name)", sortedUnique(uses));
        section(out, "listeners (by name)", sortedUnique(listeners));
        int found = types.size() + members.size() + uses.size() + listeners.size();
        return out.append(Reply.found(found)).toString();
    }

    private static Pattern glob(String pattern) {
        // regex: turns the user's name glob into a name matcher, not code text
        String regex = pattern.replace(".", "\\.").replace("*", ".*").replace("?", ".");
        // regex: compiles the glob built above
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
    }

    private static boolean matches(Pattern glob, String name) {
        // regex: matches the user's name glob against a declared name, not code text
        return glob.matcher(name).matches();
    }

    private List<String> members(List<FType> named, Pattern exact) {
        List<String> members = new ArrayList<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                for (FMethod m : t.methods) {
                    boolean hit =
                            named.contains(t)
                                    || matches(exact, m.name)
                                    || matches(exact, t.simple + "." + m.name);
                    if (hit) {
                        members.add(Lookup.at(f.path, m.line, m.display() + " [member]"));
                    }
                }
            }
        }
        return members;
    }

    private List<String> uses(List<FType> named) {
        List<String> uses = new ArrayList<>();
        for (FType t : named) {
            for (TypeUse u : lookup.typeUses(List.of(t), t.simple)) {
                uses.add(
                        Lookup.at(
                                u.ctx().file.path,
                                u.line(),
                                "in " + Lookup.who(u.ctx()) + " [use]"));
            }
        }
        return uses;
    }

    /** The listener rows of the type, shared with the entry rows' wording. */
    private List<String> listenerRows(FType t) {
        return lookup.listeners.of(t).stream()
                .map(l ->
                        Lookup.at(
                                l.method().owner.file.path,
                                l.method().line,
                                l.method().display() + " [" + l.how() + "]"))
                .toList();
    }

    private static List<String> sortedUnique(List<String> rows) {
        return new ArrayList<>(new TreeSet<>(rows));
    }

    private static void section(StringBuilder out, String label, List<String> rows) {
        if (rows.isEmpty()) {
            return;
        }
        out.append(label).append(" — ").append(rows.size()).append('\n');
        rows.stream().limit(ROWS).forEach(r -> out.append(r).append('\n'));
        if (rows.size() > ROWS) {
            out.append("  (+").append(rows.size() - ROWS).append(" more not shown)\n");
        }
    }
}
