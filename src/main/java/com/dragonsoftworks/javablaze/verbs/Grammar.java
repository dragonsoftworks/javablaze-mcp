package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The call grammar: {@code <tool> <target> [depth N] [page N]}, and the dispatch of a call to its
 * verb.
 */
public final class Grammar {

    private static final String PAGE = " page ";
    private static final String BRIEF = "brief";
    private static final String UNUSED = "unused";
    private static final String DEPTH = " depth ";
    private static final Set<String> HTTP_VERBS =
            Set.of("ANY", "GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    /** One call: the tool, its target (empty for none), the depth (0 for the default), the page. */
    public record Call(Tool tool, String target, int depth, int page) {

        /** The call the text writes; empty when it names no tool or has the wrong argument. */
        public static Optional<Call> parse(String text) {
            String q = text.strip();
            int space = q.indexOf(' ');
            String word = space < 0 ? q : q.substring(0, space);
            Optional<Tool> tool = Tool.named(word);
            int page = 1;
            if (tool.filter(Tool::takesPage).isPresent()) {
                int at = q.lastIndexOf(PAGE);
                if (at > 0 && isNumber(q.substring(at + PAGE.length()))) {
                    page = Integer.parseInt(q.substring(at + PAGE.length()));
                    q = q.substring(0, at).strip();
                }
            }
            space = q.indexOf(' ');
            word = space < 0 ? q : q.substring(0, space);
            String target = space < 0 ? "" : q.substring(space + 1).strip();
            int depth = 0;
            int deep = target.lastIndexOf(DEPTH);
            if (tool.filter(Tool::takesDepth).isPresent()
                    && deep >= 0
                    && isNumber(target.substring(deep + DEPTH.length()))) {
                depth = Integer.parseInt(target.substring(deep + DEPTH.length()));
                target = target.substring(0, deep).strip();
            }
            String given = target;
            int pageNumber = page;
            int depthNumber = depth;
            return tool.filter(t -> !given.isEmpty() || !t.required())
                    .map(t -> new Call(t, given, depthNumber, pageNumber));
        }

        private static boolean isNumber(String s) {
            return !s.isEmpty()
                    && s.length() < 10
                    && s.chars().allMatch(Character::isDigit)
                    && Integer.parseInt(s) >= 1;
        }

        /** The call as written: the depth and page only when they are not the default. */
        public String text() {
            String head = target.isEmpty() ? tool.word() : tool.word() + " " + target;
            return head + (depth == 0 ? "" : DEPTH + depth) + (page == 1 ? "" : PAGE + page);
        }
    }

    private final UsedBy usedBy;
    private final Calls calls;
    private final Search search;
    private final Source source;
    private final EntryPoints entries;
    private final Brief brief;
    private final Unused unused;

    public Grammar(SourceIndex index) {
        Lookup lookup = new Lookup(index);
        this.usedBy = new UsedBy(lookup);
        this.calls = new Calls(lookup);
        this.search = new Search(lookup);
        this.source = new Source(lookup);
        this.brief = new Brief(lookup, source, usedBy);
        this.unused = new Unused(lookup);
        this.entries = new EntryPoints(lookup);
    }

    /** A brief; failed when a target could not be told apart and the text says why. */
    public record Briefed(String text, boolean failed) {}

    /** The brief the text asks for; empty when it is no {@code brief} question. */
    public Optional<Briefed> brief(String question) {
        String q = question.strip();
        if (!BRIEF.equals(q) && !q.startsWith(BRIEF + " ")) {
            return Optional.empty();
        }
        return Optional.of(brief.of(splitTargets(q.substring(BRIEF.length()).strip())));
    }

    /** The unused report the text asks for; empty when it is no {@code unused} question. */
    public Optional<Briefed> unused(String question) {
        String q = question.strip();
        if (!UNUSED.equals(q) && !q.startsWith(UNUSED + " ")) {
            return Optional.empty();
        }
        String rest = q.substring(UNUSED.length()).strip();
        int page = 1;
        if (rest.startsWith("page ")) {
            String number = rest.substring("page ".length()).strip();
            if (isNumber(number)) {
                page = Integer.parseInt(number);
                rest = "";
            }
        } else {
            int at = rest.lastIndexOf(PAGE);
            if (at >= 0 && isNumber(rest.substring(at + PAGE.length()).strip())) {
                page = Integer.parseInt(rest.substring(at + PAGE.length()).strip());
                rest = rest.substring(0, at).strip();
            }
        }
        return Optional.of(new Briefed(unused.of(rest, page), false));
    }

    private static boolean isNumber(String s) {
        return !s.isEmpty()
                && s.length() < 10
                && s.chars().allMatch(Character::isDigit)
                && Integer.parseInt(s) >= 1;
    }

    /** The reply to a question written as a call. */
    public String answer(String question) {
        return brief(question)
                .map(Briefed::text)
                .or(() -> unused(question).map(Briefed::text))
                .or(() -> Call.parse(question).map(this::answer))
                .orElse("Unknown question: " + question.strip());
    }

    public String answer(Call call) {
        String target = call.target();
        int[] budget = call.tool() == Tool.SOURCE ? new int[] {Source.CODE_LINES} : null;
        if (call.tool() == Tool.USED_BY
                || call.tool() == Tool.CALLS
                || call.tool() == Tool.SEARCH
                || call.tool() == Tool.SOURCE) {
            List<String> names = splitTargets(target);
            if (names.size() > 1) {
                return answerAll(call, names, budget);
            }
            target = names.get(0);
        }
        if (call.tool() == Tool.SOURCE) {
            return source.alone(target, budget);
        }
        return answerOne(call, target, budget);
    }

    private String answerOne(Call call, String target, int[] budget) {
        return switch (call.tool()) {
            case USED_BY -> usedBy.of(target, call.depth(), call.page());
            case CALLS -> calls.of(target, call.depth(), call.page());
            case SEARCH -> search.of(target, call.page());
            case SOURCE ->
                    source.of(target, budget == null ? new int[] {Source.CODE_LINES} : budget);
            case ENTRY_POINTS -> entries.of(target, call.page());
        };
    }

    /** The bracket depth after {@code c}; a closer with nothing open is ignored. */
    private static int nesting(int depth, char c, char open, char close) {
        if (c == open) {
            return depth + 1;
        }
        return c == close && depth > 0 ? depth - 1 : depth;
    }

    /** The names of a target list: commas outside (), &lt;&gt; and {} separate them. */
    static List<String> splitTargets(String target) {
        List<String> parts = split(target);
        if (parts.isEmpty()) {
            parts.add(target.strip());
        }
        return parts;
    }

    private static List<String> split(String target) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int parens = 0;
        int angles = 0;
        int braces = 0;
        for (int i = 0; i < target.length(); i++) {
            char c = target.charAt(i);
            if (c == ',' && parens == 0 && angles == 0 && braces == 0) {
                addTarget(parts, cur);
                cur.setLength(0);
                continue;
            }
            parens = nesting(parens, c, '(', ')');
            angles = nesting(angles, c, '<', '>');
            braces = nesting(braces, c, '{', '}');
            cur.append(c);
        }
        addTarget(parts, cur);
        return parts;
    }

    /** Adds a name; {@code Type.{a,b}} adds {@code Type.a} and {@code Type.b}. */
    private static void addTarget(List<String> parts, StringBuilder cur) {
        String name = cur.toString().strip();
        if (name.isEmpty()) {
            return;
        }
        int open = memberListStart(name);
        if (open > 0) {
            String prefix = name.substring(0, open);
            List<String> members = split(name.substring(open + 1, name.length() - 1));
            if (!members.isEmpty()) {
                members.forEach(member -> parts.add(prefix + member));
                return;
            }
        }
        parts.add(name);
    }

    /** Where the brace of {@code <prefix>.{<list>}} opens, or -1 for any other name. */
    private static int memberListStart(String name) {
        int open = name.indexOf('{');
        if (open < 2 || name.charAt(open - 1) != '.' || isRoute(name)) {
            return -1;
        }
        int depth = 0;
        for (int i = open; i < name.length(); i++) {
            depth = nesting(depth, name.charAt(i), '{', '}');
            if (depth == 0) {
                return i == name.length() - 1 ? open : -1;
            }
        }
        return -1;
    }

    private String answerAll(Call call, List<String> asked, int[] budget) {
        List<String> names = new ArrayList<>(new LinkedHashSet<>(asked));
        StringBuilder out = new StringBuilder();
        if (names.size() > 10) {
            out.append("At most 10 targets; answering the first 10 of ")
                    .append(names.size())
                    .append(".\n");
            names = names.subList(0, 10);
        }
        for (String name : names) {
            out.append("== ").append(name).append('\n');
            String reply = answerOne(call, name, budget);
            out.append(reply);
            if (!reply.endsWith("\n")) {
                out.append('\n');
            }
        }
        return out.toString();
    }

    /** A route target is an HTTP verb and a path: {@code GET /orders/{id}}. */
    static boolean isRoute(String target) {
        int space = target.indexOf(' ');
        return space > 0
                && HTTP_VERBS.contains(target.substring(0, space))
                && target.substring(space + 1).strip().startsWith("/");
    }
}
