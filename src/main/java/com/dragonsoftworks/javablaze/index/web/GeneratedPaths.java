package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.web.WebNode;
import com.dragonsoftworks.javablaze.rules.web.HttpRules;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The generated client methods of a file: openapi-generator and ng-openapi-gen shapes. */
final class GeneratedPaths {

    private record Builder(WebNode call, WebNode path, WebNode verb) {}

    private final List<WebNode> paths = new ArrayList<>();
    private final List<WebNode> verbs = new ArrayList<>();
    private final List<FileInfo.Fn> operations = new ArrayList<>();
    private final List<Builder> builders = new ArrayList<>();
    private final Map<String, WebNode> assigned = new HashMap<>();
    private final Map<String, WebNode> constants = new HashMap<>();

    void addPath(WebNode path) {
        paths.add(path);
    }

    void addVerb(WebNode verb) {
        verbs.add(verb);
    }

    void addOperation(FileInfo.Fn operation) {
        operations.add(operation);
    }

    /** Reads RequestBuilder functions, their path assignments and static path fields. */
    void read(Syntax syntax, String file, String text) {
        if (!text.contains("RequestBuilder")) {
            return;
        }
        for (Map<String, WebNode> row : syntax.query(file, text, HttpRules.requestBuilders())) {
            if (row.containsKey("rb")) {
                builders.add(new Builder(row.get("rb"), row.get("rbpath"), row.get("rbverb")));
            } else if (row.containsKey("pset")) {
                assigned.put(name(row.get("pobj")) + "." + name(row.get("pprop")), row.get("pset"));
            } else if (row.containsKey("cval")) {
                constants.put(
                        name(row.get("cname")) + "." + name(row.get("cfname")), row.get("cval"));
            }
        }
    }

    private static String name(WebNode node) {
        String text = node.text();
        return text == null ? "" : text;
    }

    /** What a member path stands for in this file, or the node itself when it is no name. */
    WebNode resolve(WebNode path) {
        if (!"member_expression".equals(path.kind())) {
            return path;
        }
        WebNode object = path.child("object");
        WebNode property = path.child("property");
        if (object == null || property == null || !"identifier".equals(object.kind())) {
            return path;
        }
        String key = name(object) + "." + name(property);
        WebNode found = assigned.get(key);
        if (found == null) {
            found = constants.get(key);
        }
        return found == null ? path : found;
    }

    /** The generated methods of a file, given its named functions. */
    List<FileInfo.Generated> list(List<FileInfo.Fn> fns) {
        List<FileInfo.Generated> out = new ArrayList<>();
        for (WebNode path : paths) {
            FileInfo.Fn around = FileInfo.enclosing(operations, path.start());
            if (around == null) {
                continue;
            }
            FileInfo.Fn opener = around;
            verbs.stream()
                    .filter(v -> Objects.equals(FileInfo.enclosing(operations, v.start()), opener))
                    .findFirst()
                    .ifPresent(v ->
                            out.add(
                                    new FileInfo.Generated(
                                            around.name(), around.start(), around.end(), path, v)));
        }
        for (Builder b : builders) {
            FileInfo.Fn around = FileInfo.enclosing(fns, b.call().start());
            if (around != null) {
                out.add(
                        new FileInfo.Generated(
                                around.name(),
                                around.start(),
                                around.end(),
                                resolve(b.path()),
                                b.verb()));
            }
        }
        return out;
    }
}
