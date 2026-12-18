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
            "Where is it: find a type, member, route or config key by name when you do "
                    + "not know the exact name. `*` any run, `?` one character, case-blind. "
                    + "Ask this before grep for where-is questions. `Type.*` lists the "
                    + "members of a type. Each row is `file:line`: read those lines. "
                    + "Examples: `search(\"Order*Service\")`, `search(\"Order.*\")`, "
                    + "`search(\"POST /orders\")`. Use grep or Read for source text and "
                    + "to copy a pattern."),
    USED_BY(
            "used_by",
            "target",
            true,
            true,
            "Who uses it. Ask this before grep, and before you change a DTO, entity, "
                    + "method or field. Takes a type, `Type.field`, `Type.CONSTANT`, method, "
                    + "route or config key. A type's users include the code that must "
                    + "carry a new field (mappers, export, import). A route such as "
                    + "`GET /api/x` lists the frontend code that calls it. Rows are the "
                    + "users with their first line; `x3` means 3 uses in that method; tests are "
                    + "tagged `[test]`. `depth N` (1 to 5) "
                    + "follows users of users up to routes and listeners. Examples: "
                    + "`used_by(\"Item\")`, `used_by(\"Item.title\")`, "
                    + "`used_by(\"GET /api/items\")`, `used_by(\"Item.title\", depth 3)`."),
    CALLS(
            "calls",
            "target",
            true,
            true,
            "What it reaches: what a method or route handler calls, down to the "
                    + "repository, three levels deep. A route starts at its handler; an "
                    + "interface method lists its implementations. `depth N` (1 to 3). "
                    + "Examples: `calls(\"Order.place()\")`, `calls(\"POST /orders\")`."),
    ENTRY_POINTS(
            "entry_points",
            "filter",
            false,
            false,
            "What runs on its own: routes, listeners, scheduled jobs, UI routes. "
                    + "Start here in an unfamiliar repo. An optional word filters the "
                    + "rows; a group name (`routes`, `listeners`, `scheduled`, `ui routes`) "
                    + "shows that whole group. Examples: `entry_points()`, "
                    + "`entry_points(\"scheduled\")`.");

    /** The server instructions: how the answers are read and how to ask. */
    public static final String INSTRUCTIONS =
            "Facts about this Java codebase, read from its source without a "
                    + "build. Name a thing by its name (`Order`, `Order.total`, "
                    + "`Order.place()`, `GET /orders/{id}`). Rows are `file:line`: read "
                    + "only those lines. A row with no tag is a typed match. A missing "
                    + "row means not found by name, not proof there is none; use grep for "
                    + "string literals, source text and non-Java files. Ask before grep for "
                    + "who-uses and where-is questions.";

    private final String word;
    private final String argument;
    private final boolean required;
    private final boolean takesDepth;
    private final String description;

    Tool(String word, String argument, boolean required, boolean takesDepth, String description) {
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
