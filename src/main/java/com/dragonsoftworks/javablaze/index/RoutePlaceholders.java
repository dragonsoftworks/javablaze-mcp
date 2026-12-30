package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Bind;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fills config placeholders in route paths and records the keys their handlers read. */
final class RoutePlaceholders {

    // regex: one ${key} or ${key:default} placeholder in a route path
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^:{}]+)(?::([^{}]*))?\\}");

    private static final Set<String> MAIN_NAMES =
            Set.of("application.yml", "application.yaml", "application.properties");

    private RoutePlaceholders() {}

    /** Resolves the paths of the routes in place, with the main application config values. */
    static void apply(SourceIndex index) {
        Map<String, String> values = mainValues(index);
        List<Route> out = new ArrayList<>();
        for (Route route : index.routes()) {
            if (!route.path().contains("${")) {
                out.add(route);
                continue;
            }
            Resolved resolved = resolve(route.path(), values);
            out.add(
                    new Route(
                            route.verb(),
                            resolved.path(),
                            route.file(),
                            route.line(),
                            route.handler(),
                            route.owner(),
                            route.recv(),
                            route.endLine(),
                            route.enclosing(),
                            route.controller()));
            if (!resolved.keys().isEmpty()) {
                recordUse(index, route, resolved.keys());
            }
        }
        index.routes().clear();
        index.routes().addAll(out);
    }

    private record Resolved(String path, Set<String> keys) {}

    private static Resolved resolve(String path, Map<String, String> values) {
        Set<String> keys = new LinkedHashSet<>();
        String current = path;
        for (int round = 0; round < 4 && current.contains("${"); round++) {
            Matcher matcher = PLACEHOLDER.matcher(current);
            StringBuilder out = new StringBuilder();
            boolean changed = false;
            while (matcher.find()) {
                String key = matcher.group(1).trim();
                keys.add(key);
                String value = values.get(key);
                if (value == null) {
                    value = values.get(ConfigKeys.norm(key).toLowerCase(Locale.ROOT));
                }
                if (value == null && matcher.group(2) != null) {
                    value = matcher.group(2);
                }
                if (value == null) {
                    matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group()));
                } else {
                    changed = true;
                    matcher.appendReplacement(out, Matcher.quoteReplacement(value));
                }
            }
            matcher.appendTail(out);
            String next = changed ? out.toString().replaceAll("/{2,}", "/") : current;
            if (next.equals(current)) {
                break;
            }
            current = next;
        }
        return new Resolved(current, keys);
    }

    private static Map<String, String> mainValues(SourceIndex index) {
        Map<String, String> values = new HashMap<>();
        Path root = Path.of(index.root);
        for (String rel : index.configFiles()) {
            String name = Path.of(rel).getFileName().toString().toLowerCase(Locale.ROOT);
            if (!MAIN_NAMES.contains(name)) {
                continue;
            }
            try {
                String text = Files.readString(root.resolve(rel), StandardCharsets.UTF_8);
                for (ConfigFiles.Key key : ConfigFiles.keys(name, text)) {
                    if (key.raw() != null) {
                        values.putIfAbsent(ConfigKeys.norm(key.key()), key.raw());
                    }
                }
            } catch (IOException e) {
                // an unreadable file contributes no value
            }
        }
        return values;
    }

    private static void recordUse(SourceIndex index, Route route, Set<String> keys) {
        if (route.owner() == null || route.handler() == null) {
            return;
        }
        FType owner = owner(index, route);
        if (owner == null) {
            return;
        }
        for (String key : keys) {
            boolean present =
                    index.routeBinds.stream()
                            .anyMatch(b ->
                                    b.owner() == owner
                                            && b.bind().field().equals(route.handler())
                                            && ConfigKeys.norm(b.bind().key())
                                                    .equals(ConfigKeys.norm(key)));
            if (!present) {
                index.routeBinds.add(
                        new ConfigKeys.Bound(owner, new Bind(route.handler(), key, route.line())));
            }
        }
    }

    private static FType owner(SourceIndex index, Route route) {
        for (FFile file : index.files()) {
            if (!file.path.equals(route.file())) {
                continue;
            }
            for (FType type : file.types) {
                if (type.display().equals(route.owner())) {
                    return type;
                }
            }
        }
        return null;
    }
}
