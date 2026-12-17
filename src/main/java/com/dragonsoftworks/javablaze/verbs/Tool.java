package com.dragonsoftworks.javablaze.verbs;

import java.util.Arrays;
import java.util.Optional;

/** The tools: each one's word in a call, its description and whether it takes an argument. */
public enum Tool {
    SEARCH(
            "search",
            false,
            "When you do not know the exact name: types, members and uses whose name matches the"
                    + " pattern; `*` any run, `?` one character, case-blind. Example:"
                    + " `search(\"Order*Service\")`."),
    NODE(
            "node",
            false,
            "Start here, before reading or changing a Java class, method or endpoint. Gives its"
                    + " source lines, the number of callers, its supertypes and members, and its"
                    + " config binding. Example: `node(\"Order.place()\")`."),
    CALLERS(
            "callers",
            false,
            "The call sites that name a method, found by name and typed receiver; a route's"
                    + " handler and a config key's accessors too. Example:"
                    + " `callers(\"Order.place()\")`."),
    CALLEES(
            "callees",
            false,
            "The calls a method makes, three levels deep, and the implementations of an"
                    + " interface method. Example: `callees(\"Order.place()\")`."),
    IMPACT(
            "impact",
            false,
            "Before a change: the methods, routes, listeners and tests that reach a thing, level"
                    + " by level. Example: `impact(\"Order.total\")`."),
    ENTRY_POINTS(
            "entry_points",
            true,
            "Where this application starts: its routes, and its listeners and scheduled methods."
                    + " Example: `entry_points()`."),
    OVERVIEW(
            "overview",
            true,
            "The whole application in counts: files, types, methods, packages, routes and"
                    + " background entries. Example: `overview()`."),
    HELP("help", true, "The call grammar and every tool's usage. Example: `help()`.");

    /** The server instructions: how the answers are read and how to ask. */
    public static final String INSTRUCTIONS =
            "Answers about this Java codebase, read from its source by name: who calls what, what"
                    + " a change reaches, where the application starts. Names are matched by"
                    + " their text and the receiver types the source states, so a reply can list"
                    + " ambiguous rows; each reply starts with `Read as:` to show how the call"
                    + " was understood. Start with `node` on the class or method you are about to"
                    + " read or change. Name a thing by its name (`Order`, `Order.total`,"
                    + " `Order.place()`, `GET /orders/{id}`). Use grep for string literals and"
                    + " non-Java files.";

    private final String word;
    private final boolean noArgument;
    private final String description;

    Tool(String word, boolean noArgument, String description) {
        this.word = word;
        this.noArgument = noArgument;
        this.description = description;
    }

    public String word() {
        return word;
    }

    /** Whether the tool takes no target. */
    public boolean noArgument() {
        return noArgument;
    }

    public String description() {
        return description;
    }

    /** The name of the argument: a pattern for search, a target for the others. */
    public String argument() {
        return this == SEARCH ? "pattern" : "target";
    }

    /** Whether the tool pages its rows; node and the no-argument tools do not need a page. */
    public boolean takesPage() {
        return this != NODE;
    }

    public static Optional<Tool> named(String word) {
        return Arrays.stream(values()).filter(t -> t.word.equals(word)).findFirst();
    }
}
