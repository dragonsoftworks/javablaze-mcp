package com.dragonsoftworks.javablaze;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Test helper: a reply with every row on a line of its own, grouped under its file or not. */
public final class FlatRows {

    // regex: the line that names the file of the rows under it
    private static final Pattern FILE = Pattern.compile("^ {2}(\\S+)$");
    // regex: a row under a file line
    private static final Pattern UNDER = Pattern.compile("^ {4}:(\\d+(?:-\\d+)?) {2}(.*)$");

    private FlatRows() {}

    public static String of(String reply) {
        StringBuilder out = new StringBuilder();
        String file = "";
        for (String line : reply.split("\n", -1)) {
            Matcher named = FILE.matcher(line);
            Matcher row = UNDER.matcher(line);
            if (named.matches()) {
                file = named.group(1);
                continue;
            }
            out.append(
                            row.matches()
                                    ? "  " + file + ":" + row.group(1) + "  " + row.group(2)
                                    : line)
                    .append('\n');
        }
        out.setLength(out.length() - 1);
        return out.toString();
    }
}
