package com.dragonsoftworks.javablaze.model;

import java.util.ArrayList;
import java.util.List;

/** One call site, method reference or constructor reference. */
public final class Site {
    public Ctx ctx;
    public int line;
    public String name;
    public int argc;
    public TExpr recv;
    public final List<TExpr> args = new ArrayList<>();
    public boolean methodRef;

    /** The type expected where the call is written; null when nothing says. */
    public TExpr wanted;
}
