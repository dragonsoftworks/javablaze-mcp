package com.dragonsoftworks.javablaze.verbs;

import java.util.Arrays;
import java.util.List;

/** The grammar and every tool's usage, built from {@link Tool}. */
final class Help {

    private Help() {}

    static String text() {
        List<String> lines = Arrays.stream(Tool.values()).map(Help::usage).sorted().toList();
        return "help — "
                + lines.size()
                + " tools\n"
                + "grammar: <tool> <target> [page N]; no-argument tools take none\n"
                + String.join("\n", lines);
    }

    private static String usage(Tool t) {
        String argument = t.noArgument() ? "" : " <" + t.argument() + ">";
        String page = t.takesPage() ? " [page N]" : "";
        return "  " + t.word() + argument + page;
    }
}
