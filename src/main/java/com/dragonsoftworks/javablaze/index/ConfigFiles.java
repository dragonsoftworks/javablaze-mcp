package com.dragonsoftworks.javablaze.index;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The one reader of application and bootstrap configuration files: every key a file sets, with the
 * line that sets it. Never a guessed value: a line or file that does not parse is skipped.
 */
public final class ConfigFiles {

    /** A key a file sets: its line and the value text as written, or null. */
    public record Key(int line, String key, String raw) {}

    /** The most entries one file may yield: a guard against alias expansion. */
    private static final int MAX_ENTRIES = 200_000;

    // regex: matches file names, never code text.
    private static final Pattern CONFIG_NAME =
            Pattern.compile("(application|bootstrap).*\\.(properties|ya?ml)");

    /** The line that opens a properties file's next document, as Spring Boot reads it. */
    // regex: matches configuration text, never code text.
    private static final Pattern PROPERTIES_DOCUMENT = Pattern.compile("^[#!]---+\\s*$");

    // regex: matches configuration text, never code text.
    private static final Pattern CONTINUED = Pattern.compile("(?<!\\\\)(\\\\\\\\)*\\\\$");

    // regex: matches configuration text, never code text.
    private static final Pattern PLAIN_KEY =
            Pattern.compile("^( *)([A-Za-z0-9_$.\\-/]+(?:\\[[0-9]+])?)[ ]*:(?:[ ]+(.*))?$");

    private static final String MERGE = "<<";

    private record Open(int indent, String key, int at) {}

    private ConfigFiles() {}

    /** Whether a file name is an application or bootstrap file. */
    public static boolean isConfigName(String name) {
        return CONFIG_NAME.matcher(name).matches();
    }

    /**
     * The scalar keys of a file in file order. A YAML file that does not parse is read line by
     * line; a properties line that does not parse is left out.
     */
    public static List<Key> keys(String fileName, String text) {
        String body = text.startsWith("﻿") ? text.substring(1) : text;
        if (fileName.endsWith(".properties")) {
            return properties(body);
        }
        try {
            return yaml(body);
        } catch (RuntimeException e) {
            return fallback(body);
        }
    }

    private static List<Key> properties(String text) {
        List<Key> out = new ArrayList<>();
        // regex: splits configuration text into lines, never code text.
        String[] lines = text.split("\\R", -1);
        int i = 0;
        while (i < lines.length) {
            String l = lines[i].strip();
            if (PROPERTIES_DOCUMENT.matcher(l).matches()
                    || l.isEmpty()
                    || l.startsWith("#")
                    || l.startsWith("!")) {
                i++;
                continue;
            }
            int first = i;
            StringBuilder logical = new StringBuilder(lines[i]);
            while (CONTINUED.matcher(lines[i]).find() && i + 1 < lines.length) {
                i++;
                logical.append('\n').append(lines[i]);
            }
            i++;
            property(first + 1, logical.toString()).ifPresent(out::add);
        }
        return out;
    }

    /** One logical line as {@link Properties} reads it: its key, unescaped, and its value. */
    private static Optional<Key> property(int line, String logical) {
        Properties p = new Properties();
        try {
            p.load(new StringReader(logical));
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        }
        return p.stringPropertyNames().stream()
                .findFirst()
                .map(key -> new Key(line, key, p.getProperty(key)));
    }

    /** One document at a time, as Spring Boot reads them. */
    private static List<Key> yaml(String text) {
        List<Key> out = new ArrayList<>();
        int[] budget = new int[1];
        for (Node doc :
                new Yaml(new SafeConstructor(new LoaderOptions()))
                        .composeAll(new StringReader(text))) {
            if (doc instanceof MappingNode map) {
                entries(map, "", out, budget);
                continue;
            }
            if (!(doc instanceof ScalarNode s && Tag.NULL.equals(s.getTag()))) {
                throw new IllegalArgumentException("a document is not a mapping");
            }
        }
        return out;
    }

    /** A mapping's keys; a merge key's mapping is read as the mapping's own, as YAML merges it. */
    private static void entries(MappingNode map, String prefix, List<Key> out, int[] budget) {
        for (NodeTuple t : map.getValue()) {
            if (!(t.getKeyNode() instanceof ScalarNode k)) {
                continue;
            }
            if (MERGE.equals(k.getValue()) && t.getValueNode() instanceof MappingNode merged) {
                entries(merged, prefix, out, budget);
                continue;
            }
            String key = prefix.isEmpty() ? k.getValue() : prefix + "." + k.getValue();
            walk(t.getValueNode(), key, k, out, budget);
        }
    }

    private static void walk(Node node, String key, Node keyNode, List<Key> out, int[] budget) {
        if (++budget[0] > MAX_ENTRIES) {
            throw new IllegalArgumentException("too many entries");
        }
        if (node instanceof MappingNode map) {
            entries(map, key, out, budget);
        } else if (node instanceof SequenceNode seq) {
            int i = 0;
            for (Node item : seq.getValue()) {
                walk(item, key + "[" + i + "]", item, out, budget);
                i++;
            }
        } else if (node instanceof ScalarNode s) {
            String raw = Tag.NULL.equals(s.getTag()) ? null : s.getValue();
            out.add(new Key(keyNode.getStartMark().getLine() + 1, key, raw));
        }
    }

    /** Line-by-line read: spaces-only `key: value` lines; anything else is skipped. */
    private static List<Key> fallback(String text) {
        List<Key> out = new ArrayList<>();
        List<Open> stack = new ArrayList<>();
        // regex: splits configuration text into lines, never code text.
        String[] lines = text.split("\\R", -1);
        int skipBelow = -1;
        int lastValueIndent = -1;
        for (int n = 0; n < lines.length; n++) {
            String l = lines[n];
            String t = l.strip();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            if (t.equals("---") || t.startsWith("--- ") || t.equals("...")) {
                stack.clear();
                skipBelow = -1;
                lastValueIndent = -1;
                continue;
            }
            int indent = 0;
            while (indent < l.length() && l.charAt(indent) == ' ') {
                indent++;
            }
            if (skipBelow >= 0
                    && (indent > skipBelow || (indent == skipBelow && t.startsWith("-")))) {
                continue;
            }
            skipBelow = -1;
            if (l.charAt(indent) == '\t') {
                continue;
            }
            if (t.startsWith("-")) {
                skipBelow = indent;
                continue;
            }
            Matcher m = PLAIN_KEY.matcher(l.stripTrailing());
            if (!m.matches() || (lastValueIndent >= 0 && indent > lastValueIndent)) {
                continue;
            }
            lastValueIndent = -1;
            while (!stack.isEmpty() && stack.get(stack.size() - 1).indent() >= indent) {
                stack.remove(stack.size() - 1);
            }
            String key =
                    stack.isEmpty()
                            ? m.group(2)
                            : stack.get(stack.size() - 1).key() + "." + m.group(2);
            String value = m.group(3) == null ? "" : value(m.group(3));
            if (value.startsWith("\"") || value.startsWith("'")) {
                continue; // an unbalanced quote: the value is not known
            }
            if (value.isEmpty()) {
                stack.add(new Open(indent, key, 0));
                continue;
            }
            if (value.startsWith("|") || value.startsWith(">")) {
                skipBelow = indent;
                continue;
            }
            lastValueIndent = indent;
            out.add(new Key(n + 1, key, value));
        }
        return out;
    }

    /** A value without its trailing comment and its matching quotes. */
    private static String value(String v) {
        String s = v.strip();
        if (s.length() >= 2
                && (s.charAt(0) == '"' || s.charAt(0) == '\'')
                && s.charAt(s.length() - 1) == s.charAt(0)) {
            return s.substring(1, s.length() - 1);
        }
        int hash = s.indexOf(" #");
        return (hash >= 0 ? s.substring(0, hash) : s).strip();
    }
}
