package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ConfigKeys;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.WebDecl;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** {@code search}: declarations, members, routes and config keys whose name matches a pattern. */
record Search(Lookup lookup) {

    String of(String pattern, int page) {
        if (pattern.startsWith("@")) {
            return annotated(pattern, page);
        }
        boolean glob = pattern.contains("*") || pattern.contains("?");
        Pattern exact = glob(pattern);
        String needle = pattern.toLowerCase(Locale.ROOT);
        List<FType> named = new ArrayList<>();
        List<FType> near = new ArrayList<>();
        matchTypes(exact, glob ? null : needle, named, near);
        near.sort(
                Comparator.comparingInt((FType t) -> t.simple.length()).thenComparing(t -> t.fqn));
        List<FType> found = Stream.concat(named.stream(), near.stream()).toList();
        List<Reply.Row> types = declarations(found, named);
        if (!glob) {
            types.addAll(selected(pattern));
        }
        types.addAll(webDecls(glob, exact, needle));
        Set<String> declared = new HashSet<>();
        lookup.index.webDecls().forEach(d -> declared.add(webPlace(d)));
        webNames(glob, exact, needle, declared).stream()
                .filter(row -> !types.contains(row))
                .forEach(types::add);
        List<Reply.Row> members = members(pattern);
        members.addAll(webMembers(exact, pattern.contains(".")));
        List<Reply.Row> routes = routes(glob, exact, needle);
        List<Reply.Row> config = glob ? configRows(exact) : List.of();
        List<Reply.Row> tests = tests(pattern, glob ? null : needle);
        boolean nothing =
                types.isEmpty() && members.isEmpty() && routes.isEmpty() && config.isEmpty();
        StringBuilder out = new StringBuilder();
        if (nothing && !glob && lookup.config.known(pattern)) {
            Reply.section(out, "config", lookup.configRows(pattern), page);
            Reply.section(out, "tests", tests, page);
            return out.toString();
        }
        if (nothing && tests.isEmpty()) {
            return missed(pattern, glob);
        }
        Reply.section(out, "declarations", types, page);
        if (members.isEmpty()) {
            membersLine(found, named, out);
        }
        Reply.section(out, "members", sortedUnique(members), page);
        Reply.section(out, "routes", routes, page);
        Reply.section(out, "config", config, page);
        Reply.section(out, "tests", tests, page);
        return out.toString();
    }

    private String missed(String pattern, boolean glob) {
        // regex: the members of a type, whose name can be misspelt; config keys start small
        boolean ofType = pattern.matches("(\\w+\\.)*[A-Z]\\w*\\.\\*");
        return glob && !ofType ? "Not found: " + pattern : lookup.notFound(pattern);
    }

    /** The declarations that carry an annotation matching the pattern, test code last. */
    private String annotated(String pattern, int page) {
        Pattern exact = glob(pattern.substring(1));
        List<Reply.Row> rows =
                annotatedRows(
                        lookup.index.files().stream().flatMap(f -> f.types.stream()).toList(),
                        exact);
        List<Reply.Row> tests =
                annotatedRows(lookup.index.testTypes().toList(), exact).stream()
                        .map(r -> new Reply.Row(r.file(), r.line(), r.text() + Lookup.tags("test")))
                        .toList();
        if (rows.isEmpty() && tests.isEmpty()) {
            return "Not found: " + pattern;
        }
        StringBuilder out = new StringBuilder();
        Reply.section(out, "annotated", rows, page);
        Reply.section(out, "tests", tests, page);
        return out.toString();
    }

    private static List<Reply.Row> annotatedRows(List<FType> types, Pattern exact) {
        List<Reply.Row> rows = new ArrayList<>();
        for (FType t : types) {
            annotatedRows(t, exact, rows);
        }
        return sortedUnique(rows);
    }

    private static void annotatedRows(FType t, Pattern exact, List<Reply.Row> rows) {
        if (hasAnnotation(t.annotationLines, exact)) {
            rows.add(Lookup.row(t.file.path, t.line, t.display()));
        }
        for (FMember m : t.members) {
            if (hasAnnotation(m.annotationLines(), exact)) {
                rows.add(Lookup.row(t.file.path, m.line(), t.display() + "." + m.name()));
            }
        }
        for (FMethod m : t.methods) {
            if (carriesAnnotation(m, exact)) {
                rows.add(Lookup.row(t.file.path, m.line, m.display()));
            }
        }
    }

    private static boolean carriesAnnotation(FMethod m, Pattern exact) {
        if (m.implicit) {
            return false;
        }
        return hasAnnotation(m.annotationLines, exact)
                || m.paramAnnotations.stream().anyMatch(p -> hasAnnotation(p, exact));
    }

    private static boolean hasAnnotation(Map<String, Integer> lines, Pattern exact) {
        for (String name : lines.keySet()) {
            if (matches(exact, name)) {
                return true;
            }
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && matches(exact, name.substring(dot + 1))) {
                return true;
            }
        }
        return false;
    }

    /** The classes a selector or a pipe name stands for; a declaration of the name wins. */
    private List<Reply.Row> selected(String name) {
        return lookup.webSymbols(name).stream()
                .filter(d -> !d.name().equals(name))
                .map(d -> Lookup.row(d.file(), d.line(), d.name(), kind(d)))
                .toList();
    }

    /** Types the pattern names, and apart from them those whose name only contains the needle. */
    private void matchTypes(Pattern exact, String needle, List<FType> named, List<FType> near) {
        for (FFile f : lookup.index.files()) {
            f.types.forEach(t -> match(t, exact, needle, named, near));
        }
    }

    private static void match(
            FType t, Pattern exact, String needle, List<FType> named, List<FType> near) {
        if (matches(exact, t.simple) || matches(exact, t.display())) {
            named.add(t);
        } else if (needle != null && t.simple.toLowerCase(Locale.ROOT).contains(needle)) {
            near.add(t);
        }
    }

    /**
     * Test types the pattern names or nearly names, then, for a dotted pattern, their members; all
     * tagged.
     */
    private List<Reply.Row> tests(String pattern, String needle) {
        List<FType> named = new ArrayList<>();
        List<FType> near = new ArrayList<>();
        Pattern exact = glob(pattern);
        List<FType> all =
                lookup.index
                        .testTypes()
                        .sorted(
                                Comparator.comparing((FType t) -> t.file.path)
                                        .thenComparingInt(t -> t.line))
                        .toList();
        all.forEach(t -> match(t, exact, needle, named, near));
        near.sort(
                Comparator.comparingInt((FType t) -> t.simple.length()).thenComparing(t -> t.fqn));
        List<Reply.Row> rows =
                declarations(Stream.concat(named.stream(), near.stream()).toList(), named);
        if (pattern.contains(".")) {
            BiPredicate<FType, String> nested = nested(pattern);
            List<Reply.Row> members = new ArrayList<>();
            for (FType t : all) {
                members.addAll(methodRows(t.file, t, exact, nested));
                members.addAll(fieldRows(t.file, t, exact, true, nested));
            }
            rows.addAll(sortedUnique(members));
        }
        return rows.stream()
                .map(r -> new Reply.Row(r.file(), r.line(), r.text() + Lookup.tags("test")))
                .toList();
    }

    /** The first type that shows a member count tells where its members are. */
    private static void membersLine(List<FType> found, List<FType> named, StringBuilder out) {
        found.stream()
                .filter(t -> named.contains(t) && t.memberCount() > 0)
                .findFirst()
                .ifPresent(t -> out.append("members: search ").append(t.display()).append(".*\n"));
    }

    /**
     * Types by simple name, a nested one by its outer types too; the full name only where two of
     * them share the simple one.
     */
    private static List<Reply.Row> declarations(List<FType> found, List<FType> named) {
        Map<String, Set<String>> fqns = new HashMap<>();
        found.forEach(t -> fqns.computeIfAbsent(t.simple, k -> new HashSet<>()).add(t.fqn));
        List<Reply.Row> rows = new ArrayList<>();
        for (FType t : found) {
            String name = fqns.get(t.simple).size() > 1 ? t.fqn : t.display();
            int count = t.memberCount();
            // a type matched by name is one row; its members come with `search Type.*`
            if (named.contains(t) && count > 0) {
                name += " (" + count + (count == 1 ? " member)" : " members)");
            }
            rows.add(Lookup.row(t.file.path, t.line, name));
        }
        return new ArrayList<>(new LinkedHashSet<>(rows));
    }

    /**
     * Web types and schema consts whose name matches: named ones first, then those that contain it.
     */
    private List<Reply.Row> webDecls(boolean glob, Pattern exact, String needle) {
        Set<Reply.Row> named = new LinkedHashSet<>();
        List<Reply.Row> near = new ArrayList<>();
        for (WebDecl d : lookup.index.webDecls()) {
            Reply.Row row = Lookup.row(d.file(), d.line(), d.name(), "type");
            if (matches(exact, d.name())) {
                named.add(row);
                for (WebDecl l : lookup.index.webLinks(d.name())) {
                    named.add(Lookup.row(l.file(), l.line(), l.name(), "type"));
                }
            } else if (!glob && d.name().toLowerCase(Locale.ROOT).contains(needle)) {
                near.add(row);
            }
        }
        List<Reply.Row> out = new ArrayList<>(named);
        out.addAll(near);
        return out;
    }

    /** A web declaration read as one place of the file. */
    private static String webPlace(WebDecl d) {
        return d.file() + "\0" + d.line() + "\0" + d.name();
    }

    /** Web classes, functions, constants, enums and types: named ones first, then near ones. */
    private List<Reply.Row> webNames(
            boolean glob, Pattern exact, String needle, Set<String> declared) {
        List<Reply.Row> named = new ArrayList<>();
        List<Reply.Row> near = new ArrayList<>();
        for (WebSymbol d : lookup.index.symbols().declared()) {
            if ("member".equals(d.kind())
                    || declared.contains(d.file() + "\0" + d.line() + "\0" + d.name())) {
                continue;
            }
            if (matches(exact, d.name())) {
                named.add(Lookup.row(d.file(), d.line(), d.name(), kind(d)));
            } else if (!glob && d.name().toLowerCase(Locale.ROOT).contains(needle)) {
                near.add(Lookup.row(d.file(), d.line(), d.name(), kind(d)));
            }
        }
        named.addAll(near);
        return named;
    }

    private String kind(WebSymbol d) {
        return lookup.index.symbols().test(d) ? d.kind() + "; test" : d.kind();
    }

    /**
     * Members of web classes and interfaces: {@code Type.member} only when the pattern has a dot.
     */
    private List<Reply.Row> webMembers(Pattern exact, boolean dotted) {
        List<Reply.Row> rows = new ArrayList<>();
        for (WebSymbol d : lookup.index.symbols().declared()) {
            if ("member".equals(d.kind())
                    && (matches(exact, d.name().substring(d.name().indexOf('.') + 1))
                            || (dotted && matches(exact, d.name())))) {
                rows.add(Lookup.row(d.file(), d.line(), d.name()));
            }
        }
        return rows;
    }

    /** Routes whose path or handler matches: a glob whole, any other text as a part. */
    private List<Reply.Row> routes(boolean glob, Pattern exact, String needle) {
        List<Reply.Row> rows = new ArrayList<>();
        for (Route r : lookup.routesMatching("")) {
            String handler = lookup.handlerText(r);
            String full = r.verb() + " " + r.path();
            boolean hit =
                    glob
                            ? matches(exact, r.path())
                                    || matches(exact, full)
                                    || (handler != null && matches(exact, handler))
                            // the verb is matched only when the text names one (has a space)
                            : (needle.contains(" ") ? full : r.path())
                                            .toLowerCase(Locale.ROOT)
                                            .contains(needle)
                                    || (handler != null
                                            && handler.toLowerCase(Locale.ROOT).contains(needle));
            if (hit) {
                rows.add(EntryPoints.routeRow(lookup, r));
            }
        }
        return rows;
    }

    /** The config keys a glob matches: where Java binds them, then the lines that set them. */
    private List<Reply.Row> configRows(Pattern exact) {
        List<Reply.Row> rows = new ArrayList<>();
        for (String key : lookup.config.keys()) {
            if (matches(exact, key)) {
                lookup.config
                        .boundTo(key)
                        .forEach(b ->
                                rows.add(
                                        Lookup.row(
                                                b.owner().file.path,
                                                b.bind().line(),
                                                key + " -> " + Lookup.boundName(b))));
                lookup.config.linesOf(key).stream()
                        .filter(ConfigKeys.Line::set)
                        .forEach(l -> rows.add(Lookup.row(l.file(), l.line(), key)));
            }
        }
        return new ArrayList<>(new LinkedHashSet<>(rows));
    }

    private static Pattern glob(String pattern) {
        StringBuilder regex = new StringBuilder();
        StringBuilder literal = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '*' || c == '?') {
                if (literal.length() > 0) {
                    regex.append(Pattern.quote(literal.toString()));
                    literal.setLength(0);
                }
                regex.append(c == '*' ? ".*" : ".");
            } else {
                literal.append(c);
            }
        }
        if (literal.length() > 0) {
            regex.append(Pattern.quote(literal.toString()));
        }
        // regex: compiles the glob built above, with its literal text quoted
        return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
    }

    private static boolean matches(Pattern glob, String name) {
        // regex: matches the user's name glob against a declared name, not code text
        return glob.matcher(name).matches();
    }

    private List<Reply.Row> members(String pattern) {
        Pattern exact = glob(pattern);
        boolean dotted = pattern.contains(".");
        BiPredicate<FType, String> nested = nested(pattern);
        List<Reply.Row> members = new ArrayList<>();
        for (FFile f : lookup.index.files()) {
            for (FType t : f.types) {
                members.addAll(methodRows(f, t, exact, nested));
                members.addAll(fieldRows(f, t, exact, dotted, nested));
            }
        }
        return members;
    }

    /**
     * Whether a pattern such as {@code Outer.Inner.*} names a member of a nested type: the part
     * before the last dot names the type with its outer types, the rest the member.
     */
    private static BiPredicate<FType, String> nested(String pattern) {
        int dot = pattern.lastIndexOf('.');
        if (dot < 0) {
            return (t, name) -> false;
        }
        Pattern owner = glob(pattern.substring(0, dot));
        Pattern member = glob(pattern.substring(dot + 1));
        return (t, name) -> t.outer != null && matches(owner, t.display()) && matches(member, name);
    }

    private static List<Reply.Row> methodRows(
            FFile f, FType t, Pattern exact, BiPredicate<FType, String> nested) {
        return t.methods.stream()
                .filter(m -> !m.implicit && !m.recordAccessor)
                .filter(m ->
                        matches(exact, m.name)
                                || matches(exact, t.simple + "." + m.name)
                                || nested.test(t, m.name))
                .map(m -> Lookup.row(f.path, m.line, m.display()))
                .toList();
    }

    /**
     * Fields, constants and components whose name matches; Type.NAME only when the pattern has a
     * dot.
     */
    private static List<Reply.Row> fieldRows(
            FFile f, FType t, Pattern exact, boolean dotted, BiPredicate<FType, String> nested) {
        List<Reply.Row> rows = new ArrayList<>();
        for (FMember m : t.members) {
            if (matches(exact, m.name())
                    || (dotted && matches(exact, t.simple + "." + m.name()))
                    || nested.test(t, m.name())) {
                rows.add(Lookup.row(f.path, m.line(), t.display() + "." + m.name()));
            }
        }
        return rows;
    }

    private static List<Reply.Row> sortedUnique(List<Reply.Row> rows) {
        SortedSet<Reply.Row> sorted =
                new TreeSet<>(
                        Comparator.comparing(Reply.Row::file)
                                .thenComparingInt(Reply.Row::line)
                                .thenComparing(Reply.Row::text));
        sorted.addAll(rows);
        return new ArrayList<>(sorted);
    }
}
