package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.index.web.ts.TemplateOutline;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSpan;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The source of {@code file:line} and {@code file:line-line}. */
record SourceLines(Source source, Lookup lookup) {

    /** A file path, a colon and a line or a range of lines. */
    private static final Pattern TARGET =
            Pattern.compile("([^ (:]*(?:/|\\.\\w)[^ (:]*):(\\d{1,9})(?:-(\\d{1,9}))?");

    /** A declaration around the asked lines; print is false when the lines answer better. */
    private record Holder(int size, boolean type, Predicate<StringBuilder> print) {}

    /** The asked lines of one file. */
    private record Asked(String file, int first, int last) {}

    /** The reply; null when the text names no lines of a file. */
    String of(String asked, int[] budget) {
        // regex: tells a path with a line or a range of lines from a name
        Matcher target = TARGET.matcher(asked);
        if (!target.matches()) {
            return null;
        }
        String path = target.group(1);
        List<String> files = source.filesNamed(path);
        if (files.size() > 1) {
            return Source.several(path, files);
        }
        int first = Integer.parseInt(target.group(2));
        int last = target.group(3) == null ? first : Integer.parseInt(target.group(3));
        if (files.isEmpty() || first < 1 || last < first) {
            return "Not found: " + asked;
        }
        String file = files.get(0);
        int length = source.readLines(file).size();
        String end = file + " has " + length + " lines\n";
        if (first > length) {
            return end;
        }
        StringBuilder out = new StringBuilder();
        append(out, new Asked(file, first, Math.min(last, length)), budget);
        return last > length ? out.append(end).toString() : out.toString();
    }

    /** The smallest member or type that holds the lines; else the lines themselves. */
    private void append(StringBuilder out, Asked asked, int[] budget) {
        List<Holder> holders = new ArrayList<>();
        if (asked.file().endsWith(".java")) {
            addJava(holders, asked, budget);
        } else if (asked.file().endsWith(".html")) {
            addTemplate(holders, asked, budget);
        } else {
            addWeb(holders, asked, budget);
        }
        holders.sort(Comparator.comparingInt(Holder::size).thenComparing(Holder::type));
        if (!holders.isEmpty() && !tied(holders) && holders.get(0).print().test(out)) {
            return;
        }
        String header = asked.file() + ":" + asked.first() + "-" + asked.last();
        source.appendCode(out, header, asked.file(), asked.first(), asked.last(), budget);
    }

    /** Whether two declarations of one sort are equally small, so neither is the answer. */
    private static boolean tied(List<Holder> holders) {
        return holders.size() > 1
                && holders.get(0).size() == holders.get(1).size()
                && holders.get(0).type() == holders.get(1).type();
    }

    private void addJava(List<Holder> holders, Asked asked, int[] budget) {
        Stream.concat(
                        lookup.index.files().stream().flatMap(f -> f.types.stream()),
                        lookup.index.testTypes())
                .filter(t -> Lookup.rel(t.file.path).equals(asked.file()) && !t.synthetic)
                .distinct()
                .forEach(t -> addType(holders, asked, t, budget));
    }

    private void addType(List<Holder> holders, Asked asked, FType t, int[] budget) {
        if (!t.local && holds(asked, t.firstLine, t.lastLine)) {
            holders.add(
                    new Holder(
                            t.lastLine - t.firstLine,
                            true,
                            out -> source.appendTypeCode(out, t, budget)));
        }
        for (FMethod m : t.methods) {
            // a generated method stands where its field or type does
            boolean written = !m.implicit && !m.recordAccessor && m.lombokField == null;
            if (written && holds(asked, m.firstLine, m.lastLine)) {
                holders.add(
                        member(
                                m.lastLine - m.firstLine,
                                out -> source.appendMethod(out, m, budget)));
            }
        }
        for (FMember f : t.members) {
            if (holds(asked, f.firstLine(), f.lastLine())) {
                Lookup.Member found = new Lookup.Member(t, f);
                holders.add(
                        member(
                                f.lastLine() - f.firstLine(),
                                out -> source.appendMember(out, found, budget)));
            }
        }
    }

    private static Holder member(int size, Consumer<StringBuilder> print) {
        return new Holder(
                size,
                false,
                out -> {
                    print.accept(out);
                    return true;
                });
    }

    /** Whether a declaration on those lines holds the asked ones. */
    private boolean holds(Asked asked, int start, int end) {
        return start > 0
                && end >= asked.last()
                && source.codeStart(asked.file(), start, end) <= asked.first();
    }

    /** The smallest template landmark around the lines, when there is one. */
    private void addTemplate(List<Holder> holders, Asked asked, int[] budget) {
        Symbols symbols = lookup.index.symbols();
        if (symbols.templateOwners(asked.file()).isEmpty()) {
            return;
        }
        List<String> lines = source.readLines(asked.file());
        Map<String, TemplateOutline.Landmark> found = new LinkedHashMap<>();
        for (TemplateOutline.Landmark landmark :
                TemplateOutline.of(symbols, String.join("\n", lines))) {
            if (landmark.first() <= asked.first() && asked.last() <= landmark.last()) {
                found.putIfAbsent(landmark.first() + ":" + landmark.last(), landmark);
            }
        }
        for (TemplateOutline.Landmark landmark : found.values()) {
            holders.add(
                    new Holder(
                            landmark.last() - landmark.first(),
                            false,
                            out -> {
                                int count = landmark.last() - landmark.first() + 1;
                                if (count > budget[0]) {
                                    return false;
                                }
                                source.appendCode(
                                        out,
                                        asked.file()
                                                + ":"
                                                + landmark.first()
                                                + "-"
                                                + landmark.last()
                                                + "  "
                                                + landmark.label(),
                                        asked.file(),
                                        landmark.first(),
                                        landmark.last(),
                                        budget);
                                return true;
                            }));
        }
    }

    private void addWeb(List<Holder> holders, Asked asked, int[] budget) {
        Symbols symbols = lookup.index.symbols();
        for (WebSymbol d : symbols.declared()) {
            if (!d.file().equals(asked.file())) {
                continue;
            }
            boolean type =
                    "class".equals(d.kind())
                            || "type".equals(d.kind()) && !source.webMembers(d).isEmpty();
            for (WebSpan s : symbols.spans(d)) {
                if (s.file().equals(asked.file())
                        && s.first() <= asked.first()
                        && asked.last() <= s.last()) {
                    holders.add(
                            new Holder(
                                    s.last() - s.first(),
                                    type,
                                    out -> appendWeb(out, d, s, type, budget)));
                }
            }
        }
    }

    private boolean appendWeb(
            StringBuilder out, WebSymbol d, WebSpan s, boolean type, int[] budget) {
        if (type && !Source.isShort(s.first(), s.last(), budget)) {
            return false;
        }
        source.appendSpan(out, d, s, budget);
        return true;
    }
}
