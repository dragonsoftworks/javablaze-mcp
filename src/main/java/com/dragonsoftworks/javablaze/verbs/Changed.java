package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.GitChanges;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * {@code changed}: what a diff does not show. The code that uses what a branch changed and was not
 * changed with it, and the tests that reach the change.
 */
record Changed(Lookup lookup, Source source, UsedBy usedBy) {

    /** Changed names one row gives. */
    private static final int NAMES = 3;

    /** Declarations whose tests are walked together. */
    private static final int TOGETHER = 40;

    /**
     * A changed declaration and its lines.
     *
     * @param last the last line that counts as the declaration itself; before the first for a
     *     component of which only the template changed
     * @param end the last line of the whole type, whose uses of itself are no news
     */
    private record Decl(
            String name, String file, int first, int last, int end, Source.Named named) {

        boolean holds(Reach r) {
            return within(r, last);
        }

        boolean own(Reach r) {
            return within(r, end);
        }

        private boolean within(Reach r, int to) {
            return file.equals(Lookup.rel(r.file())) && first <= r.line() && r.line() <= to;
        }
    }

    /** What changed: declarations of main code, methods tests call, and tests. */
    private record Found(List<Decl> main, List<FMethod> helpers, List<Tests.Found> tests) {}

    /** The answer against the main branch, or against the branch or commit named. */
    Grammar.AskReply of(String base, int page) {
        GitChanges changes;
        try {
            changes = GitChanges.read(Path.of(lookup.index.root), base);
        } catch (IOException e) {
            return new Grammar.AskReply("changed needs a git checkout: " + e.getMessage(), true);
        }
        if (changes == null) {
            String text =
                    base.isEmpty()
                            ? "No main branch found; name one: changed <branch>\n"
                            : "Not found: " + base + "\n";
            return new Grammar.AskReply(text, true);
        }
        return new Grammar.AskReply(answer(changes, page), false);
    }

    private String answer(GitChanges changes, int page) {
        Found found = new Found(new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        addJava(changes, found);
        addWeb(changes, found);
        addWhole(changes, found);
        StringBuilder out = new StringBuilder("changed since ");
        out.append(changes.base()).append(" (").append(changes.name()).append("): ");
        out.append(count(changes.files().size(), "file")).append(", ");
        out.append(count(found.main().size(), "declaration"));
        long unread = unread(changes);
        if (unread > 0) {
            out.append("; ").append(unread).append(" not read, neither Java nor web code");
        }
        out.append('\n');
        Map<Decl, UsedBy.Uses> uses = new LinkedHashMap<>();
        found.main().forEach(d -> uses.put(d, usedBy.uses(d.name(), d.named())));
        List<Reply.Row> affected = affected(uses);
        if (page == 1 || affected.size() > (page - 1) * Reply.CAP) {
            Reply.sectionOrZero(out, "affected, not changed", affected, page);
        }
        new Tests(lookup).toRun(out, found.tests(), targets(uses, found.helpers()), page);
        return out.toString();
    }

    /** How many changed files hold nothing the index reads. */
    private long unread(GitChanges changes) {
        Set<String> read = new HashSet<>();
        lookup.index.files().forEach(f -> read.add(Lookup.rel(f.path)));
        lookup.index.testTypes().forEach(t -> read.add(Lookup.rel(t.file.path)));
        lookup.index.webFiles().forEach(f -> read.add(Lookup.rel(f)));
        return changes.files().keySet().stream()
                .filter(f -> !read.contains(f) && !WebTests.spec(f))
                .count();
    }

    private void addJava(GitChanges changes, Found found) {
        Map<String, List<FType>> byFile =
                Stream.concat(
                                lookup.index.files().stream().flatMap(f -> f.types.stream()),
                                lookup.index.testTypes())
                        .distinct()
                        .filter(t -> !t.synthetic && !t.local && !t.simple.startsWith("<anon"))
                        .collect(Collectors.groupingBy(t -> Lookup.rel(t.file.path)));
        changes.files()
                .forEach((file, places) -> {
                    List<FType> types = byFile.getOrDefault(file, List.of());
                    Diff diff = new Diff(file, places, types.isEmpty() ? List.of() : lines(file));
                    types.forEach(t -> addType(t, diff, found));
                });
    }

    private List<String> lines(String file) {
        return source.readLines(file);
    }

    /** One changed file: its changed places and its lines. */
    private record Diff(String file, List<GitChanges.Place> places, List<String> lines) {

        /** Whether the lines are changed; a comment in front of them does not count. */
        boolean in(int first, int last) {
            int from = code(first, last);
            return first > 0 && places.stream().anyMatch(p -> p.in(from, last));
        }

        private int code(int first, int last) {
            boolean comment = false;
            for (int i = Math.max(first, 1); i <= Math.min(last, lines.size()); i++) {
                String line = lines.get(i - 1).strip();
                comment |= line.startsWith("/*");
                if (!comment && !line.isEmpty() && !line.startsWith("//")) {
                    return i;
                }
                comment &= !line.contains("*/");
            }
            return first;
        }

        /** The line on which the body of a type named at a line opens. */
        int head(int line) {
            for (int i = line; i <= lines.size(); i++) {
                if (lines.get(i - 1).contains("{")) {
                    return i;
                }
            }
            return line;
        }
    }

    private static void addType(FType t, Diff diff, Found found) {
        for (FMethod m : t.methods) {
            // a generated method stands where its field or type does
            if (m.written() && diff.in(m.firstLine, m.lastLine)) {
                addMethod(t, m, diff.file(), found);
            }
        }
        if (t.file.test) {
            return;
        }
        for (FMember f : t.members) {
            if (diff.in(f.firstLine(), f.lastLine())) {
                Lookup.Member m = new Lookup.Member(t, f);
                add(found, m.display(), diff.file(), f.firstLine(), f.lastLine(), java(m));
            }
        }
        int head = diff.head(t.line);
        if (diff.in(t.firstLine, head)) {
            Source.Named named = java(t);
            found.main().add(new Decl(t.simple, diff.file(), t.firstLine, head, t.lastLine, named));
        }
    }

    private static void addMethod(FType t, FMethod m, String file, Found found) {
        if (JavaTests.test(m)) {
            found.tests().add(new Tests.Found(file, t.display(), m.name, m.line, 0, null));
        } else if (t.file.test) {
            found.helpers().add(m);
        } else {
            String name = t.simple + "." + m.name;
            add(found, name, file, m.firstLine, m.lastLine, java(m));
        }
    }

    private static void add(
            Found found, String name, String file, int first, int last, Source.Named named) {
        found.main().add(new Decl(name, file, first, last, last, named));
    }

    private void addWeb(GitChanges changes, Found found) {
        Symbols symbols = lookup.index.symbols();
        Map<String, Diff> diffs = new HashMap<>();
        for (WebSymbol d : symbols.declared()) {
            List<GitChanges.Place> places = changes.files().get(d.file());
            if (places == null || symbols.test(d)) {
                continue;
            }
            Diff diff = diffs.computeIfAbsent(d.file(), f -> new Diff(f, places, lines(f)));
            boolean type = "class".equals(d.kind()) || !source.webMembers(d).isEmpty();
            for (WebSpan s : symbols.spans(d)) {
                // the members of a type are changed on their own
                int last = type ? diff.head(d.line()) : s.last();
                if (s.file().equals(d.file()) && diff.in(s.first(), last)) {
                    Source.Named named = web(d);
                    found.main()
                            .add(new Decl(d.name(), d.file(), s.first(), last, s.last(), named));
                }
            }
        }
    }

    /** Changed spec files, and the components of changed templates. */
    private void addWhole(GitChanges changes, Found found) {
        changes.files()
                .forEach((file, places) -> {
                    if (WebTests.spec(file)) {
                        int line = places.isEmpty() ? 1 : Math.max(1, places.get(0).first());
                        found.tests().add(new Tests.Found(file, "", null, line, 0, null));
                    } else if (file.endsWith(".html")) {
                        lookup.index
                                .symbols()
                                .templateOwners(file)
                                .forEach(d -> add(found, d.name(), file, 1, 0, web(d)));
                    }
                });
    }

    /** The users no change touched, each once with the changed names it uses. */
    private static List<Reply.Row> affected(Map<Decl, UsedBy.Uses> uses) {
        Map<String, Reach> users = new LinkedHashMap<>();
        Map<String, Set<String>> names = new LinkedHashMap<>();
        uses.forEach((d, u) -> {
            if (d.last() < d.first()) {
                return;
            }
            for (Reach r : u.rows()) {
                if (!d.own(r) && uses.keySet().stream().noneMatch(c -> c.holds(r))) {
                    String key = Lookup.rel(r.file()) + " " + r.who();
                    users.putIfAbsent(key, r);
                    names.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(d.name());
                }
            }
        });
        List<Reply.Row> rows = new ArrayList<>();
        for (String key : users.keySet()) {
            Reach r = users.get(key);
            List<String> of = List.copyOf(names.get(key));
            String some = String.join(", ", of.subList(0, Math.min(NAMES, of.size())));
            String rest = of.size() > NAMES ? ", +" + (of.size() - NAMES) : "";
            String tag = Lookup.tags("uses " + some + rest);
            rows.add(Lookup.row(r.file(), r.line(), r.who() + tag));
        }
        rows.sort(Comparator.comparing(Reply.Row::file).thenComparingInt(Reply.Row::line));
        return rows;
    }

    /** The targets tests are looked for, joined so that one walk serves many. */
    private static List<Tests.Target> targets(Map<Decl, UsedBy.Uses> uses, List<FMethod> helpers) {
        List<Tests.Target> all = new ArrayList<>();
        for (boolean onward : new boolean[] {false, true}) {
            List<Tests.Target> part =
                    uses.values().stream()
                            .flatMap(u -> u.tests().stream())
                            .filter(t -> t.onward() == onward)
                            .toList();
            for (int i = 0; i < part.size(); i += TOGETHER) {
                all.add(joined(part.subList(i, Math.min(part.size(), i + TOGETHER)), onward));
            }
        }
        if (!helpers.isEmpty()) {
            all.add(
                    new Tests.Target(
                            List.of(), helpers, List.of(), List.of(), List.of(), List.of(), false,
                            List.of()));
        }
        return all;
    }

    private static String count(int n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }

    private static Source.Named java(FMethod m) {
        return new Source.Named(List.of(m), List.of(), List.of(), List.of());
    }

    private static Source.Named java(FType t) {
        return new Source.Named(List.of(), List.of(t), List.of(), List.of());
    }

    private static Source.Named java(Lookup.Member m) {
        return new Source.Named(List.of(), List.of(), List.of(m), List.of());
    }

    private static Source.Named web(WebSymbol d) {
        return new Source.Named(List.of(), List.of(), List.of(), List.of(d));
    }

    private static Tests.Target joined(List<Tests.Target> part, boolean onward) {
        return new Tests.Target(
                part.stream().flatMap(t -> t.routes().stream()).distinct().toList(),
                part.stream().flatMap(t -> t.methods().stream()).distinct().toList(),
                part.stream().flatMap(t -> t.types().stream()).distinct().toList(),
                part.stream().flatMap(t -> t.members().stream()).distinct().toList(),
                List.of(),
                part.stream().flatMap(t -> t.users().stream()).distinct().toList(),
                onward,
                part.stream().flatMap(t -> t.web().stream()).distinct().toList());
    }
}
