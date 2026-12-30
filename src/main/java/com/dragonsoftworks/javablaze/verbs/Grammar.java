package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The call grammar: {@code <tool> <target> [depth N] [page N]}, and the dispatch of a call to its
 * verb.
 */
public final class Grammar {

    /** How many targets one call answers. */
    static final int TARGETS = 20;

    private static final String PAGE = " page ";
    private static final String UNUSED = "unused";
    private static final String DEPTH = " depth ";
    private static final Set<String> HTTP_VERBS =
            Set.of("ANY", "GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    // regex: a depth or page word after a name; a comma starts the next name instead
    private static final Pattern LEFT_IN_TARGET =
            Pattern.compile("[^,\\s]\\s+(depth|page)(?=\\s|,|$)");

    // regex: the parameters of one method, an annotation's arguments inside them included
    private static final Pattern PARAMETERS = Pattern.compile("\\((?:[^()]|\\([^()]*\\))*\\)");

    /** One call: the tool, its target (empty for none), the depth (0 for the default), the page. */
    public record Call(Tool tool, String target, int depth, int page) {

        public Call {
            target = target.strip();
            page = Math.max(1, page);
            depth = Math.max(0, depth);
        }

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

        /**
         * What is wrong when a depth or page stayed in the parsed target: it could not be read, and
         * no name holds a space followed by either word.
         */
        private Optional<String> misread() {
            // a parameter may be named depth or page
            Matcher left = LEFT_IN_TARGET.matcher(PARAMETERS.matcher(target).replaceAll("()"));
            if (!left.find()) {
                return Optional.empty();
            }
            String key = left.group(1);
            if (!("page".equals(key) ? tool.takesPage() : tool.takesDepth())) {
                return Optional.of(tool.word() + " takes no `" + key + "`.");
            }
            return Optional.of(
                    "`"
                            + key
                            + "` takes a whole number from 1: "
                            + tool.word()
                            + (tool.required()
                                    ? " <" + tool.argument() + ">"
                                    : " [" + tool.argument() + "]")
                            + (tool.takesDepth() ? " [depth N]" : "")
                            + (tool.takesPage() ? " [page N]" : ""));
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
    private final TestsOf tests;
    private final Unused unused;
    private final WrittenTarget writtenTarget;

    public Grammar(SourceIndex index) {
        Lookup lookup = new Lookup(index);
        this.usedBy = new UsedBy(lookup);
        this.calls = new Calls(lookup);
        this.search = new Search(lookup);
        this.source = new Source(lookup);
        this.tests = new TestsOf(lookup, usedBy, new SourceFiles(source, lookup));
        this.writtenTarget = new WrittenTarget(source, lookup);
        this.unused = new Unused(lookup);
        this.entries = new EntryPoints(lookup);
    }

    /** The reply to a question of ask alone; failed when the text only says what is wrong. */
    public record AskReply(String text, boolean failed) {}

    /** The answer to an {@code unused} question; empty for any other. */
    public Optional<AskReply> askOnly(String question) {
        String q = question.strip();
        return Rest.of(q, UNUSED).map(r -> new AskReply(unused.of(r.text(), r.page()), false));
    }

    /** What follows the word of a question, and the page it asks for. */
    private record Rest(String text, int page) {

        /** Empty when the question starts with another word. */
        static Optional<Rest> of(String question, String word) {
            if (!question.equals(word) && !question.startsWith(word + " ")) {
                return Optional.empty();
            }
            int at = question.lastIndexOf(PAGE);
            // regex: a page number
            boolean paged =
                    at > 0 && question.substring(at + PAGE.length()).matches("[1-9]\\d{0,5}");
            int page = paged ? Integer.parseInt(question.substring(at + PAGE.length())) : 1;
            int end = paged ? at : question.length();
            return Optional.of(new Rest(question.substring(word.length(), end).strip(), page));
        }
    }

    /** The reply to a question written as a call. */
    public String answer(String question) {
        return askOnly(question)
                .map(AskReply::text)
                .or(() -> Call.parse(question).map(c -> c.misread().orElseGet(() -> answer(c))))
                .orElse("Unknown question: " + question.strip());
    }

    public String answer(Call call) {
        String target = call.target();
        int[] budget = call.tool() == Tool.SOURCE ? new int[] {Source.CODE_LINES} : null;
        if (call.tool() == Tool.USED_BY
                || call.tool() == Tool.CALLS
                || call.tool() == Tool.SEARCH
                || call.tool() == Tool.TESTS
                || call.tool() == Tool.SOURCE) {
            List<String> names = splitTargets(target);
            if (call.tool() == Tool.TESTS) {
                return answerTests(call, names);
            }
            if (names.size() > 1) {
                return answerAll(call, names, budget);
            }
            target = names.get(0);
        }
        if (call.tool() == Tool.SOURCE) {
            WrittenTarget.Read read = writtenTarget.read(target);
            return read.problem() != null ? read.problem() : source.alone(read.target(), budget);
        }
        return answerOne(call, target, budget);
    }

    private String answerOne(Call call, String written, int[] budget) {
        WrittenTarget.Read read =
                switch (call.tool()) {
                    case USED_BY, CALLS, SOURCE -> writtenTarget.read(written);
                    case SEARCH, TESTS, ENTRY_POINTS -> new WrittenTarget.Read(written, null);
                };
        if (read.problem() != null) {
            return read.problem();
        }
        String target = read.target();
        return switch (call.tool()) {
            case USED_BY -> usedBy.of(target, call.depth(), call.page());
            case CALLS -> calls.of(target, call.depth(), call.page());
            case SEARCH -> search.of(target, call.page());
            case TESTS -> tests.of(List.of(target), call.page());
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

    /** One answer for all the names: a test that reaches two of them is run once. */
    private String answerTests(Call call, List<String> asked) {
        StringBuilder out = new StringBuilder();
        List<String> targets = new ArrayList<>();
        for (String name : first(out, asked)) {
            WrittenTarget.Read read = writtenTarget.read(name);
            if (read.problem() == null) {
                targets.add(read.target());
            } else {
                out.append(read.problem());
            }
        }
        return out.append(tests.of(targets, call.page())).toString();
    }

    /** The names one call answers, each once; says which are left out. */
    private static List<String> first(StringBuilder out, List<String> asked) {
        List<String> names = new ArrayList<>(new LinkedHashSet<>(asked));
        if (names.size() > TARGETS) {
            out.append("At most ")
                    .append(TARGETS)
                    .append(" targets; left out: ")
                    .append(String.join(", ", names.subList(TARGETS, names.size())))
                    .append('\n');
            names = names.subList(0, TARGETS);
        }
        return names;
    }

    private String answerAll(Call call, List<String> asked, int[] budget) {
        StringBuilder out = new StringBuilder();
        List<String> names = first(out, asked);
        for (String name : names) {
            String reply = answerOne(call, name, budget);
            // an answer in sections names each itself
            if (!reply.startsWith("== ")) {
                out.append("== ").append(name).append('\n');
            }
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
