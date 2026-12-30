package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The {@code brief} of several targets: what to hand to whoever changes them, with nothing shown
 * twice. A name that stands for nothing or for more than one thing is answered alone.
 */
final class Brief {

    /** The code lines one brief may show. */
    private static final int CODE_LINES = 1500;

    private static final int TARGETS = 40;

    private final Lookup lookup;
    private final Source source;
    private final SourceLines lines;
    private final SourceFiles files;

    Brief(Lookup lookup, Source source) {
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

    /** What one target stands for, or the problem that keeps it from standing for one thing. */
    private record Target(String name, List<Piece> pieces, String problem) {

        static Target of(String name, List<Piece> pieces) {
            return new Target(name, pieces, null);
        }

        static Target failed(String name, String problem) {
            return new Target(name, List.of(), problem);
        }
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
        String code = code(pieces, budget);
        StringBuilder out = new StringBuilder("brief: ");
        out.append(count(targets.size(), "target"))
                .append(", ")
                .append(count(CODE_LINES - budget[0], "code line"))
                .append('\n');
        part(out, "code", code);
        return out.toString();
    }

    private static String count(int n, String what) {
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
        named.web().forEach(d -> web(d, pieces));
        return Target.of(name, pieces);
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
        files.topWeb(file).forEach(d -> pieces.add(Piece.outline(d)));
        return Target.of(name, pieces);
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
        } else {
            pieces.add(new Piece(new Plain(read.end()), asked.file(), asked.first(), asked.last()));
        }
        return Target.of(name, pieces);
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

    private void web(WebSymbol d, List<Piece> pieces) {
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

    private String code(List<Piece> pieces, int[] budget) {
        // the fields and implementations that need no row of their own
        Set<Object> said = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Piece p : pieces) {
            if (p.what instanceof Lookup.Member m) {
                said.add(m.member());
            } else if (p.what instanceof FMethod m) {
                said.add(m);
            }
        }
        StringBuilder out = new StringBuilder();
        for (Piece p : pieces) {
            append(out, p, pieces, said, budget);
        }
        return out.toString();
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
            Reply.rows(out, source.typeRows(t, true, o -> shown(o, t, pieces, said)));
        } else if (p.what instanceof SourceLines.Web web) {
            source.appendSpan(out, web.symbol(), web.span(), budget);
        } else if (p.what instanceof WebSymbol d) {
            Reply.rows(out, source.webRows(d, m -> shown(m, pieces)));
        } else if (p.what instanceof Plain plain) {
            appendPlain(out, p, pieces, budget);
            out.append(plain.note());
        }
    }

    /** Whether the outline of a type leaves out the declaration: its code is in the brief. */
    private static boolean shown(Object o, FType t, List<Piece> pieces, Set<Object> said) {
        if (said.contains(o)) {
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
