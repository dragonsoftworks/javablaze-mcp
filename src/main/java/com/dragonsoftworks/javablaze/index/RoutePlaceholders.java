package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Route;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fills config placeholders in route paths. */
final class RoutePlaceholders {

    // regex: one ${key} or ${key:default} placeholder in a route path
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^:{}]+)(?::([^{}]*))?\\}");

    private static final Set<String> MAIN_NAMES =
            Set.of("application.yml", "application.yaml", "application.properties");

    private RoutePlaceholders() {}

    /** One main application config file: the module it stands in and the values it sets. */
    private record Config(String module, Map<String, String> values) {}

    /** Resolves the paths of the routes in place, with the main application config values. */
    static void apply(SourceIndex index) {
        if (index.routes.stream().noneMatch(r -> r.path().contains("${"))) {
            return;
        }
        List<Config> configs = configs(index);
        index.routes.replaceAll(r -> r.withPath(resolve(r.path(), module(r.file()), configs)));
    }

    /** The path with each placeholder filled; one without a value or a default stays written. */
    private static String resolve(String path, String module, List<Config> configs) {
        String current = path;
        // a value can hold placeholders of its own; a cycle stops
        for (int round = 0; round < 4 && current.contains("${"); round++) {
            String next =
                    PLACEHOLDER
                            .matcher(current)
                            .replaceAll(
                                    m -> {
                                        String value = value(m.group(1).trim(), module, configs);
                                        String filled = value != null ? value : m.group(2);
                                        return Matcher.quoteReplacement(
                                                filled != null ? filled : m.group());
                                    });
            if (next.equals(current)) {
                break;
            }
            current = next.replaceAll("/{2,}", "/");
        }
        return current;
    }

    /** The value the module's own config sets, else the one all other modules agree on. */
    private static @Nullable String value(String key, String module, List<Config> configs) {
        String name = ConfigKeys.norm(key);
        Set<String> others = new HashSet<>();
        for (Config c : configs) {
            String value = c.values().get(name);
            if (value != null && c.module().equals(module)) {
                return value;
            }
            if (value != null) {
                others.add(value);
            }
        }
        return others.size() == 1 ? others.iterator().next() : null;
    }

    private static List<Config> configs(SourceIndex index) {
        List<Config> out = new ArrayList<>();
        for (String file : index.configFiles()) {
            String rel = file.replace('\\', '/');
            String name = rel.substring(rel.lastIndexOf('/') + 1);
            if (!MAIN_NAMES.contains(name) || rel.contains("src/test/")) {
                continue;
            }
            try {
                String text =
                        Files.readString(
                                Path.of(index.root).resolve(file), StandardCharsets.UTF_8);
                Map<String, String> values = new HashMap<>();
                for (ConfigFiles.Key key : ConfigFiles.keys(name, text)) {
                    if (key.raw() != null) {
                        values.putIfAbsent(ConfigKeys.norm(key.key()), key.raw());
                    }
                }
                out.add(new Config(module(rel), values));
            } catch (IOException e) {
                // ConfigKeys counts the files it cannot read
            }
        }
        return out;
    }

    /** The folder that holds the {@code src} of a file, else the folder of the file. */
    private static String module(String file) {
        int src = ("/" + file).lastIndexOf("/src/");
        return file.substring(0, Math.max(0, src >= 0 ? src : file.lastIndexOf('/')));
    }
}
