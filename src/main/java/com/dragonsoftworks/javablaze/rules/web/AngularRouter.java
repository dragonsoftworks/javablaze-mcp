package com.dragonsoftworks.javablaze.rules.web;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What an Angular route table is written with: the names and the queries that find it. */
public final class AngularRouter {

    /** A typescript file with this may import routing modules; the router names carry "Route". */
    public static final Pattern MODULE = Pattern.compile("@NgModule");

    private static final Pattern IMPORTS = Pattern.compile("\\bimports\\s*:\\s*\\[");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_$][\\w$]*");

    /** Route property names. */
    public static final String COMPONENT = "component";

    public static final String LOAD_COMPONENT = "loadComponent";
    public static final String LOAD_CHILDREN = "loadChildren";

    /** The class a loader picks, over its tokens joined without blanks: {@code .then(m=>m.X)}. */
    public static final Pattern THEN = Pattern.compile("\\.then\\(\\(?\\w+\\)?=>\\w+\\.(\\w+)\\)");

    /** The route properties and spread children beyond those React's object query finds. */
    private static final String OBJECTS =
            "(object (pair key: (property_identifier) @k (#match? @k"
                    + " \"^(component|loadComponent|loadChildren)$\") value: (_) @v)) @span_o"
                    + " (object (pair key: (property_identifier) @ck (#eq? @ck \"children\")"
                    + " value: (array (spread_element (identifier) @cl)))) @span_o";

    /** Router calls and arrays typed Routes, as small captures. */
    private static final String CALLS =
            "(call_expression function: (member_expression object: (identifier) @o property:"
                    + " (property_identifier) @fn) arguments: (arguments) @args"
                    + " (#eq? @o \"RouterModule\") (#match? @fn \"^(forRoot|forChild)$\"))"
                    + " (call_expression function: (identifier) @fn arguments: (arguments) @args"
                    + " (#eq? @fn \"provideRouter\"))"
                    + " (variable_declarator type: (type_annotation (type_identifier) @t"
                    + " (#eq? @t \"Routes\")) value: (array) @args)";

    private AngularRouter() {}

    /** The names listed directly in a module's {@code imports: [...]}, not those inside calls. */
    public static List<String> imports(String text) {
        List<String> out = new ArrayList<>();
        Matcher start = IMPORTS.matcher(text);
        while (start.find()) {
            out.addAll(names(text, start.end()));
        }
        return out;
    }

    /** The bare names between the commas at the top of the list that opens just before at. */
    private static List<String> names(String text, int at) {
        List<String> out = new ArrayList<>();
        int depth = 1;
        int from = at;
        for (int i = at; i < text.length() && depth > 0; i++) {
            char c = text.charAt(i);
            if (depth == 1 && (c == ',' || c == ']')) {
                Matcher n = NAME.matcher(text.substring(from, i).strip());
                if (n.matches()) {
                    out.add(n.group());
                }
                from = i + 1;
            }
            depth += "([{".indexOf(c) >= 0 ? 1 : ")]}".indexOf(c) >= 0 ? -1 : 0;
        }
        return out;
    }

    public static String objects() {
        return OBJECTS;
    }

    public static String calls() {
        return CALLS;
    }
}
