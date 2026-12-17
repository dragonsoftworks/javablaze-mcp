package com.dragonsoftworks.javablaze.packs.support;

import org.eclipse.jdt.internal.compiler.ast.TypeReference;

/** Names read off compiler AST nodes. */
public final class Names {

    private Names() {}

    /** The simple name of a type reference, or null when it has none (a union type). */
    public static String typeName(TypeReference tr) {
        if (tr == null) {
            return null;
        }
        char[] last = tr.getLastToken();
        return last == null ? null : new String(last);
    }
}
