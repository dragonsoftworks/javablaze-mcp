package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import java.util.Optional;
import java.util.Set;

/** The call grammar: {@code <tool> <target> [page N]}, and the dispatch of a call to its verb. */
public final class Grammar {

    private static final String PAGE = " page ";
    private static final Set<String> HTTP_VERBS =
            Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    /** One call: the tool, its target or pattern (empty for no-argument tools) and the page. */
    public record Call(Tool tool, String target, int page) {

        /** The call the text writes; empty when it names no tool or has the wrong argument. */
        public static Optional<Call> parse(String text) {
            String q = text.strip();
            int page = 1;
            int at = q.lastIndexOf(PAGE);
            if (at > 0 && isPage(q.substring(at + PAGE.length()))) {
                page = Integer.parseInt(q.substring(at + PAGE.length()));
                q = q.substring(0, at).strip();
            }
            int space = q.indexOf(' ');
            String word = space < 0 ? q : q.substring(0, space);
            String target = space < 0 ? "" : q.substring(space + 1).strip();
            int pageNumber = page;
            return Tool.named(word)
                    .filter(t -> target.isEmpty() == t.noArgument() || t == Tool.ENTRY_POINTS)
                    .map(t -> new Call(t, target, pageNumber));
        }

        private static boolean isPage(String s) {
            return !s.isEmpty()
                    && s.length() < 10
                    && s.chars().allMatch(Character::isDigit)
                    && Integer.parseInt(s) >= 1;
        }

        /** The call as written: the page only when it is not the first. */
        public String text() {
            String head = target.isEmpty() ? tool.word() : tool.word() + " " + target;
            return page == 1 ? head : head + PAGE + page;
        }
    }

    private final Callers callers;
    private final Callees callees;
    private final Node node;
    private final Impact impact;
    private final Search search;
    private final EntryPoints entries;
    private final Overview overview;

    public Grammar(SourceIndex index) {
        Lookup lookup = new Lookup(index);
        this.callers = new Callers(lookup);
        this.callees = new Callees(lookup);
        this.node = new Node(lookup);
        this.impact = new Impact(lookup);
        this.search = new Search(lookup);
        this.entries = new EntryPoints(lookup);
        this.overview = new Overview(lookup, entries);
    }

    /** The reply to a question written as a call. */
    public String answer(String question) {
        return Call.parse(question)
                .map(this::answer)
                .orElse("Unknown question: " + question.strip());
    }

    public String answer(Call call) {
        String target = call.target();
        boolean route = isRoute(target);
        return switch (call.tool()) {
            case CALLERS ->
                    route
                            ? callers.route("callers", target, call.page())
                            : callers.of(target, call.page());
            case NODE -> route ? callers.route("node", target, call.page()) : node.of(target);
            case CALLEES -> callees.of(target);
            case IMPACT -> impact.of(target, call.page());
            case SEARCH -> search.of(target);
            case ENTRY_POINTS -> entries.of(target);
            case OVERVIEW -> overview.of();
            case HELP -> Help.text();
        };
    }

    /** A route target is an HTTP verb and a path: {@code GET /orders/{id}}. */
    private static boolean isRoute(String target) {
        int space = target.indexOf(' ');
        return space > 0
                && HTTP_VERBS.contains(target.substring(0, space))
                && target.substring(space + 1).strip().startsWith("/");
    }
}
