package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import java.util.Optional;
import java.util.Set;

/** The call grammar: {@code <tool> <target> [depth N] [page N]}, and the dispatch of a call to its verb. */
public final class Grammar {

    private static final String PAGE = " page ";
    private static final String DEPTH = " depth ";
    private static final Set<String> HTTP_VERBS =
            Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS");

    /** One call: the tool, its target (empty for none), the depth (0 for the default), the page. */
    public record Call(Tool tool, String target, int depth, int page) {

        /** The call the text writes; empty when it names no tool or has the wrong argument. */
        public static Optional<Call> parse(String text) {
            String q = text.strip();
            int page = 1;
            int at = q.lastIndexOf(PAGE);
            if (at > 0 && isNumber(q.substring(at + PAGE.length()))) {
                page = Integer.parseInt(q.substring(at + PAGE.length()));
                q = q.substring(0, at).strip();
            }
            int space = q.indexOf(' ');
            String word = space < 0 ? q : q.substring(0, space);
            String target = space < 0 ? "" : q.substring(space + 1).strip();
            Optional<Tool> tool = Tool.named(word);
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
    private final EntryPoints entries;

    public Grammar(SourceIndex index) {
        Lookup lookup = new Lookup(index);
        this.usedBy = new UsedBy(lookup);
        this.calls = new Calls(lookup);
        this.search = new Search(lookup);
        this.entries = new EntryPoints(lookup);
    }

    /** The reply to a question written as a call. */
    public String answer(String question) {
        return Call.parse(question)
                .map(this::answer)
                .orElse("Unknown question: " + question.strip());
    }

    public String answer(Call call) {
        String target = call.target();
        return switch (call.tool()) {
            case USED_BY -> usedBy.of(target, call.depth(), call.page());
            case CALLS -> calls.of(target, call.depth(), call.page());
            case SEARCH -> search.of(target, call.page());
            case ENTRY_POINTS -> entries.of(target, call.page());
        };
    }

    /** A route target is an HTTP verb and a path: {@code GET /orders/{id}}. */
    static boolean isRoute(String target) {
        int space = target.indexOf(' ');
        return space > 0
                && HTTP_VERBS.contains(target.substring(0, space))
                && target.substring(space + 1).strip().startsWith("/");
    }
}
