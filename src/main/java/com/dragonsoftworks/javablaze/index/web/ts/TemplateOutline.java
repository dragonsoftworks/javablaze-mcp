package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The landmarks of an Angular template written in its own file. */
public final class TemplateOutline {

    /** A template shorter than this is shown as code instead. */
    public static final int SHORT = 40;

    /** The length a control-flow condition is cut to. */
    private static final int CONDITION = 60;

    private static final Set<String> BLOCKS =
            Set.of("if", "else if", "else", "for", "switch", "case", "defer");

    /** One landmark: the lines it holds, its nesting depth and its row text. */
    public record Landmark(int first, int last, int depth, String label) {}

    private TemplateOutline() {}

    /** The landmarks of a template in order; a broken template gives what can be read. */
    public static List<Landmark> of(Symbols symbols, String text) {
        List<Landmark> out = new ArrayList<>();
        try {
            Template template = new Template(text, 1);
            walk(template.tree.root, 0, symbols, text, new HashMap<>(), out);
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            return out;
        }
        return out;
    }

    private static void walk(
            TemplateTree.Region region,
            int depth,
            Symbols symbols,
            String text,
            Map<String, List<String>> cache,
            List<Landmark> out) {
        for (TemplateTree.Region child : region.children) {
            String label = label(child, symbols, text, cache);
            boolean landmark = !label.isEmpty();
            if (landmark) {
                int first = Math.max(1, child.first);
                out.add(new Landmark(first, Math.max(first, child.last), depth, label));
            }
            walk(child, depth + (landmark ? 1 : 0), symbols, text, cache, out);
        }
    }

    /** The row text of an element or block; "" when it is no landmark. */
    private static String label(
            TemplateTree.Region region,
            Symbols symbols,
            String text,
            Map<String, List<String>> cache) {
        if (region.element != null) {
            return element(region, symbols, text, cache);
        }
        return "block".equals(region.kind) && BLOCKS.contains(region.name) ? block(region) : "";
    }

    /** One text for all an element is: its conditions, what it is, and its directives. */
    private static String element(
            TemplateTree.Region region,
            Symbols symbols,
            String text,
            Map<String, List<String>> cache) {
        Template.Element e = region.element;
        List<String> out = new ArrayList<>();
        Set<String> directives = new LinkedHashSet<>();
        for (Template.Attribute a : e.attributes()) {
            String name = Selector.plain(a.name());
            if (a.name().startsWith("*")) {
                structural(a, out);
            } else if (!name.isEmpty()
                    && !name.startsWith("#")
                    && !classes(name, symbols, cache).isEmpty()) {
                directives.add(name);
            }
        }
        List<String> component = classes(e.name(), symbols, cache);
        if (!component.isEmpty()) {
            out.add(e.name() + " -> " + String.join(", ", component));
        }
        template(e, out);
        form(e, out);
        heading(region, e, text, out);
        if (directives.isEmpty()) {
            return String.join("  ", out);
        }
        if (out.isEmpty()) {
            out.add(e.name());
        }
        return String.join("  ", out) + "  [" + String.join(", ", directives) + "]";
    }

    private static void structural(Template.Attribute a, List<String> out) {
        if (!"*ngIf".equals(a.name()) && !"*ngFor".equals(a.name())) {
            return;
        }
        String value = collapse(a.value());
        out.add(a.name() + (value.isEmpty() ? "" : " (" + cut(value, CONDITION) + ")"));
    }

    private static void template(Template.Element e, List<String> out) {
        if (!"ng-template".equals(e.name())) {
            return;
        }
        String ref = "";
        for (Template.Attribute a : e.attributes()) {
            if (a.name().startsWith("#") && a.name().length() > 1) {
                ref = a.name().substring(1);
                break;
            }
        }
        out.add("ng-template" + (ref.isEmpty() ? "" : " #" + ref));
    }

    private static void form(Template.Element e, List<String> out) {
        if ("form".equals(e.name())) {
            out.add("form");
        }
    }

    private static void heading(
            TemplateTree.Region region, Template.Element e, String text, List<String> out) {
        if (!"h1".equals(e.name()) && !"h2".equals(e.name()) && !"h3".equals(e.name())) {
            return;
        }
        String heading = headingText(text, region.contentStart, region.contentEnd);
        out.add(e.name() + (heading.isEmpty() ? "" : " " + heading));
    }

    private static List<String> classes(
            String name, Symbols symbols, Map<String, List<String>> cache) {
        return name.isEmpty() ? List.of() : cache.computeIfAbsent(name, n -> classes(n, symbols));
    }

    private static List<String> classes(String name, Symbols symbols) {
        List<String> found = new ArrayList<>();
        try {
            for (WebSymbol d : symbols.meant(name, x -> false)) {
                String angular = symbols.angular(d);
                if (!angular.isEmpty()
                        && !angular.startsWith("pipe ")
                        && !found.contains(d.name())) {
                    found.add(d.name());
                }
            }
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            return found;
        }
        return found;
    }

    private static String block(TemplateTree.Region region) {
        String kind = region.name;
        if ("else".equals(kind)) {
            return "@else";
        }
        String head = collapse(region.head);
        if (head.isEmpty()) {
            return "@" + kind;
        }
        return "@" + kind + " (" + cut(head, CONDITION) + ")";
    }

    private static String headingText(String text, int start, int end) {
        if (start < 0 || end < start) {
            return "";
        }
        int from = Math.min(start, text.length());
        int to = Math.min(end, text.length());
        StringBuilder out = new StringBuilder();
        int i = from;
        while (i < to) {
            i = strip(text, i, to, out);
        }
        return collapse(out.toString());
    }

    private static int strip(String text, int i, int to, StringBuilder out) {
        if (text.startsWith("<!--", i)) {
            int close = text.indexOf("-->", i + 4);
            return close < 0 || close + 3 > to ? to : close + 3;
        }
        if (text.charAt(i) == '<') {
            int close = text.indexOf('>', i + 1);
            return close < 0 || close + 1 > to ? to : close + 1;
        }
        out.append(text.charAt(i));
        return i + 1;
    }

    private static String collapse(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                space = out.length() > 0;
            } else {
                if (space) {
                    out.append(' ');
                    space = false;
                }
                out.append(c);
            }
        }
        return out.toString();
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 3) + "...";
    }
}
