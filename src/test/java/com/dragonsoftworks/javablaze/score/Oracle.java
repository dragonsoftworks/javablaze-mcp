package com.dragonsoftworks.javablaze.score;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.McpJsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The truth of one app: read once from the engine's NDJSON ({@link #read}), kept as a checked-in
 * file ({@link #save}, {@link #load}). What the NDJSON says, as {@code file:line} keys. Row fields
 * used: calls {@code origin, kind, file, line, method, targets[].id}; members {@code owner}; files
 * {@code path, test}; graph nodes {@code kind, sub, name, cites}.
 */
record Oracle(
        List<List<String>> routes,
        List<List<String>> listeners,
        Map<String, Set<String>> callers,
        Map<String, Set<String>> calls,
        Set<String> tests,
        Set<String> requests,
        Set<String> requestTypes) {

    Oracle(
            List<List<String>> routes,
            List<List<String>> listeners,
            Map<String, Set<String>> callers,
            Map<String, Set<String>> calls,
            Set<String> tests,
            Set<String> requests) {
        this(routes, listeners, callers, calls, tests, requests, Set.of());
    }

    /** One query in this many is scored: keeps big apps small, the same ones every run. */
    private static final int SAMPLE_ONE_IN = 16;

    private static final int MAX_QUERIES = 200;

    private static final Set<String> UNRESOLVED = Set.of("unresolved", "error");

    static Oracle read(Path run) {
        Set<String> tests = new TreeSet<>();
        each(
                run.resolve("index/files.ndjson"),
                r -> {
                    if (Boolean.TRUE.equals(r.get("test"))) {
                        tests.add((String) r.get("path"));
                    }
                });
        Set<String> owners = new HashSet<>();
        each(run.resolve("index/members.ndjson"), r -> owners.add((String) r.get("owner")));
        Map<String, Set<String>> callers = new TreeMap<>();
        Map<String, Set<String>> calls = new TreeMap<>();
        each(run.resolve("index/calls.ndjson"), r -> call(r, owners, tests, callers, calls));
        List<List<String>> routes = new ArrayList<>();
        List<List<String>> listeners = new ArrayList<>();
        each(run.resolve("graph/nodes.ndjson"), r -> entry(r, routes, listeners));
        each(run.resolve("graph/edges.ndjson"), r -> consumer(r, listeners));
        routes.sort(Comparator.comparing(List::toString));
        listeners.sort(Comparator.comparing(List::toString));
        return new Oracle(
                routes,
                listeners,
                cap(callers),
                cap(calls),
                tests,
                new TreeSet<>(),
                new TreeSet<>());
    }

    private static Map<String, Set<String>> cap(Map<String, Set<String>> all) {
        Map<String, Set<String>> kept = new TreeMap<>();
        all.entrySet().stream().limit(MAX_QUERIES).forEach(e -> kept.put(e.getKey(), e.getValue()));
        return kept;
    }

    /** One section per line group, one query per line: a changed truth is a readable diff. */
    void save(Path file) throws IOException {
        McpJsonMapper json = McpJsonDefaults.getMapper();
        StringBuilder out = new StringBuilder("{\n\"routes\": " + json.writeValueAsString(routes));
        out.append(",\n\"listeners\": ").append(json.writeValueAsString(listeners));
        out.append(",\n\"tests\": ").append(json.writeValueAsString(tests));
        if (!requests.isEmpty()) {
            // one row per line: "file:line VERB /path", built by corpus/tools, not by the engine
            out.append(",\n\"requests\": [");
            String rowSep = "\n";
            for (String row : requests) {
                out.append(rowSep).append(json.writeValueAsString(row));
                rowSep = ",\n";
            }
            out.append("\n]");
        }
        if (!requestTypes.isEmpty()) {
            // "file:line VERB /path  Type", built by corpus/tools/request-types.mjs
            out.append(",\n\"requestTypes\": ").append(json.writeValueAsString(requestTypes));
        }
        for (Map.Entry<String, Map<String, Set<String>>> section :
                new TreeMap<>(Map.of("callers", callers, "calls", calls)).entrySet()) {
            out.append(",\n\"").append(section.getKey()).append("\": {");
            String sep = "\n";
            for (Map.Entry<String, Set<String>> q : section.getValue().entrySet()) {
                out.append(sep)
                        .append(json.writeValueAsString(q.getKey()))
                        .append(": ")
                        .append(json.writeValueAsString(q.getValue()));
                sep = ",\n";
            }
            out.append("\n}");
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, out.append("\n}\n"));
    }

    @SuppressWarnings("unchecked")
    static Oracle load(Path file) throws IOException {
        Map<String, Object> m =
                McpJsonDefaults.getMapper().readValue(Files.readString(file), Map.class);
        return new Oracle(
                (List<List<String>>) m.get("routes"),
                (List<List<String>>) m.get("listeners"),
                sets((Map<String, List<String>>) m.get("callers")),
                sets((Map<String, List<String>>) m.get("calls")),
                new TreeSet<>((List<String>) m.get("tests")),
                new TreeSet<>((List<String>) m.getOrDefault("requests", List.of())),
                new TreeSet<>((List<String>) m.getOrDefault("requestTypes", List.of())));
    }

    /** The same truth with these request rows: the engine does not export them. */
    Oracle withRequests(Set<String> rows, Set<String> typeRows) {
        return new Oracle(routes, listeners, callers, calls, tests, rows, typeRows);
    }

    private static Map<String, Set<String>> sets(Map<String, List<String>> lists) {
        Map<String, Set<String>> out = new TreeMap<>();
        lists.forEach((k, v) -> out.put(k, new TreeSet<>(v)));
        return out;
    }

    private static void call(
            Map<String, Object> r,
            Set<String> owners,
            Set<String> tests,
            Map<String, Set<String>> callers,
            Map<String, Set<String>> calls) {
        String file = (String) r.get("file");
        if (UNRESOLVED.contains(r.get("origin"))
                || "new".equals(r.get("kind"))
                || tests.contains(file)) {
            return;
        }
        String site = file + ":" + ((Number) r.get("line")).intValue();
        String caller = key((String) r.get("method"), null);
        for (Object t : (List<?>) r.get("targets")) {
            String id = (String) ((Map<?, ?>) t).get("id");
            String called = key(id, owners);
            if (called != null) {
                callers.computeIfAbsent(called, k -> new TreeSet<>()).add(site);
            }
            // the fact is "caller calls called": distinct, and only into indexed code
            String full = caller == null ? null : name(id, owners);
            if (full != null) {
                calls.computeIfAbsent(caller, k -> new TreeSet<>())
                        .add(full.substring(full.indexOf('.') + 1));
            }
        }
    }

    /**
     * {@code Owner.name} of an id {@code pkg.Owner#name(params)}; null when not sampled or not a
     * project owner.
     */
    private static String key(String id, Set<String> owners) {
        String name = name(id, owners);
        return name != null && Math.floorMod(name.hashCode(), SAMPLE_ONE_IN) == 0 ? name : null;
    }

    /** {@code Owner.name} of a method id; null for constructors and owners outside the sources. */
    private static String name(String id, Set<String> owners) {
        int hash = id.indexOf('#');
        int paren = id.indexOf('(', hash);
        String owner = id.substring(0, hash);
        if (paren < 0 || (owners != null && !owners.contains(owner))) {
            return null;
        }
        String simple = owner.substring(owner.lastIndexOf('.') + 1);
        String name = id.substring(hash + 1, paren);
        // constructors and static initialisers are not methods: the index answers methods
        if (name.equals(simple) || name.startsWith("<")) {
            return null;
        }
        return simple + "." + name;
    }

    private static void entry(
            Map<String, Object> r, List<List<String>> routes, List<List<String>> listeners) {
        List<?> cites = (List<?>) r.get("cites");
        // an entry the engine itself marks unknown (path not resolved) is no truth to score
        if (!"entry".equals(r.get("kind"))
                || cites.isEmpty()
                || "unknown".equals(r.get("confidence"))) {
            return;
        }
        String sub = (String) r.get("sub");
        // the cites are unordered: any of them may be the one the index reports
        List<String> sites = cites.stream().map(String.class::cast).sorted().toList();
        if ("http".equals(sub)) {
            routes.add(sites);
        } else if ("job".equals(sub)) {
            listeners.add(sites);
        }
    }

    /** An event consumer: the edge from an event topic, one row per site. */
    private static void consumer(Map<String, Object> r, List<List<String>> listeners) {
        if ("consumes".equals(r.get("kind"))
                && ((String) r.get("from")).contains("/topic:event:")) {
            for (Object site : (List<?>) r.get("sites")) {
                listeners.add(
                        ((List<?>) ((Map<?, ?>) site).get("cites"))
                                .stream().map(String.class::cast).sorted().toList());
            }
        }
    }

    @SuppressWarnings("unchecked")
    static void each(Path file, Consumer<Map<String, Object>> row) {
        try (Stream<String> lines = Files.lines(file)) {
            lines.forEach(l -> {
                try {
                    row.accept(McpJsonDefaults.getMapper().readValue(l, Map.class));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
