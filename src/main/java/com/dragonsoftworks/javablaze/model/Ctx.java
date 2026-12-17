package com.dragonsoftworks.javablaze.model;

import java.util.HashMap;
import java.util.Map;

/** Lexical context of a site: file, enclosing type and the enclosing method's locals. */
public final class Ctx {
    public final FFile file;
    public final FType type;
    public final FMethod method;
    public final Map<String, TExpr> locals = new HashMap<>();

    public Ctx(FFile file, FType type, FMethod method) {
        this.file = file;
        this.type = type;
        this.method = method;
    }
}
