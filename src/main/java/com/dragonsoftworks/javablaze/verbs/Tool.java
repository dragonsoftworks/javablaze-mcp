package com.dragonsoftworks.javablaze.verbs;

import java.util.Arrays;
import java.util.Optional;

/** The tools: each one's word in a call, its argument, its description. */
public enum Tool {
    SEARCH(
            "search",
            "pattern",
            true,
            false,
            "Find a Java type, member, route or config key when you do not know "
                    + "its exact name. `*` any run, `?` one character, case-blind. Each "
                    + "row is `file:line`: read those lines. Examples: "
                    + "`search(\"Order*Service\")`, `search(\"POST /orders\")`."),
    USED_BY(
            "used_by",
            "target",
            true,
            true,
            "Before you change something: who uses it. Takes a method, type, "
                    + "route or config key. Each row is the method that uses it, with its "
                    + "line; tests that reach it are tagged `[test]`. `depth N` (1 to 5) "
                    + "follows the users of the users up to routes and listeners: the "
                    + "impact of the change. Examples: `used_by(\"Order.total\")`, "
                    + "`used_by(\"Order.total\", depth 3)`."),
    CALLS(
            "calls",
            "target",
            true,
            true,
            "How something works: what a method or route calls, three levels "
                    + "deep, down to the repository. A route starts at its handler; an "
                    + "interface method lists its implementations. `depth N` (1 to 3). "
                    + "Examples: `calls(\"Order.place()\")`, `calls(\"POST /orders\")`."),
    ENTRY_POINTS(
            "entry_points",
            "filter",
            false,
            false,
            "Where the application starts: routes, listeners, scheduled jobs. "
                    + "Start here in an unfamiliar repo. An optional word filters the "
                    + "rows; a group name (`routes`, `listeners`, `scheduled`, `ui routes`) "
                    + "shows that whole group. Example: `entry_points()`.");

    /** The server instructions: how the answers are read and how to ask. */
    public static final String INSTRUCTIONS =
            "Facts about this Java codebase, read from its source without a "
                    + "build. Name a thing by its name (`Order`, `Order.total`, "
                    + "`Order.place()`, `GET /orders/{id}`). Rows are `file:line`: read "
                    + "only those lines. A row with no tag is a typed match. A missing "
                    + "row means not found by name, not proof there is none; use grep for "
                    + "string literals and non-Java files.";

    private final String word;
    private final String argument;
    private final boolean required;
    private final boolean takesDepth;
    private final String description;

    Tool(
            String word,
            String argument,
            boolean required,
            boolean takesDepth,
            String description) {
        this.word = word;
        this.argument = argument;
        this.required = required;
        this.takesDepth = takesDepth;
        this.description = description;
    }

    public String word() {
        return word;
    }

    /** The name of the argument: a pattern, a target or a filter. */
    public String argument() {
        return argument;
    }

    /** Whether a call must give the argument. */
    public boolean required() {
        return required;
    }

    /** Whether the tool walks levels and so takes a depth. */
    public boolean takesDepth() {
        return takesDepth;
    }

    public String description() {
        return description;
    }

    public static Optional<Tool> named(String word) {
        return Arrays.stream(values()).filter(t -> t.word.equals(word)).findFirst();
    }
}
