package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.TemplateOutline;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The {@code brief} of several targets: what to hand to whoever changes them, with nothing shown
 * twice. A name that stands for nothing or for more than one thing is answered alone.
 */
final class Brief {

    /** The test classes a brief names. */
    private static final int TEST_ROWS = 15;

    /** The code lines one brief may show. */
    private static final int CODE_LINES = 1500;

    private static final int TARGETS = 40;

    private final Lookup lookup;
    private final Source source;
    private final SourceLines lines;
    private final SourceFiles files;

    private final UsedBy usedBy;

    Brief(Lookup lookup, Source source, UsedBy usedBy) {
        this.usedBy = usedBy;
        this.lookup = lookup;
        this.source = source;
        this.lines = new SourceLines(source, lookup);
        this.files = new SourceFiles(source, lookup);
    }

    /** One thing the code section shows; no lines for an outline. */
    private record Piece(Object what, String file, int first, int last) {

        static Piece outline(Object what) {
            return new Piece(what, "", 0, 0);
        }

        boolean code() {
            return first > 0;
        }

        boolean covers(Piece other) {
            return code()
                    && other.code()
                    && file.equals(other.file)
                    && first <= other.first
                    && last >= other.last;
        }
    }

    /** A range of lines that no declaration answers for. */
    private record Plain(String note) {}

    /** A template in its own file, shown by its landmarks. */
    private record Page(String file) {}

    /** What one target stands for, or the problem that keeps it from standing for one thing. */
    private record Target(String name, List<Piece> pieces, Sought sought, String problem) {

        static Target of(String name, List<Piece> pieces, Sought sought) {
            return new Target(name, pieces, sought, null);
        }

        static Target failed(String name, String problem) {
            return new Target(name, List.of(), null, problem);
        }
    }

    /** The direct users of a target in main code and what tests are sought for it. */
    record Uses(List<Reach> rows, List<Tests.Target> tests) {

        static final Uses NONE = new Uses(List.of(), List.of());
    }

    /** The uses of a target, asked when the brief is written; users only of a named member. */
    private record Sought(boolean member, Supplier<Uses> uses) {

        static final Sought NOTHING = new Sought(false, () -> Uses.NONE);
    }

    Grammar.Briefed of(List<String> asked) {
        List<String> names = new ArrayList<>(new LinkedHashSet<>(asked));
        if (names.isEmpty() || names.get(0).isEmpty()) {
            return new Grammar.Briefed("brief needs at least one target.\n", true);
        }
        if (names.size() > TARGETS) {
            return new Grammar.Briefed(
                    "At most " + TARGETS + " targets; " + names.size() + " were asked.\n", true);
        }
        List<Target> targets = names.stream().map(this::target).toList();
        StringBuilder problems = new StringBuilder();
        targets.stream()
                .filter(t -> t.problem() != null)
                .forEach(t -> problems.append(t.problem().stripTrailing()).append('\n'));
        if (problems.length() > 0) {
            return new Grammar.Briefed(problems.toString(), true);
        }
        return new Grammar.Briefed(answer(targets), false);
    }

    private String answer(List<Target> targets) {
        List<Piece> pieces = distinct(targets);
        int[] budget = {CODE_LINES};
        List<Piece> shown = new ArrayList<>();
        Set<Object> said = Collections.newSetFromMap(new IdentityHashMap<>());
        String code = code(pieces, budget, shown, said);
        Map<String, Uses> uses = new LinkedHashMap<>();
        Set<String> members = new HashSet<>();
        for (Target t : targets) {
            uses.put(t.name, t.sought.uses().get());
            if (t.sought.member()) {
                members.add(t.name);
            }
        }
        StringBuilder out = new StringBuilder("brief: ");
        out.append(count(targets.size(), "target"))
                .append(", ")
                .append(count(CODE_LINES - budget[0], "code line"))
                .append('\n');
        part(out, "code", code);
        part(out, "used by", users(uses, members, shown));
        part(out, "tests", tests(uses));
        part(out, "around", around(targets, pieces, said));
        return out.toString();
    }

    static String count(int n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }

    private static void part(StringBuilder out, String name, String text) {
        if (!text.isEmpty()) {
            out.append("## ").append(name).append('\n').append(text);
        }
    }

    private Target target(String name) {
        SourceLines.Read read = lines.read(name);
        if (read != null) {
            return read.problem() != null
                    ? Target.failed(name, read.problem())
                    : atLines(name, read);
        }
        SourceFiles.FilePath path = files.path(name);
        if (path != null) {
            return path.problem() != null
                    ? Target.failed(name, path.problem())
                    : ofFile(name, path.file());
        }
        Source.Named named = source.named(name);
        if (!named.java() && named.web().isEmpty()) {
            return Target.failed(name, lookup.notFound(name));
        }
        String several = several(name, named);
        if (several != null) {
            return Target.failed(name, several);
        }
        List<Piece> pieces = new ArrayList<>();
        named.methods().forEach(m -> pieces.add(method(m)));
        named.types().forEach(t -> pieces.add(type(t)));
        named.members().forEach(m -> pieces.add(member(m)));
        named.web().forEach(d -> addWeb(d, pieces));
        return Target.of(name, pieces, sought(name, named));
    }

    /** What used_by is asked for a name that stands for one thing. */
    private Sought sought(String name, Source.Named named) {
        boolean test =
                named.java()
                        && named.methods().stream().allMatch(m -> m.owner.file.test)
                        && named.types().stream().allMatch(t -> t.file.test)
                        && named.members().stream().allMatch(m -> m.owner().file.test);
        if (test) {
            return Sought.NOTHING;
        }
        boolean member =
                !named.methods().isEmpty()
                        || !named.members().isEmpty()
                        || !named.java() && named.web().stream().anyMatch(Brief::member);
        return new Sought(member, () -> usedBy.uses(name));
    }

    static Source.Named java(FMethod m) {
        return java(List.of(m), List.of(), List.of());
    }

    static Source.Named java(FType t) {
        return java(List.of(), List.of(t), List.of());
    }

    static Source.Named java(Lookup.Member m) {
        return java(List.of(), List.of(), List.of(m));
    }

    private static Source.Named java(
            List<FMethod> methods, List<FType> types, List<Lookup.Member> members) {
        return new Source.Named(methods, types, members, List.of());
    }

    static Source.Named web(List<WebSymbol> web) {
        return new Source.Named(List.of(), List.of(), List.of(), web);
    }

    /** Whether a web declaration is a member or a value, not a type. */
    private static boolean member(WebSymbol d) {
        return !"class".equals(d.kind()) && !"type".equals(d.kind());
    }

    /** The users each member has beside the code shown, a user of several members once. */
    private static String users(Map<String, Uses> uses, Set<String> members, List<Piece> shown) {
        Map<String, List<Reach>> found = new LinkedHashMap<>();
        Map<String, Set<String>> targets = new LinkedHashMap<>();
        uses.forEach((name, u) -> {
            if (!members.contains(name)) {
                return;
            }
            for (Reach r : u.rows()) {
                String who = r.who().replaceFirst(" x\\d+$", "");
                String file = Lookup.rel(r.file());
                if (shown.stream()
                        .anyMatch(p ->
                                p.file.equals(file) && p.first <= r.line() && r.line() <= p.last)) {
                    continue;
                }
                String key = r.fold() ? file + " " + who : file + ":" + r.line() + " " + who;
                found.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
                targets.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(name);
            }
        });
        Map<String, List<Reply.Row>> byTarget = new LinkedHashMap<>();
        found.forEach((key, reaches) -> {
            List<String> of = List.copyOf(targets.get(key));
            Reply.Row row = UsedBy.text(merged(reaches));
            if (of.size() > 1) {
                String text = row.text() + Lookup.tags("uses " + String.join(", ", of));
                row = new Reply.Row(row.file(), row.line(), row.last(), text);
            }
            byTarget.computeIfAbsent(of.get(0), k -> new ArrayList<>()).add(row);
        });
        StringBuilder out = new StringBuilder();
        byTarget.forEach((name, rows) -> Reply.section(out, name, rows, 1));
        return out.toString();
    }

    /** One row for the lines at which a user names several targets. */
    private static Reach merged(List<Reach> reaches) {
        Reach first = reaches.get(0);
        if (reaches.size() == 1) {
            return first;
        }
        List<Integer> at =
                reaches.stream()
                        .flatMap(r -> Stream.concat(Stream.of(r.line()), r.also().stream()))
                        .distinct()
                        .sorted()
                        .toList();
        String who = first.who().replaceFirst(" x\\d+$", "");
        return new Reach(
                first.file(),
                at.get(0),
                at.size() > 1 ? who + " x" + at.size() : who,
                first.depth(),
                first.how(),
                first.fold(),
                at.subList(1, at.size()));
    }

    private String tests(Map<String, Uses> uses) {
        List<Tests.Target> sought =
                uses.values().stream().flatMap(u -> u.tests().stream()).toList();
        StringBuilder out = new StringBuilder();
        new Tests(lookup).nearest(out, sought, TEST_ROWS);
        return out.toString();
    }

    /** The problem of a name that stands for several types or files; null for one. */
    private String several(String name, Source.Named named) {
        StringBuilder out = new StringBuilder();
        if (named.types().size() > 1) {
            Source.appendNamesakes(out, name, named.types());
            return out.toString();
        }
        boolean test =
                named.methods().stream().allMatch(m -> m.owner.file.test)
                        && named.members().stream().allMatch(m -> m.owner().file.test);
        Function<String, List<FType>> typesNamed = test ? lookup::findTestTypes : lookup::findTypes;
        boolean manyOwners = named.types().isEmpty() && owners(name, typesNamed) > 1;
        long webFiles = named.web().stream().map(WebSymbol::file).distinct().count();
        boolean both = named.java() && webFiles > 0;
        if (!manyOwners && !both && webFiles <= 1) {
            return null;
        }
        List<Reply.Row> rows = new ArrayList<>();
        named.methods().forEach(m -> rows.add(Lookup.row(m.owner.file.path, m.line, m.display())));
        named.types().forEach(t -> rows.add(Lookup.row(t.file.path, t.line, t.fqn)));
        named.members()
                .forEach(m ->
                        rows.add(Lookup.row(m.owner().file.path, m.member().line(), m.display())));
        named.web().forEach(d -> rows.add(Lookup.row(d.file(), d.line(), d.name())));
        out.append(name).append(" names several types or files; ask for one by file:line:\n");
        Reply.rows(out, rows);
        return out.toString();
    }

    /** How many of the types the owner part names have the method or member. */
    private long owners(String name, Function<String, List<FType>> typesNamed) {
        TargetText text = TargetText.split(name);
        if (text == null) {
            text = TargetText.constructor(name);
        }
        if (text == null) {
            return 0;
        }
        return Source.distinctTypes(typesNamed.apply(text.owner())).stream()
                .filter(t ->
                        !lookup.findMethods(name, o -> List.of(t)).isEmpty()
                                || !lookup.findMembers(name, o -> List.of(t)).isEmpty())
                .count();
    }

    private Target ofFile(String name, String file) {
        List<Piece> pieces = new ArrayList<>();
        files.topTypes(file).forEach(t -> pieces.add(Piece.outline(t)));
        if (file.endsWith(".html")) {
            pieces.add(Piece.outline(new Page(file)));
        } else {
            files.topWeb(file).forEach(d -> pieces.add(Piece.outline(d)));
        }
        List<FType> types = files.topTypes(file);
        List<WebSymbol> web = files.topWeb(file);
        return Target.of(
                name,
                pieces,
                new Sought(
                        false,
                        () ->
                                web.isEmpty()
                                        ? usedBy.uses(name, java(List.of(), main(types), List.of()))
                                        : usedBy.uses(name, web(web))));
    }

    private static List<FType> main(List<FType> types) {
        return types.stream().filter(t -> !t.file.test).toList();
    }

    private Target atLines(String name, SourceLines.Read read) {
        SourceLines.Asked asked = read.asked();
        Object what =
                Optional.ofNullable(lines.holder(asked, new int[] {CODE_LINES}))
                        .<Object>map(SourceLines.Holder::what)
                        .orElseGet(() -> new Plain(read.end()));
        List<Piece> pieces = new ArrayList<>();
        if (what instanceof FMethod m) {
            pieces.add(method(m));
        } else if (what instanceof Lookup.Member m) {
            pieces.add(member(m));
        } else if (what instanceof FType t && type(t).code()) {
            pieces.add(type(t));
        } else if (what instanceof SourceLines.Web web
                && (!web.type()
                        || Source.isShort(
                                web.span().first(), web.span().last(), new int[] {CODE_LINES}))) {
            pieces.add(span(web.symbol(), web.span()));
        } else if (what instanceof TemplateOutline.Landmark part) {
            pieces.add(new Piece(new Plain(""), asked.file(), part.first(), part.last()));
        } else {
            pieces.add(new Piece(new Plain(read.end()), asked.file(), asked.first(), asked.last()));
        }
        return Target.of(name, pieces, sought(name, what));
    }

    /** What used_by is asked for the declaration that holds asked lines. */
    private Sought sought(String name, Object what) {
        if (what instanceof FMethod m && !m.owner.file.test) {
            return new Sought(
                    true, () -> usedBy.uses(name, java(List.of(m), List.of(), List.of())));
        }
        if (what instanceof Lookup.Member m && !m.owner().file.test) {
            return new Sought(
                    true, () -> usedBy.uses(name, java(List.of(), List.of(), List.of(m))));
        }
        if (what instanceof FType t && !t.file.test) {
            return new Sought(
                    false, () -> usedBy.uses(name, java(List.of(), List.of(t), List.of())));
        }
        if (what instanceof SourceLines.Web web && !lookup.index.symbols().test(web.symbol())) {
            return new Sought(
                    member(web.symbol()), () -> usedBy.uses(name, web(List.of(web.symbol()))));
        }
        return Sought.NOTHING;
    }

    private Piece method(FMethod m) {
        boolean written = !m.implicit && !m.recordAccessor && m.lombokField == null;
        if (!written) {
            String field = m.recordAccessor ? m.name : m.lombokField;
            return Optional.ofNullable(field)
                    .map(m.owner::member)
                    .map(f -> member(new Lookup.Member(m.owner, f)))
                    .orElseGet(() -> Piece.outline(m));
        }
        if (m.firstLine <= 0 || m.lastLine < m.firstLine) {
            return Piece.outline(m);
        }
        String path = m.owner.file.path;
        int first = source.codeStart(path, m.firstLine, m.lastLine);
        return new Piece(m, Lookup.rel(path), first, m.lastLine);
    }

    private Piece member(Lookup.Member m) {
        FMember f = m.member();
        String path = m.owner().file.path;
        int first = f.firstLine() > 0 ? f.firstLine() : f.line();
        int last = f.lastLine() >= first ? f.lastLine() : f.line();
        return new Piece(m, Lookup.rel(path), source.codeStart(path, first, last), last);
    }

    /** A short type as code, a long one as its outline. */
    private Piece type(FType t) {
        if (t.synthetic || t.firstLine <= 0 || t.lastLine < t.firstLine) {
            return Piece.outline(t);
        }
        int first = source.codeStart(t.file.path, t.firstLine, t.lastLine);
        return t.lastLine - first < Source.SHORT_TYPE
                ? new Piece(t, Lookup.rel(t.file.path), first, t.lastLine)
                : Piece.outline(t);
    }

    private void addWeb(WebSymbol d, List<Piece> pieces) {
        List<WebSpan> spans = lookup.index.symbols().spans(d);
        boolean type =
                "class".equals(d.kind())
                        || "type".equals(d.kind()) && !source.webMembers(d).isEmpty();
        boolean whole =
                !type
                        || spans.size() == 1
                                && spans.get(0).last() - spans.get(0).first() < Source.SHORT_TYPE;
        if (whole) {
            spans.forEach(s -> pieces.add(span(d, s)));
        } else {
            pieces.add(Piece.outline(d));
        }
    }

    private static Piece span(WebSymbol d, WebSpan s) {
        return new Piece(new SourceLines.Web(d, s, false), s.file(), s.first(), s.last());
    }

    /** The pieces of all targets, without those whose lines another one shows. */
    private static List<Piece> distinct(List<Target> targets) {
        List<Piece> all = targets.stream().flatMap(t -> t.pieces().stream()).distinct().toList();
        List<Piece> kept = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Piece p = all.get(i);
            int at = i;
            boolean inside =
                    all.stream()
                            .anyMatch(o ->
                                    !o.equals(p)
                                            && o.last - o.first < CODE_LINES
                                            && o.covers(p)
                                            && (!p.covers(o) || all.indexOf(o) < at));
            if (!inside) {
                kept.add(p);
            }
        }
        return kept;
    }

    /** The code pieces; {@code said} takes what needs no row of its own afterwards. */
    private String code(List<Piece> pieces, int[] budget, List<Piece> shown, Set<Object> said) {
        said.addAll(declared(pieces));
        for (Piece p : pieces) {
            if (!p.code() && p.what instanceof FType t) {
                said.addAll(t.members);
            }
        }
        StringBuilder out = new StringBuilder();
        for (Piece p : pieces) {
            int left = budget[0];
            append(out, p, pieces, said, budget);
            if (budget[0] < left) {
                shown.add(p);
            }
        }
        return out.toString();
    }

    /** The fields and methods whose code is a piece of its own, by identity. */
    private static Set<Object> declared(List<Piece> pieces) {
        Set<Object> declared = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Piece p : pieces) {
            if (p.what instanceof Lookup.Member m) {
                declared.add(m.member());
            } else if (p.what instanceof FMethod m) {
                declared.add(m);
            }
        }
        return declared;
    }

    private void append(
            StringBuilder out, Piece p, List<Piece> pieces, Set<Object> said, int[] budget) {
        if (p.what instanceof FMethod m) {
            source.appendMethod(out, m, budget, said);
        } else if (p.what instanceof Lookup.Member m) {
            source.appendMember(out, m, budget);
        } else if (p.what instanceof FType t && p.code()) {
            source.appendCode(
                    out, source.typeHeader(t, p.first), t.file.path, p.first, p.last, budget);
        } else if (p.what instanceof FType t) {
            Reply.rows(out, source.typeRows(t, true, o -> shown(o, t, pieces)));
        } else if (p.what instanceof SourceLines.Web web) {
            source.appendSpan(out, web.symbol(), web.span(), budget);
        } else if (p.what instanceof WebSymbol d) {
            Reply.rows(out, source.webRows(d, m -> shown(m, pieces)));
        } else if (p.what instanceof Page page) {
            out.append(new TemplateDocument(source).outline(page.file(), budget));
        } else if (p.what instanceof Plain plain) {
            appendPlain(out, p, pieces, budget);
            out.append(plain.note());
        }
    }

    /** Whether the outline of a type leaves out the declaration: its code is in the brief. */
    private static boolean shown(Object o, FType t, List<Piece> pieces) {
        if (declared(pieces).contains(o)) {
            return true;
        }
        int first = 0;
        int last = 0;
        if (o instanceof FMethod m) {
            first = m.firstLine;
            last = m.lastLine;
        } else if (o instanceof FMember f) {
            first = f.firstLine();
            last = f.lastLine();
        } else if (o instanceof FType n) {
            first = n.firstLine;
            last = n.lastLine;
        }
        Piece declared = new Piece(o, Lookup.rel(t.file.path), first, last);
        return first > 0
                && pieces.stream()
                        .anyMatch(p ->
                                p.what instanceof Plain && p.covers(declared)
                                        || p.what instanceof FType && p.covers(declared));
    }

    private static boolean shown(WebSymbol member, List<Piece> pieces) {
        return pieces.stream()
                .anyMatch(p ->
                        p.code()
                                && p.file.equals(member.file())
                                && p.first <= member.line()
                                && member.line() <= p.last);
    }

    /**
     * The outline of each long type that holds a named member and has none yet, without what is
     * already said.
     */
    private String around(List<Target> targets, List<Piece> pieces, Set<Object> said) {
        Set<Object> holders = new LinkedHashSet<>();
        targets.stream()
                .flatMap(t -> t.pieces().stream())
                .forEach(p -> holder(p).ifPresent(holders::add));
        pieces.stream().filter(p -> !p.code()).forEach(p -> holders.remove(p.what));
        StringBuilder out = new StringBuilder();
        for (Object holder : holders) {
            if (holder instanceof FType t) {
                Reply.rows(
                        out,
                        source.typeRows(t, true, o -> said.contains(o) || shown(o, t, pieces)));
            } else if (holder instanceof WebSymbol d) {
                Reply.rows(out, source.webRows(d, m -> shown(m, pieces)));
            }
        }
        return out.toString();
    }

    /** The long type a piece is a member of. */
    private Optional<Object> holder(Piece p) {
        if (p.what instanceof FMethod m) {
            boolean anonymous = m.owner.simple.startsWith("<anon");
            return longType(anonymous ? Lookup.enclosingNamed(m.owner) : m.owner);
        }
        if (p.what instanceof Lookup.Member m) {
            return longType(m.owner());
        }
        if (p.what instanceof SourceLines.Web web && web.symbol().name().contains(".")) {
            WebSymbol d = web.symbol();
            String type = d.name().substring(0, d.name().lastIndexOf('.'));
            return lookup.index.symbols().declared().stream()
                    .filter(o -> o.name().equals(type) && o.file().equals(d.file()))
                    .filter(o -> !member(o) && source.end(o) - o.line() >= Source.SHORT_TYPE)
                    .<Object>map(o -> o)
                    .findFirst();
        }
        return Optional.empty();
    }

    private static Optional<Object> longType(FType t) {
        return Optional.ofNullable(t)
                .filter(o -> !o.synthetic && o.lastLine - o.firstLine >= Source.SHORT_TYPE)
                .map(o -> o);
    }

    /** The asked lines that no other piece shows. */
    private void appendPlain(StringBuilder out, Piece p, List<Piece> pieces, int[] budget) {
        int from = p.first;
        for (int line = p.first; line <= p.last + 1; line++) {
            int at = line;
            boolean taken =
                    line > p.last
                            || pieces.stream()
                                    .anyMatch(o ->
                                            !(o.what instanceof Plain)
                                                    && o.code()
                                                    && o.file.equals(p.file)
                                                    && o.first <= at
                                                    && at <= o.last);
            if (!taken) {
                continue;
            }
            if (from < line) {
                String header = p.file + ":" + from + "-" + (line - 1);
                source.appendCode(out, header, p.file, from, line - 1, budget);
            }
            from = line + 1;
        }
    }
}
