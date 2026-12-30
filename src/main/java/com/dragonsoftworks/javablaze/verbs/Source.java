package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Signatures.Signature;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/** {@code source}: declarations and code of a method, constructor, field or type. */
record Source(Lookup lookup) {

    /** Code lines one reply may show. */
    static final int CODE_LINES = 800;

    /** A file or type no longer than this is shown as code, not as an outline. */
    static final int SHORT = 200;

    /** Characters one code line shows before it is cut. */
    static final int LINE_CHARS = 300;

    /** Characters one reply shows at most. */
    static final int REPLY_CHARS = 50_000;

    String of(String target, int[] budget) {
        return reply(target, budget, false);
    }

    /** As #of for one target asked by itself: the code of a method or type ends with its tests. */
    String alone(String target, int[] budget) {
        return reply(target, budget, true);
    }

    private String reply(String target, int[] budget, boolean alone) {
        Map<String, SourceFiles.Text> previous = SourceFiles.beginReads();
        try {
            return capped(replyText(target, budget, alone));
        } finally {
            SourceFiles.endReads(previous);
        }
    }

    private String replyText(String target, int[] budget, boolean alone) {
        String asked = target.strip();
        String lines = new SourceLines(this, lookup).of(asked, budget);
        if (lines != null) {
            return lines;
        }
        String outline = new SourceFiles(this, lookup).of(asked, budget);
        if (outline != null) {
            return outline;
        }
        Named named = named(asked);
        if (!named.java()) {
            return named.web().isEmpty()
                    ? lookup.notFound(asked)
                    : webReply(asked, named.web(), budget, alone);
        }
        List<FMethod> methods = named.methods();
        List<FType> types = named.types();
        List<Lookup.Member> members = named.members();
        StringBuilder out = new StringBuilder();
        for (FMethod m : methods) {
            appendMethod(out, m, budget);
        }
        boolean typeCode = appendTypes(out, asked, types, budget);
        for (Lookup.Member m : members) {
            appendMember(out, m, budget);
        }
        // the web code can have the same name; a generated copy of the Java type says nothing new
        named.web().forEach(d -> appendWeb(out, d, budget));
        if (alone && members.isEmpty()) {
            appendTests(out, asked, methods, typeCode ? types : List.of());
        }
        return out.toString();
    }

    /**
     * What a name stands for: Java declarations, with the web ones of the same name, or web ones
     * alone; all empty when nothing has the name.
     */
    private record Named(
            List<FMethod> methods,
            List<FType> types,
            List<Lookup.Member> members,
            List<WebSymbol> web) {

        boolean java() {
            return !methods.isEmpty() || !types.isEmpty() || !members.isEmpty();
        }
    }

    private Named named(String asked) {
        List<FMethod> methods = new ArrayList<>();
        List<FType> types = new ArrayList<>();
        List<Lookup.Member> members = new ArrayList<>();
        if (!find(asked, lookup::findTypes, methods, types, members)) {
            List<WebSymbol> web = lookup.webSymbols(asked);
            // test code answers only for a name main code does not have, parameters aside
            if (!web.isEmpty()
                    || lookup.inMain(asked)
                    || !find(asked, lookup::findTestTypes, methods, types, members)) {
                return new Named(List.of(), List.of(), List.of(), web);
            }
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
        // the web code can have the same name; a generated copy of the Java type says nothing new
        List<WebSymbol> web =
                lookup.webSymbols(asked).stream()
                        .filter(d -> !lookup.index.symbols().generated(d))
                        .toList();
        return new Named(methods, types, members, web);
    }

    /** The reply for a name only web code has. */
    private String webReply(String asked, List<WebSymbol> web, int[] budget, boolean alone) {
        StringBuilder out = new StringBuilder();
        boolean code = false;
        for (WebSymbol d : web) {
            boolean shown = appendWeb(out, d, budget);
            if (web.size() == 1) {
                code = shown;
            }
        }
        if (alone && code) {
            appendWebTests(out, asked, web);
        }
        return out.toString();
    }

    /** Fills the lists with what the name stands for on the types given; false when nothing. */
    private boolean find(
            String asked,
            Function<String, List<FType>> typesNamed,
            List<FMethod> methods,
            List<FType> types,
            List<Lookup.Member> members) {
        methods.addAll(distinctMethods(lookup.findMethods(asked, typesNamed)));
        if (methods.isEmpty()) {
            types.addAll(distinctTypes(typesNamed.apply(asked)));
        }
        if (methods.isEmpty() && types.isEmpty()) {
            members.addAll(lookup.findMembers(asked, typesNamed));
        }
        return !methods.isEmpty() || !types.isEmpty() || !members.isEmpty();
    }

    /** A row, tagged when it stands in test code. */
    private static Reply.Row row(FFile file, int line, String subject) {
        return file.test
                ? Lookup.row(file.path, line, subject, "test")
                : Lookup.row(file.path, line, subject);
    }

    /** A web declaration as code; false when a class or type is listed by its members. */
    private boolean appendWeb(StringBuilder out, WebSymbol d, int[] budget) {
        List<WebSpan> spans = lookup.index.symbols().spans(d);
        if (webType(d)) {
            if (spans.size() == 1 && isShort(spans.get(0).first(), spans.get(0).last(), budget)) {
                appendSpan(out, d, spans.get(0), budget);
                return true;
            }
            Reply.rows(out, webRows(d));
            if (spans.size() == 1) {
                appendCodeCall(out, d.file(), spans.get(0).first(), spans.get(0).last());
            }
            return false;
        }
        spans.forEach(s -> appendSpan(out, d, s, budget));
        return true;
    }

    void appendSpan(StringBuilder out, WebSymbol d, WebSpan s, int[] budget) {
        String header =
                s.file()
                        + ":"
                        + s.first()
                        + "-"
                        + s.last()
                        + "  "
                        + d.name()
                        + Lookup.tags(lookup.index.symbols().test(d) ? "test" : "");
        appendCode(out, header, s.file(), s.first(), s.last(), budget);
    }

    /** The header and the numbered lines, or that they no longer fit the reply. */
    void appendCode(
            StringBuilder out, String header, String path, int first, int last, int[] budget) {
        int count = last - first + 1;
        if (count > budget[0]) {
            out.append(header).append("  [not shown: ").append(count).append(" lines]\n");
            return;
        }
        budget[0] -= count;
        out.append(header).append('\n');
        appendCodeLines(out, path, first, last);
    }

    static boolean isShort(int first, int last, int[] budget) {
        return last - first < Math.min(SHORT, budget[0]);
    }

    /** One type gives its code or outline; several are only named. */
    private boolean appendTypes(StringBuilder out, String asked, List<FType> types, int[] budget) {
        if (types.size() > 1) {
            appendNamesakes(out, asked, types);
            return false;
        }
        for (FType t : types) {
            if (appendTypeCode(out, t, budget)) {
                return true;
            }
            Reply.rows(out, typeRows(t, true));
            if (!t.synthetic && t.firstLine > 0) {
                int first = codeStart(t.file.path, t.firstLine, t.lastLine);
                appendCodeCall(out, Lookup.rel(t.file.path), first, t.lastLine);
            }
        }
        return false;
    }

    /** Ends an outline with the call that gives the code of what it outlines. */
    static void appendCodeCall(StringBuilder out, String path, int first, int last) {
        int count = last - first + 1;
        if (count > CODE_LINES) {
            out.append(count).append(" lines, the first ").append(CODE_LINES).append(": ");
        } else {
            out.append("all code: ");
        }
        appendCall(out, path, first, Math.min(last, first + CODE_LINES - 1));
    }

    static void appendCall(StringBuilder out, String path, int first, int last) {
        out.append("source ").append(path).append(':').append(first);
        out.append('-').append(last).append('\n');
    }

    /** Appends the tests of the one method or type whose code the reply shows. */
    private void appendTests(
            StringBuilder out, String asked, List<FMethod> methods, List<FType> types) {
        boolean method = types.isEmpty() && oneMethod(methods);
        boolean type = methods.isEmpty() && types.size() == 1 && !types.get(0).file.test;
        if (method || type) {
            Tests.Target target =
                    new Tests.Target(
                            List.of(),
                            methods,
                            types,
                            List.of(),
                            lookup.inheritingOwners(asked),
                            List.of(),
                            false,
                            List.of());
            new Tests(lookup).count(out, target, asked);
        }
    }

    /** Whether the methods are the overloads of one, written in main code and short enough. */
    private static boolean oneMethod(List<FMethod> methods) {
        if (methods.isEmpty()) {
            return false;
        }
        FMethod first = methods.get(0);
        return !first.owner.file.test
                && methods.stream()
                        .allMatch(m -> m.owner == first.owner && m.name.equals(first.name))
                && methods.stream().anyMatch(Source::written);
    }

    private static boolean written(FMethod m) {
        return m.written() && m.firstLine > 0 && m.lastLine - m.firstLine < CODE_LINES;
    }

    /** The tests of one web declaration shown as code. */
    private void appendWebTests(StringBuilder out, String asked, List<WebSymbol> web) {
        if (web.size() == 1 && !lookup.index.symbols().test(web.get(0))) {
            Tests.Target target =
                    new Tests.Target(
                            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), false,
                            web);
            new Tests(lookup).count(out, target, asked);
        }
    }

    String typeHeader(FType t, int first) {
        return Lookup.rel(t.file.path)
                + ":"
                + first
                + "-"
                + t.lastLine
                + "  "
                + t.display()
                + tag(t.file);
    }

    /** The types that share a name, one row each, so that one can be asked for. */
    static void appendNamesakes(StringBuilder out, String asked, List<FType> types) {
        boolean distinct = types.stream().map(t -> t.fqn).distinct().count() == types.size();
        out.append(types.size())
                .append(" types are named ")
                .append(asked)
                .append(
                        distinct
                                ? "; ask for one by its full name:"
                                : "; ask for one by file:line:")
                .append('\n');
        Reply.rows(
                out,
                types.stream()
                        .map(t ->
                                row(t.file, t.line, t.fqn + " (" + size(t) + ")")
                                        .until(lastLine(t)))
                        .toList());
    }

    private static int lastLine(FType t) {
        return t.synthetic ? t.line : t.lastLine;
    }

    /** How many members the outline of a type lists. */
    private static String size(FType t) {
        int count = t.memberCount();
        return count == 1 ? "1 member" : count + " members";
    }

    /** A short type gives its code; false when the outline has to answer. */
    boolean appendTypeCode(StringBuilder out, FType t, int[] budget) {
        if (t.synthetic || t.firstLine <= 0 || t.lastLine < t.firstLine) {
            return false;
        }
        int first = codeStart(t.file.path, t.firstLine, t.lastLine);
        if (!isShort(first, t.lastLine, budget)) {
            return false;
        }
        appendCode(out, typeHeader(t, first), t.file.path, first, t.lastLine, budget);
        return true;
    }

    /** Whether a web declaration is listed by its members: a class, or a type with members. */
    boolean webType(WebSymbol d) {
        // an interface and a type alias share a kind; only the interface has members
        return "class".equals(d.kind()) || "type".equals(d.kind()) && !webMembers(d).isEmpty();
    }

    private List<WebSymbol> webMembers(WebSymbol d) {
        return lookup.index.symbols().declared().stream()
                .filter(m -> m.file().equals(d.file()) && m.name().startsWith(d.name() + "."))
                .toList();
    }

    /** A web declaration's row, and for a class or interface one row per member. */
    List<Reply.Row> webRows(WebSymbol d) {
        Symbols symbols = lookup.index.symbols();
        List<WebSymbol> members = webMembers(d);
        List<Reply.Row> rows = new ArrayList<>();
        rows.add(Lookup.row(d.file(), d.line(), heading(d)).until(end(d)));
        Map<String, Signature> signatures = members.isEmpty() ? Map.of() : symbols.signatures(d);
        for (WebSymbol m : members) {
            String name = m.name().substring(d.name().length() + 1);
            Signature s = signatures.get(m.line() + ":" + name);
            rows.add(Lookup.row(m.file(), m.line(), s == null ? name : text(s)).until(end(m)));
        }
        return rows;
    }

    /** The last line of a web declaration; its own line when that is not known. */
    int end(WebSymbol d) {
        return lookup.index.symbols().spans(d).stream()
                .filter(s -> s.file().equals(d.file()))
                .filter(s -> s.first() <= d.line() && d.line() <= s.last())
                .mapToInt(WebSpan::last)
                .min()
                .orElseGet(d::line);
    }

    private String heading(WebSymbol d) {
        Symbols symbols = lookup.index.symbols();
        if ("class".equals(d.kind())) {
            String angular = symbols.angular(d);
            return angular.isEmpty() ? d.name() : d.name() + "  " + beside(d.file(), angular);
        }
        Signature s = symbols.signature(d);
        return s == null ? d.name() : text(s);
    }

    private static String beside(String file, String angular) {
        String folder = file.substring(0, file.lastIndexOf('/') + 1);
        if (folder.isEmpty()) {
            return angular;
        }
        // regex: the folder before a file name that stands right in it
        return angular.replaceAll(
                "(?<=: |, )" + Pattern.quote(folder) + "(?=[^/, ]+(?:,|  |$))", "");
    }

    private static String text(Signature s) {
        return Outline.line(s.text(), Outline.sentence(s.comment()));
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

    static List<FType> distinctTypes(List<FType> types) {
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
    void appendMethod(StringBuilder out, FMethod m, int[] budget) {
        if (m.implicit) {
            Reply.rows(out, List.of(row(m.owner.file, m.line, m.display())));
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
            Reply.rows(out, List.of(row(m.owner.file, m.line, m.display())));
            return;
        }
        int first = codeStart(m.owner.file.path, m.firstLine, m.lastLine);
        boolean fits = m.lastLine - first < budget[0];
        appendCode(out, methodHeader(m, first), m.owner.file.path, first, m.lastLine, budget);
        if (!fits) {
            return;
        }
        appendUses(out, m);
        if (m.owner.isInterface) {
            appendImplementations(out, m);
        }
    }

    private static String methodHeader(FMethod m, int first) {
        return Lookup.rel(m.owner.file.path)
                + ":"
                + first
                + "-"
                + m.lastLine
                + "  "
                + m.display()
                + tag(m.owner.file);
    }

    private static String tag(FFile file) {
        return file.test ? "  [test]" : "";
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
                    rows.add(row(m.owner.file, f.line(), subject));
                });
        Reply.section(out, "uses", rows, 1);
    }

    private boolean referenced(FMethod m, FMember f) {
        List<MemberUse> uses =
                m.owner.file.test
                        ? lookup.index.testMemberUses(f.name())
                        : lookup.index.memberUses(f.name());
        for (MemberUse u : uses) {
            if (u.ctx().method == m && lookup.typing.memberOwners(u).contains(m.owner)) {
                return true;
            }
        }
        return false;
    }

    /** An interface method's implementations, one row each. */
    private void appendImplementations(StringBuilder out, FMethod target) {
        Reply.rows(
                out,
                lookup.typing.implementations(List.of(target)).stream()
                        .map(m -> Lookup.row(m.owner.file.path, m.line, m.display()))
                        .toList());
    }

    /**
     * A type: its declaration row, then one row per field and method with its signature, with lines
     * and no bodies.
     */
    List<Reply.Row> typeRows(FType t, boolean first) {
        record MemberRow(int line, int last, String name, String subject) {}
        List<String> lines = readLines(t.file.path);
        List<MemberRow> rows = new ArrayList<>();
        for (FMember f : t.members) {
            rows.add(
                    new MemberRow(
                            f.line(),
                            f.lastLine(),
                            f.name(),
                            Outline.line(Outline.field(t, f), Outline.doc(lines, f.firstLine()))));
        }
        // nobody wrote a record accessor: the component's row says it
        for (FMethod m : t.methods.stream().filter(m -> !m.recordAccessor).toList()) {
            String doc = m.implicit ? "" : Outline.doc(lines, m.firstLine);
            rows.add(
                    new MemberRow(
                            m.line, m.lastLine, m.display(), Outline.line(Outline.method(m), doc)));
        }
        for (FType n : t.file.types) {
            if (n.outer == t && !n.local) {
                rows.add(
                        new MemberRow(
                                n.line, n.synthetic ? n.line : n.lastLine, n.simple, nested(n)));
            }
        }
        rows.sort(Comparator.comparingInt(MemberRow::line).thenComparing(MemberRow::name));
        List<Reply.Row> printed = new ArrayList<>();
        // one tag says it for the whole outline
        Reply.Row declared =
                first
                        ? row(t.file, t.line, t.display())
                        : Lookup.row(t.file.path, t.line, t.display());
        printed.add(declared.until(lastLine(t)));
        rows.forEach(
                r -> printed.add(Lookup.row(t.file.path, r.line(), r.subject()).until(r.last())));
        return printed;
    }

    /** A nested type's row: its kind, name and how many members its own outline lists. */
    private static String nested(FType t) {
        String size = size(t);
        String kind = "class";
        if (t.isAnnotation) {
            kind = "@interface";
        } else if (t.isInterface) {
            kind = "interface";
        } else if (t.isEnum) {
            kind = "enum";
        } else if (t.isRecord) {
            kind = "record";
        }
        String members = "0 members".equals(size) ? "" : " (" + size + ")";
        return kind + " " + t.simple + members;
    }

    /** A field: its declaration lines. */
    void appendMember(StringBuilder out, Lookup.Member m, int[] budget) {
        FType owner = m.owner();
        FMember f = m.member();
        int first = f.firstLine() > 0 ? f.firstLine() : f.line();
        int last = f.lastLine() >= first ? f.lastLine() : f.line();
        first = codeStart(owner.file.path, first, last);
        String header =
                Lookup.rel(owner.file.path)
                        + ":"
                        + first
                        + "-"
                        + last
                        + "  "
                        + owner.display()
                        + "."
                        + f.name()
                        + tag(owner.file);
        appendCode(out, header, owner.file.path, first, last, budget);
    }

    /** The first line without the line comments a blank line sets apart: a section banner. */
    int codeStart(String path, int first, int last) {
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
                out.append(' ').append(SourceFiles.shownLine(text));
            }
            out.append('\n');
        }
    }

    private static String capped(String text) {
        if (text.length() <= REPLY_CHARS) {
            return text;
        }
        String note = "  [reply cut]\n";
        int limit = REPLY_CHARS - note.length();
        int end = text.lastIndexOf('\n', limit);
        int keep = end >= 0 ? Math.min(end + 1, limit) : limit;
        return text.substring(0, keep) + note;
    }

    List<String> readLines(String path) {
        return SourceFiles.read(lookup, path).lines();
    }
}
