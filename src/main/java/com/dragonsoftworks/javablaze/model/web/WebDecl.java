package com.dragonsoftworks.javablaze.model.web;

import org.jspecify.annotations.Nullable;

/**
 * A TypeScript {@code type} or {@code interface}, or a top-level schema const, by name. {@code of}
 * names the schema when this is {@code type X = z.infer<typeof S>}, else null.
 */
public record WebDecl(String name, String file, int line, @Nullable String of) {

    public WebDecl(String name, String file, int line) {
        this(name, file, line, null);
    }
}
