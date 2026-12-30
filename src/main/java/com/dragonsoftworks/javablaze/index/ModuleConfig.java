package com.dragonsoftworks.javablaze.index;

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

/** The main application config of each module: its context paths and values. */
public final class ModuleConfig {

    private ModuleConfig() {}

    // regex: one ${key} or ${key:default} placeholder in a config value
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^:{}]+)(?::([^{}]*))?\\}");

    private static final Set<String> MAIN_NAMES =
            Set.of("application.yml", "application.yaml", "application.properties");

    /** One main config file: the module it stands in and the values it sets. */
    private record FileConfig(String module, Map<String, String> values) {}

    /**
     * The context path of each module: {@code server.servlet.context-path} with {@code
     * spring.mvc.servlet.path}, or {@code spring.webflux.base-path}. A module without one maps to
     * the empty string; a path ending in {@code /} has it removed.
     */
    public static Map<String, String> contextPaths(SourceIndex index) {
        List<FileConfig> configs = configs(index);
        Map<String, String> out = new HashMap<>();
        for (String module : modules(index)) {
            out.put(module, contextPath(module, configs));
        }
        return out;
    }

    /** The folder that holds the {@code src} of a file, else the folder of the file. */
    public static String module(String file) {
        int src = ("/" + file).lastIndexOf("/src/");
        return file.substring(0, Math.max(0, src >= 0 ? src : file.lastIndexOf('/')));
    }

    private static String contextPath(String module, List<FileConfig> configs) {
        String context = clean(value("server.servlet.context-path", module, configs));
        String base = clean(value("spring.webflux.base-path", module, configs));
        String servlet = clean(value("spring.mvc.servlet.path", module, configs));
        if (!context.isEmpty()) {
            return context + servlet;
        }
        if (!base.isEmpty()) {
            return base;
        }
        return servlet;
    }

    private static String clean(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String path = raw.trim();
        while (path.endsWith("/") && path.length() > 1) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.isEmpty() || "/".equals(path)) {
            return "";
        }
        return path.startsWith("/") ? path : "/" + path;
    }

    private static Set<String> modules(SourceIndex index) {
        Set<String> out = new HashSet<>();
        for (String file : index.configFiles()) {
            out.add(module(file.replace('\\', '/')));
        }
        for (var f : index.files()) {
            out.add(module(f.path.replace('\\', '/')));
        }
        return out;
    }

    /**
     * The value of a key for a module, its placeholders filled. A module with a config of its own
     * that leaves the key out has the default, whatever other modules set.
     */
    private static @Nullable String value(String key, String module, List<FileConfig> configs) {
        List<FileConfig> own = configs.stream().filter(c -> c.module().equals(module)).toList();
        String found = written(key, module, own.isEmpty() ? configs : own);
        return found == null ? null : resolve(found, module, configs);
    }

    /** The value the module's own config sets, else the one all other modules agree on. */
    private static @Nullable String written(String key, String module, List<FileConfig> configs) {
        String name = ConfigKeys.norm(key);
        String found = null;
        Set<String> others = new HashSet<>();
        for (FileConfig c : configs) {
            String value = c.values().get(name);
            if (value == null) {
                continue;
            }
            if (c.module().equals(module)) {
                found = value;
                break;
            }
            others.add(value);
        }
        if (found == null) {
            found = others.size() == 1 ? others.iterator().next() : null;
        }
        return found;
    }

    /** The value with its placeholders filled, the default where one is written. */
    private static String resolve(String value, String module, List<FileConfig> configs) {
        String current = value;
        for (int round = 0; round < 4 && current.contains("${"); round++) {
            String next =
                    PLACEHOLDER
                            .matcher(current)
                            .replaceAll(m -> {
                                String name = m.group(1).trim();
                                String resolved = written(name, module, configs);
                                String filled = resolved != null ? resolved : m.group(2);
                                return Matcher.quoteReplacement(
                                        filled != null ? filled : m.group());
                            });
            if (next.equals(current)) {
                break;
            }
            current = next;
        }
        return current;
    }

    private static List<FileConfig> configs(SourceIndex index) {
        List<FileConfig> out = new ArrayList<>();
        for (String file : index.configFiles()) {
            String rel = file.replace('\\', '/');
            String name = rel.substring(rel.lastIndexOf('/') + 1);
            if (!MAIN_NAMES.contains(name) || rel.contains("src/test/")) {
                continue;
            }
            try {
                String text =
                        Files.readString(Path.of(index.root).resolve(file), StandardCharsets.UTF_8);
                Map<String, String> values = new HashMap<>();
                for (ConfigFiles.Key key : ConfigFiles.keys(name, text)) {
                    if (key.raw() != null) {
                        values.putIfAbsent(ConfigKeys.norm(key.key()), key.raw());
                    }
                }
                out.add(new FileConfig(module(rel), values));
            } catch (IOException e) {
                // ConfigKeys counts the files it cannot read
            }
        }
        return out;
    }
}
