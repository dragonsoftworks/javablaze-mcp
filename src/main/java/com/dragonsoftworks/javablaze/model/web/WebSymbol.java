package com.dragonsoftworks.javablaze.model.web;

/**
 * A TypeScript declaration: {@code Name} at the top of a file or {@code Type.member}. The kind is
 * class, type, enum, function, const or member.
 */
public record WebSymbol(String name, String file, int line, String kind) {

    /** A character that may stand inside a JavaScript identifier, as a regular expression. */
    public static final String IDENTIFIER_PART =
            "[$_\\p{L}\\p{Nl}\\p{Mn}\\p{Mc}\\p{Nd}\\p{Pc}\\u200C\\u200D]";

    /** A JavaScript identifier, as a regular expression. */
    public static final String IDENTIFIER = "[$_\\p{L}\\p{Nl}]" + IDENTIFIER_PART + "*";
}
