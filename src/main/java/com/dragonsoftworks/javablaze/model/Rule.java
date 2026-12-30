package com.dragonsoftworks.javablaze.model;

import java.util.List;
import java.util.Set;

/**
 * What an annotation means; one table of these per framework, read by one interpreter per means.
 */
public record Rule(
        String means,
        List<String> fqns,
        Set<On> on,
        String httpMethod,
        String httpMethodArg,
        List<String> pathArgs,
        List<String> unlessOwnerHas,
        boolean inherited) {

    /** Where the annotation may stand. */
    public enum On {
        TYPE,
        METHOD,
        FIELD,
        PARAMETER,
        CONSTRUCTOR
    }

    public static final String ENDPOINT = "endpoint";
    public static final String ENDPOINT_BASE = "endpoint-base";
    public static final String ENDPOINT_PATH = "endpoint-path";

    /** A method annotation that makes a route: a fixed verb or one read from an argument. */
    public static Rule endpoint(
            List<String> fqns,
            String httpMethod,
            String httpMethodArg,
            List<String> pathArgs,
            List<String> unlessOwnerHas) {
        return endpoint(fqns, httpMethod, httpMethodArg, pathArgs, unlessOwnerHas, false);
    }

    /** A method annotation that makes a route, inherited by an overriding method when flagged. */
    public static Rule endpoint(
            List<String> fqns,
            String httpMethod,
            String httpMethodArg,
            List<String> pathArgs,
            List<String> unlessOwnerHas,
            boolean inherited) {
        return new Rule(
                ENDPOINT,
                fqns,
                Set.of(On.METHOD),
                httpMethod,
                httpMethodArg,
                pathArgs,
                unlessOwnerHas,
                inherited);
    }

    /** A type annotation whose path starts every route of the type. */
    public static Rule base(List<String> fqns, List<String> pathArgs) {
        return new Rule(
                ENDPOINT_BASE, fqns, Set.of(On.TYPE), null, null, pathArgs, List.of(), false);
    }

    /** A method annotation that adds a path to the verb annotation next to it. */
    public static Rule subPath(List<String> fqns, List<String> pathArgs) {
        return subPath(fqns, pathArgs, false);
    }

    /** A path annotation inherited by an overriding method when flagged. */
    public static Rule subPath(List<String> fqns, List<String> pathArgs, boolean inherited) {
        return new Rule(
                ENDPOINT_PATH, fqns, Set.of(On.METHOD), null, null, pathArgs, List.of(), inherited);
    }
}
