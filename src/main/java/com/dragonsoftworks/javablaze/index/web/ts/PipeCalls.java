package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Writes the pipes of a template expression as calls: {@code a | date: b} is {@code $pipe_date(a ,
 * b)}.
 */
final class PipeCalls {

    /** Stands before the name of a pipe in the written text. */
    static final String PIPE = "$pipe_";

    /** One pair of brackets, or the whole expression. */
    private static final class Level {

        /** Whether it is an object, whose values follow a colon. */
        boolean object;

        /** Where what a pipe takes starts in the written text. */
        int start;

        /** Whether a call of a pipe is open, so that a colon separates its arguments. */
        boolean piped;

        /** Whether the next colon ends a key. */
        boolean key;

        /** The conditions inside an argument that wait for their colon. */
        int conditions;
    }

    private final String e;
    private final int line;
    private final List<Template.Pipe> pipes;
    private String out = "";
    private final Deque<Level> levels = new ArrayDeque<>();

    private PipeCalls(String e, int line, List<Template.Pipe> pipes) {
        this.e = Objects.requireNonNull(e);
        this.line = line;
        this.pipes = Objects.requireNonNull(pipes);
        open(false);
    }

    /** The expression with its pipes as calls, line for line; adds each pipe to the list. */
    static String written(String e, int line, List<Template.Pipe> pipes) {
        return e.indexOf('|') < 0 ? e : new PipeCalls(e, line, pipes).read();
    }

    private String read() {
        int i = 0;
        while (i < e.length()) {
            i = step(i);
        }
        end(levels.peek());
        return out;
    }

    /** Writes what starts at a place; gives the place after it. */
    private int step(int i) {
        char c = e.charAt(i);
        if (Template.isQuote(c)) {
            int close = e.indexOf(c, i + 1);
            return copy(i, close < 0 ? e.length() : close + 1);
        }
        if (e.startsWith("||", i) || e.startsWith("??", i) || e.startsWith("?.", i)) {
            return copy(i, i + 2);
        }
        if (c == '|') {
            return pipe(i + 1);
        }
        plain(c);
        return i + 1;
    }

    private int copy(int from, int to) {
        out += e.substring(from, to);
        return to;
    }

    private void plain(char c) {
        Level in = levels.peek();
        if (Template.nesting(c) > 0) {
            out += c;
            open(c == '{');
        } else if (Template.nesting(c) < 0) {
            end(in);
            out += c;
            if (levels.size() > 1) {
                levels.pop();
            }
        } else if (c == ',') {
            end(in);
            out += c;
            in.start = out.length();
            in.key = in.object;
        } else if (c == ':') {
            colon(in);
        } else {
            in.conditions += c == '?' ? 1 : 0;
            out += c;
        }
    }

    private void open(boolean object) {
        Level in = new Level();
        in.object = object;
        in.key = object;
        in.start = out.length();
        levels.push(in);
    }

    private void colon(Level in) {
        if (in.key) {
            out += ':';
            in.key = false;
            in.start = out.length();
        } else if (in.piped && in.conditions == 0) {
            out += ',';
        } else {
            in.conditions--;
            out += ':';
        }
    }

    /** Closes the call that is open in a pair of brackets. */
    private void end(Level in) {
        if (in.piped) {
            out += ')';
        }
        in.piped = false;
        in.conditions = 0;
    }

    /** Writes the pipe whose name starts after a bar; gives the place after the name. */
    private int pipe(int after) {
        Level in = levels.peek();
        end(in);
        int s = after;
        while (s < e.length() && Character.isWhitespace(e.charAt(s))) {
            s++;
        }
        copy(after, s);
        int i = s;
        while (i < e.length() && Character.isJavaIdentifierPart(e.charAt(i))) {
            i++;
        }
        String name = e.substring(s, i);
        pipes.add(new Template.Pipe(name, line + Template.newlines(e, s)));
        out = out.substring(0, in.start) + PIPE + name + "(" + out.substring(in.start);
        in.piped = true;
        return i;
    }
}
