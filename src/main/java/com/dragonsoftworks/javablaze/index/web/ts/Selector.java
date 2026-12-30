package com.dragonsoftworks.javablaze.index.web.ts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The selector of a component or directive, and whether an element answers it. */
record Selector(List<One> any) {

    private record One(
            String tag, Map<String, String> attributes, List<String> classes, List<One> not) {}

    private static final Pattern PART =
            Pattern.compile(
                    ":not\\(([^)]*)\\)|\\[([^\\]=]+)(?:=[\"']?([^\\]\"']*)[\"']?)?\\]|\\.([\\w-]+)|([\\w-]+)");

    static Selector of(String text) {
        List<One> out = new ArrayList<>();
        // a comma inside :not(...) does not part selectors
        for (String s : text.split(",(?![^(]*\\))")) {
            if (!s.isBlank()) {
                out.add(one(s.strip()));
            }
        }
        return new Selector(out);
    }

    private static One one(String s) {
        String tag = "";
        Map<String, String> attributes = new HashMap<>();
        List<String> classes = new ArrayList<>();
        List<One> not = new ArrayList<>();
        Matcher m = PART.matcher(s);
        while (m.find()) {
            if (m.group(1) != null) {
                not.addAll(of(m.group(1)).any());
            } else if (m.group(2) != null) {
                attributes.put(m.group(2).strip(), m.group(3) == null ? "" : m.group(3));
            } else if (m.group(4) != null) {
                classes.add(m.group(4));
            } else {
                tag = m.group(5);
            }
        }
        return new One(tag, attributes, classes, not);
    }

    /**
     * Whether the name is the selector's own: its element, or an attribute it asks for by name
     * alone. An element beside an attribute or class, as in {@code button[appIcon]}, names nothing.
     */
    boolean named(String name) {
        return any.stream()
                .anyMatch(o ->
                        o.attributes().isEmpty() && o.classes().isEmpty()
                                ? o.tag().equals(name)
                                : "".equals(o.attributes().get(name)));
    }

    boolean matches(Template.Element e) {
        Map<String, String> has = new HashMap<>();
        for (Template.Attribute a : e.attributes()) {
            has.put(plain(a.name()), a.name().matches("[\\w-]+") ? a.value() : "");
        }
        return any.stream().anyMatch(o -> matches(o, e.name(), has));
    }

    private static boolean matches(One o, String tag, Map<String, String> has) {
        if (!o.tag().isEmpty() && !o.tag().equals(tag)) {
            return false;
        }
        for (var a : o.attributes().entrySet()) {
            String v = has.get(a.getKey());
            if (v == null || (!a.getValue().isEmpty() && !a.getValue().equals(v))) {
                return false;
            }
        }
        List<String> classes = List.of(has.getOrDefault("class", "").split("\\s+"));
        return classes.containsAll(o.classes())
                && o.not().stream().noneMatch(n -> matches(n, tag, has));
    }

    /**
     * An attribute name without its binding marks: {@code [(a)]}, {@code *a} and {@code (a)} are a.
     */
    static String plain(String name) {
        return name.replaceAll("[\\[\\]()*]", "");
    }
}
