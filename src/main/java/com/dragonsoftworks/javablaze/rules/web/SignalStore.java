package com.dragonsoftworks.javablaze.rules.web;

import java.util.Set;

/** The signal store library's builder and the feature calls whose objects name its members. */
public final class SignalStore {

    /** The function that builds a store. */
    public static final String STORE = "signalStore";

    /** Feature calls that take state keys as an object argument. */
    public static final Set<String> STATE = Set.of("withState");

    /** Feature calls that return computed keys in an object. */
    public static final Set<String> COMPUTED = Set.of("withComputed");

    /** Feature calls that return method keys in an object. */
    public static final Set<String> METHODS = Set.of("withMethods");

    private SignalStore() {}
}
