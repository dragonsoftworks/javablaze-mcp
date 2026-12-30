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

    /** True when the receiver is written as an allocation ({@code new X()}). */
    public boolean exactReceiver;

    /** The type arguments written before the method's name. */
    public List<String> typeArgs = List.of();

    /** True for the {@code super()} the compiler adds: no text names the type there. */
    public boolean unwritten;

    /**
     * The position a record pattern matches, for the accessor call it makes: the name is the
     * component's. -1 for every other site.
     */
    public int component = -1;

    /** The type expected where the call is written; null when nothing says. */
    public TExpr wanted;
}
