package com.dragonsoftworks.javablaze.rules.web;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** What a React Router route table is written with: the names and the queries that find it. */
public final class ReactRouter {

    /** A text a file must hold to declare routes: no parse is spent on a file without it. */
    public static final Pattern HINT = Pattern.compile("Route");

    /** The route element's tag. */
    public static final String ROUTE = "Route";

    /** Elements that wrap the real component of a route and are looked through. */
    public static final Set<String> WRAPPERS =
            Set.of("Suspense", "React.Suspense", "Fragment", "React.Fragment", "StrictMode");

    /** Attribute and property names of a route. */
    public static final String PATH = "path";

    public static final String ELEMENT = "element";
    public static final String COMPONENT = "Component";
    public static final String LAZY = "lazy";
    public static final String INDEX = "index";

    /** Version 5 attributes and the current one each stands for. */
    public static final Map<String, String> V5 = Map.of("component", COMPONENT, "render", ELEMENT);

    /** Small captures only: the tag with its attributes, and the span of the whole element. */
    private static final String JSX =
            "(jsx_self_closing_element name: (identifier) @n (#eq? @n \"Route\")) @el"
                    + " (jsx_opening_element name: (identifier) @n (#eq? @n \"Route\")) @el"
                    + " (jsx_element open_tag: (jsx_opening_element name: (identifier) @n"
                    + " (#eq? @n \"Route\"))) @span_c";

    /** A route object property, and the span of a {@code children} array with its object. */
    private static final String OBJECTS =
            "(object (pair key: (property_identifier) @k (#match? @k"
                    + " \"^(path|element|Component|lazy|index)$\") value: (_) @v)) @span_o"
                    + " (object (pair key: (property_identifier) @ck (#eq? @ck \"children\")"
                    + " value: (array) @span_a)) @span_o"
                    + " (object (pair key: (property_identifier) @ck (#eq? @ck \"children\")"
                    + " value: (identifier) @cl)) @span_o";

    /** Calls whose arguments are route tables. */
    public static final Set<String> ROUTERS =
            Set.of(
                    "createBrowserRouter",
                    "createHashRouter",
                    "createMemoryRouter",
                    "useRoutes",
                    "createRoutesFromElements");

    /** A router call with its arguments. */
    private static final String CALLS =
            "(call_expression function: [(identifier) @fn (member_expression property:"
                    + " (property_identifier) @fn)] arguments: (arguments) @args (#match? @fn"
                    + " \"^(createBrowserRouter|createHashRouter|createMemoryRouter|useRoutes"
                    + "|createRoutesFromElements)$\"))";

    /** The top-level constants of a file, with their values. */
    private static final String DECLS =
            "(program [(lexical_declaration (variable_declarator name: (identifier) @dn"
                    + " value: (_) @dv)) (export_statement declaration: (lexical_declaration"
                    + " (variable_declarator name: (identifier) @dn value: (_) @dv)))])";

    private ReactRouter() {}

    public static String calls() {
        return CALLS;
    }

    public static String decls() {
        return DECLS;
    }

    /** The query for route elements; javascript and tsx only, typescript has no jsx. */
    public static String jsx() {
        return JSX;
    }

    /** The query for route objects, any grammar. */
    public static String objects() {
        return OBJECTS;
    }
}
