package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Signatures.Signature;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** {@code source}: declarations and code of a method, constructor, field or type. */
record Source(Lookup lookup) {

    /** Code lines one reply may show. */
    static final int CODE_LINES = 400;

    String of(String target, int[] budget) {
        String asked = target.strip();
        List<FMethod> methods = distinctMethods(lookup.findMethods(asked));
        List<FType> types =
                methods.isEmpty() ? distinctTypes(lookup.findTypes(asked)) : new ArrayList<>();
        List<Lookup.Member> members =
                methods.isEmpty() && types.isEmpty()
                        ? new ArrayList<>(lookup.findMembers(asked))
                        : new ArrayList<>();
        if (methods.isEmpty() && types.isEmpty() && members.isEmpty()) {
            List<WebSymbol> web = lookup.webSymbols(asked);
            StringBuilder out = new StringBuilder();
            web.forEach(d -> appendWeb(out, d, budget));
            return web.isEmpty() ? lookup.notFound(asked) : out.toString();
        }
        methods.sort(
                Comparator.comparing((FMethod m) -> m.owner.file.path)
                        .thenComparingInt(m -> m.firstLine)
                        .thenComparing(FMethod::display));
        types.sort(
                Comparator.comparing((FType t) -> t.file.path)
                        .thenComparingInt(t -> t.line)
                        .thenComparing(t -> t.fqn));
        members.sort(
                Comparator.comparing((Lookup.Member m) -> m.owner().file.path)
                        .thenComparingInt(m -> m.member().line())
                        .thenComparing(Lookup.Member::display));
        StringBuilder out = new StringBuilder();
        for (FMethod m : methods) {
            appendMethod(out, m, budget);
        }
        for (FType t : types) {
            appendType(out, t);
        }
        for (Lookup.Member m : members) {
            appendMember(out, m, budget);
        }
        // the web code can have the same name; a generated copy of the Java type says nothing new
        lookup.webSymbols(asked).stream()
                .filter(d -> !lookup.index.symbols().generated(d))
                .forEach(d -> appendWeb(out, d, budget));
        return out.toString();
    }

    /** A web declaration: its code; a class by its members' rows, as a Java type. */
    private void appendWeb(StringBuilder out, WebSymbol d, int[] budget) {
        if ("class".equals(d.kind())) {
            appendWebClass(out, d);
            return;
        }
        for (WebSpan s : lookup.index.symbols().spans(d)) {
            int count = s.last() - s.first() + 1;
            out.append(s.file())
                    .append(':')
                    .append(s.first())
                    .append('-')
                    .append(s.last())
                    .append("  ")
                    .append(d.name());
            if (count > budget[0]) {
                out.append("  [not shown: ").append(count).append(" lines]\n");
                continue;
            }
            budget[0] -= count;
            out.append('\n');
            appendCodeLines(out, s.file(), s.first(), s.last());
        }
    }

    /** A web class: what Angular knows of it, then one row per member with its signature. */
    private void appendWebClass(StringBuilder out, WebSymbol d) {
        Symbols symbols = lookup.index.symbols();
        Map<String, Signature> signatures = symbols.signatures(d);
        List<Reply.Row> rows = new ArrayList<>();
        String angular = symbols.angular(d);
        rows.add(
                Lookup.row(
                        d.file(),
                        d.line(),
                        angular.isEmpty() ? d.name() : d.name() + "  " + angular));
        symbols.declared().stream()
                .filter(m -> m.file().equals(d.file()) && m.name().startsWith(d.name() + "."))
                .forEach(m -> {
                    String name = m.name().substring(d.name().length() + 1);
                    Signature s = signatures.get(m.line() + ":" + name);
                    rows.add(
                            Lookup.row(
                                    m.file(),
                                    m.line(),
                                    s == null
                                            ? name
                                            : Outline.line(
                                                    s.text(), Outline.sentence(s.comment()))));
                });
        Reply.rows(out, rows);
    }

    private static List<FMethod> distinctMethods(List<FMethod> methods) {
        Set<FMethod> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<FMethod> out = new ArrayList<>();
        for (FMethod m : methods) {
            if (seen.add(m)) {
                out.add(m);
            }
        }
        return out;
    }

    private static List<FType> distinctTypes(List<FType> types) {
        Set<FType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<FType> out = new ArrayList<>();
        for (FType t : types) {
            if (seen.add(t)) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * A method or constructor: header, lines, uses, and implementations for an interface method.
     */
    private void appendMethod(StringBuilder out, FMethod m, int[] budget) {
        if (m.implicit) {
            Reply.rows(out, List.of(Lookup.row(m.owner.file.path, m.line, m.display())));
            return;
        }
        String fieldName = m.recordAccessor ? m.name : m.lombokField;
        if (fieldName != null) {
            Lookup.Member field = fieldOf(m, fieldName);
            if (field != null) {
                appendMember(out, field, budget);
                return;
            }
        }
        if (m.firstLine <= 0 || m.lastLine < m.firstLine) {
            Reply.rows(out, List.of(Lookup.row(m.owner.file.path, m.line, m.display())));
            return;
        }
        int first = codeStart(m.owner.file.path, m.firstLine, m.lastLine);
        int count = m.lastLine - first + 1;
        String header = methodHeader(m, first);
        if (count > budget[0]) {
            out.append(header).append("  [not shown: ").append(count).append(" lines]\n");
            return;
        }
        budget[0] -= count;
        out.append(header).append('\n');
        appendCodeLines(out, m.owner.file.path, first, m.lastLine);
        appendUses(out, m);
        if (m.owner.isInterface) {
            appendImplementations(out, m);
        }
    }

    private static String methodHeader(FMethod m, int first) {
        return Lookup.rel(m.owner.file.path) + ":" + first + "-" + m.lastLine + "  " + m.display();
    }

    private Lookup.Member fieldOf(FMethod m, String name) {
        for (FType t = m.owner; t != null; t = t.outer) {
            FMember f = t.member(name);
            if (f != null) {
                return new Lookup.Member(t, f);
            }
        }
        return null;
    }

    /** Fields of the method's own type that its body reads or writes, once. */
    private void appendUses(StringBuilder out, FMethod m) {
        List<Reply.Row> rows = new ArrayList<>();
        m.owner.members.stream()
                .filter(f -> referenced(m, f))
                .sorted(Comparator.comparingInt(FMember::line).thenComparing(FMember::name))
                .forEach(f -> {
                    String subject = m.owner.display() + "." + f.name();
                    if (f.type() != null && !f.type().isEmpty()) {
                        subject += "  " + f.type();
                    }
                    rows.add(Lookup.row(m.owner.file.path, f.line(), subject));
                });
        Reply.section(out, "uses", rows, 1);
    }

    private boolean referenced(FMethod m, FMember f) {
        for (MemberUse u : lookup.index.memberUses(f.name())) {
            if (u.ctx().method == m && lookup.typing.memberOwners(u).contains(m.owner)) {
                return true;
            }
        }
        return false;
    }

    /** An interface method's implementations, one row each. */
    private void appendImplementations(StringBuilder out, FMethod target) {
        List<FMethod> impls = new ArrayList<>();
        for (FMethod m : lookup.index.methods(target.name)) {
            if (m != target
                    && !impls.contains(m)
                    && m.owner != target.owner
                    && lookup.typing.reaches(m, target)) {
                impls.add(m);
            }
        }
        impls.sort(
                Comparator.comparing((FMethod m) -> m.owner.file.path)
                        .thenComparingInt(m -> m.line)
                        .thenComparing(FMethod::display));
        Reply.rows(
                out,
                impls.stream()
                        .map(m -> Lookup.row(m.owner.file.path, m.line, m.display()))
                        .toList());
    }

    /**
     * A type: its declaration row, then one row per field and method with its signature, with lines
     * and no bodies.
     */
    private void appendType(StringBuilder out, FType t) {
        record MemberRow(int line, String name, String subject) {}
        List<String> lines = readLines(t.file.path);
        List<MemberRow> rows = new ArrayList<>();
        for (FMember f : t.members) {
            rows.add(
                    new MemberRow(
                            f.line(),
                            f.name(),
                            Outline.line(Outline.field(t, f), Outline.doc(lines, f.firstLine()))));
        }
        for (FMethod m : t.methods) {
            String doc = m.implicit ? "" : Outline.doc(lines, m.firstLine);
            rows.add(new MemberRow(m.line, m.display(), Outline.line(Outline.method(m), doc)));
        }
        rows.sort(Comparator.comparingInt(MemberRow::line).thenComparing(MemberRow::name));
        List<Reply.Row> printed = new ArrayList<>();
        printed.add(Lookup.row(t.file.path, t.line, t.display()));
        rows.forEach(r -> printed.add(Lookup.row(t.file.path, r.line(), r.subject())));
        Reply.rows(out, printed);
    }

    /** A field: its declaration lines. */
    private void appendMember(StringBuilder out, Lookup.Member m, int[] budget) {
        FType owner = m.owner();
        FMember f = m.member();
        int first = f.firstLine() > 0 ? f.firstLine() : f.line();
        int last = f.lastLine() >= first ? f.lastLine() : f.line();
        first = codeStart(owner.file.path, first, last);
        int count = last - first + 1;
        String header =
                Lookup.rel(owner.file.path)
                        + ":"
                        + first
                        + "-"
                        + last
                        + "  "
                        + owner.display()
                        + "."
                        + f.name();
        if (count > budget[0]) {
            out.append(header).append("  [not shown: ").append(count).append(" lines]\n");
            return;
        }
        budget[0] -= count;
        out.append(header).append('\n');
        appendCodeLines(out, owner.file.path, first, last);
    }

    /** The first line without the line comments a blank line sets apart: a section banner. */
    private int codeStart(String path, int first, int last) {
        List<String> lines = readLines(path);
        int start = first;
        for (int line = first; line <= Math.min(last, lines.size()); line++) {
            String text = lines.get(line - 1).strip();
            if (text.isEmpty()) {
                start = line + 1;
            } else if (!text.startsWith("//")) {
                return start;
            }
        }
        return first;
    }

    private void appendCodeLines(StringBuilder out, String path, int first, int last) {
        List<String> lines = readLines(path);
        for (int line = first; line <= last; line++) {
            if (line < 1 || line > lines.size()) {
                continue;
            }
            String text = lines.get(line - 1);
            out.append(line);
            out.append(':');
            if (!text.isEmpty()) {
                out.append(' ').append(text);
            }
            out.append('\n');
        }
    }

    private List<String> readLines(String path) {
        try {
            return Files.readAllLines(
                    Path.of(lookup.index.root).resolve(path), StandardCharsets.UTF_8);
        } catch (IOException | InvalidPathException e) {
            return List.of();
        }
    }
}
