package com.dragonsoftworks.javablaze.score;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.model.web.Request;
import com.dragonsoftworks.javablaze.server.Session;
import com.dragonsoftworks.javablaze.verbs.Tool;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * The source index against the checked-in truth of engine NDJSON on routes, listeners, callers and
 * calls; rows are keyed by call-site {@code file:line}. The check fails when an app's total is
 * under 95%, or warm ask time is over 2x or build time over 1.5x the baseline; update rewrites the
 * baseline.
 */
final class Score {

    static final double MIN_TOTAL = 95.0;
    static final double ASK_FACTOR = 2.0;
    static final double BUILD_FACTOR = 1.5;

    /** Timing under this many ms of growth is noise, not a regression. */
    static final long NOISE_MS = 50;

    private static final int MAX_QUERIES = 200;
    private static final int MAX_PAGES = 100;
    // regex: the file:line a reply row starts with
    private static final Pattern HEAD = Pattern.compile("^ {2}(\\S+:\\d+) ");
    private static final Set<String> LIFECYCLE = Set.of("PostConstruct", "PreDestroy");
    private static final Set<String> VERBS =
            Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS", "TRACE", "ANY");

    /** One app's result: a tally per verb and the two timings. */
    record Result(Map<String, Tally> verbs, long buildMs, long askMs) {

        Tally all() {
            Tally sum = new Tally();
            // a group with no truth rows is not scored
            verbs.values().stream().filter(t -> !t.undefined()).forEach(sum::add);
            return sum;
        }
    }

    private final Session session = new Session();
    private final List<Long> askTimes = new ArrayList<>();

    /** What the next run is held against: the timings an app had. */
    private record Timing(long askMs, long buildMs) {}

    /** An app's own minimum. */
    record Floor(double min) {}

    private Score() {}

    /**
     * Scores each app against its truth file; false when any app's checks failed. Apps with no
     * source are skipped.
     */
    static boolean run(List<String> apps, Config cfg, PrintStream out)
            throws IOException, InterruptedException {
        Map<String, Result> results = new TreeMap<>();
        for (String app : apps) {
            Optional<Path> source = cfg.source(app);
            if (source.isEmpty()) {
                out.println(app + ": no checkout, skipped");
                continue;
            }
            List<String> unbuilt = Apps.unbuilt(cfg.apps().pins(), app, source.orElseThrow());
            if (!unbuilt.isEmpty()) {
                out.println(app + ": not built, skipped; missing " + String.join(", ", unbuilt));
                continue;
            }
            Result r =
                    new Score()
                            .app(
                                    source.orElseThrow(),
                                    Oracle.load(cfg.truth().resolve(app + ".json")));
            results.put(app, r);
            print(out, app, r);
        }
        return cfg.update() ? write(results, cfg.baseline()) : check(out, results, cfg.baseline());
    }

    /**
     * Where things are: the optional source root, the pins, the checkout cache, truth and baseline
     * files.
     */
    record Config(@Nullable Path sourceRoot, Apps apps, Path truth, Path baseline, boolean update) {

        /** A folder of local apps: its apps.json, truth/ and baseline.json, nothing in the repo. */
        static Config local(Path dir, boolean update) {
            return new Config(
                    null,
                    new Apps(dir.resolve("apps.json"), dir.resolve("cache")),
                    dir.resolve("truth"),
                    dir.resolve("baseline.json"),
                    update);
        }

        Optional<Path> source(String app) throws IOException, InterruptedException {
            return sourceRoot == null
                    ? apps.checkout(app)
                    : Optional.of(sourceRoot.resolve(app)).filter(Files::isDirectory);
        }
    }

    private Result app(Path source, Oracle oracle) throws IOException, InterruptedException {
        long start = System.nanoTime();
        session.warm(source);
        long buildMs = (System.nanoTime() - start) / 1_000_000;
        Map<String, Tally> verbs = new TreeMap<>();
        Tally routes = new Tally();
        Tally listeners = new Tally();
        Set<String> ourRoutes = new TreeSet<>();
        Set<String> ourListeners = new TreeSet<>();
        boolean inJavaGroup = true;
        for (String row : rows(source, Tool.ENTRY_POINTS, "", 0)) {
            if (!row.startsWith(" ") && !row.isBlank()) {
                // web screens are no Java entry points: the truth has none
                inJavaGroup = !row.startsWith("ui routes");
            }
            if (!inJavaGroup) {
                continue;
            }
            Matcher m = HEAD.matcher(row);
            String kind = m.find() ? row.strip().split(" +")[1] : "";
            // lifecycle methods run on their own but are no event or schedule: the truth has none
            if (m.find(0) && !LIFECYCLE.contains(kind)) {
                (VERBS.contains(kind) ? ourRoutes : ourListeners).add(m.group(1));
            }
        }
        // the annotation line and the method line differ by one between engine and index
        routes.add("routes", pick(oracle.routes(), ourRoutes), ourRoutes, 1);
        listeners.add("listeners", pick(oracle.listeners(), ourListeners), ourListeners, 1);
        verbs.put("routes", routes);
        verbs.put("listeners", listeners);
        verbs.put("callers", queries(source, Tool.USED_BY, oracle.callers(), oracle.tests()));
        verbs.put("calls", calls(source, oracle.calls()));
        verbs.put("request", requests(source, oracle.requests()));
        verbs.put("request-type", requestTypes(source, oracle.requestTypes()));
        return new Result(verbs, buildMs, median(askTimes));
    }

    /** One key per oracle entry: the cite the index also has (or is a line off), else the first. */
    static Set<String> pick(List<List<String>> entries, Set<String> ours) {
        Set<String> keys = new TreeSet<>();
        for (List<String> cites : entries) {
            keys.add(
                    cites.stream()
                            .filter(c -> near(ours, c))
                            .findFirst()
                            .orElseGet(() -> cites.get(0)));
        }
        return keys;
    }

    private static boolean near(Set<String> ours, String key) {
        int colon = key.lastIndexOf(':');
        int line = Integer.parseInt(key.substring(colon + 1));
        return IntStream.rangeClosed(-1, 1)
                .anyMatch(d -> ours.contains(key.substring(0, colon + 1) + (line + d)));
    }

    private Tally queries(
            Path source, Tool tool, Map<String, Set<String>> oracle, Set<String> tests)
            throws IOException, InterruptedException {
        Tally tally = new Tally();
        // both sides count one hit per using method: the call line becomes its method's start
        Methods methods = new Methods(SourceIndex.build(source, 8));
        oracle.entrySet().stream()
                .limit(MAX_QUERIES)
                .forEach(e -> {
                    Set<String> theirs = new TreeSet<>();
                    e.getValue().forEach(k -> theirs.add(methods.key(file(k), line(k))));
                    Set<String> ours = new TreeSet<>();
                    for (String row : rows(source, tool, e.getKey(), 1)) {
                        Matcher m = HEAD.matcher(row);
                        if (m.find() && !tests.contains(file(m.group(1)))) {
                            ours.add(methods.key(file(m.group(1)), line(m.group(1))));
                        }
                    }
                    tally.addNames(tool.word() + " " + e.getKey(), theirs, ours);
                });
        return tally;
    }

    /** Distinct called names against distinct called names: the row's file:line is not the key. */
    private Tally calls(Path source, Map<String, Set<String>> oracle) {
        Tally tally = new Tally();
        oracle.entrySet().stream()
                .limit(MAX_QUERIES)
                .forEach(e -> {
                    Set<String> ours = new TreeSet<>();
                    for (String row : rows(source, Tool.CALLS, e.getKey(), 1)) {
                        Matcher m = HEAD.matcher(row);
                        if (m.find()) {
                            String what =
                                    row.substring(m.end())
                                            .strip()
                                            .split("  ")[0]
                                            .replaceAll("\\([^)]*\\)", "")
                                            .replaceAll(" x\\d+$", "");
                            for (String one : what.split(", ")) {
                                ours.add(one.substring(one.lastIndexOf('.') + 1));
                            }
                        }
                    }
                    // the truth leaves constructors out
                    ours.remove("<init>");
                    tally.addNames(Tool.CALLS.word() + " " + e.getKey(), e.getValue(), ours);
                });
        return tally;
    }

    /**
     * Web call sites joined to their route, as {@code file:line VERB /path}; the key is the whole
     * row, so a site joined to the wrong route is a miss and an extra.
     */
    private static Tally requests(Path source, Set<String> oracle)
            throws IOException, InterruptedException {
        Tally tally = new Tally();
        // no truth rows: nothing is scored, and the web index is not built
        if (oracle.isEmpty()) {
            return tally;
        }
        SourceIndex index = SourceIndex.build(source, 8);
        Set<String> ours = new TreeSet<>();
        for (Join.Edge e : Join.join(index.web().requests(), index.routes())) {
            ours.add(row(e));
        }
        tally.addNames("request", oracle, ours);
        return tally;
    }

    /** Joined call sites that literally name a type: {@code file:line VERB /path Type}. */
    private static Tally requestTypes(Path source, Set<String> oracle)
            throws IOException, InterruptedException {
        Tally tally = new Tally();
        if (oracle.isEmpty()) {
            return tally;
        }
        SourceIndex index = SourceIndex.build(source, 8);
        Set<String> ours = new TreeSet<>();
        for (Join.Edge e : Join.join(index.web().requests(), index.routes())) {
            if (e.request().type() != null) {
                ours.add(typeRow(e));
            }
        }
        tally.addNames("request-type", oracle, ours);
        return tally;
    }

    static String typeRow(Join.Edge e) {
        return row(e) + "  " + e.request().type();
    }

    static String row(Join.Edge e) {
        Request q = e.request();
        return q.file() + ":" + q.line() + " " + e.route().verb() + " " + e.route().path();
    }

    private static int line(String key) {
        return Integer.parseInt(key.substring(key.lastIndexOf(':') + 1));
    }

    private static String file(String key) {
        return key.substring(0, key.lastIndexOf(':'));
    }

    /** Every row of a reply, over all its pages; each ask is timed. */
    private List<String> rows(Path source, Tool tool, String target, int depth) {
        List<String> rows = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            long start = System.nanoTime();
            String text = session.call(source, tool, target, depth, page).text();
            askTimes.add((System.nanoTime() - start) / 1_000_000);
            rows.addAll(FlatRows.of(text).lines().toList());
            if (text.lines().noneMatch(l -> l.matches(" {2}\\+\\d+ more \\(page \\d+\\)"))) {
                break;
            }
        }
        return rows;
    }

    private static long median(List<Long> times) {
        List<Long> sorted = times.stream().sorted().toList();
        return sorted.isEmpty() ? 0 : sorted.get(sorted.size() / 2);
    }

    private static void print(PrintStream out, String app, Result r) {
        out.printf("%s  build %d ms  warm ask %d ms%n", app, r.buildMs(), r.askMs());
        out.printf(
                "  %-10s %9s %7s %7s %6s %6s %6s%n",
                "verb", "precision", "recall", "total", "tp", "fp", "fn");
        r.verbs()
                .forEach((v, t) -> {
                    row(out, v, t, true);
                    t.misses.forEach(m -> out.println("      miss " + m));
                    t.extras.forEach(m -> out.println("      extra " + m));
                });
        row(out, "all", r.all(), false);
    }

    private static void row(PrintStream out, String name, Tally t, boolean group) {
        if (group && t.undefined()) {
            out.printf("  %-10s n/a  (truth has no rows; %d rows reported)%n", name, t.fp);
            return;
        }
        out.printf(
                "  %-10s %8.1f%% %6.1f%% %6.1f%% %6d %6d %6d%n",
                name, t.precision(), t.recall(), t.total(), t.tp, t.fp, t.fn);
    }

    private static Map<String, Object> json(Result r) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("buildMs", r.buildMs());
        out.put("askMs", r.askMs());
        Map<String, Object> verbs = new TreeMap<>();
        r.verbs()
                .forEach((v, t) -> {
                    Map<String, Object> g = new TreeMap<>();
                    g.put("tp", t.tp);
                    g.put("fp", t.fp);
                    g.put("fn", t.fn);
                    // null total: truth has no rows, the group is not scored
                    g.put("total", t.undefined() ? null : t.total());
                    verbs.put(v, g);
                });
        out.put("verbs", verbs);
        out.put("total", r.all().total());
        return out;
    }

    /** The baseline keeps the apps not run now: only the scored ones are replaced. */
    private static boolean write(Map<String, Result> results, Path baseline) throws IOException {
        Map<String, Object> all = new TreeMap<>(stored(baseline, new TypeRef<>() {}));
        results.forEach((app, r) -> all.put(app, json(r)));
        StringBuilder out = new StringBuilder("{\n");
        String sep = "";
        for (Map.Entry<String, Object> e : all.entrySet()) {
            out.append(sep)
                    .append("  \"")
                    .append(e.getKey())
                    .append("\": ")
                    .append(McpJsonDefaults.getMapper().writeValueAsString(e.getValue()));
            sep = ",\n";
        }
        Files.createDirectories(baseline.toAbsolutePath().getParent());
        Files.writeString(baseline, out.append("\n}\n"));
        return true;
    }

    /**
     * An app whose misses are a recorded limit (corpus/LIMITS.md) holds its own minimum in
     * floors.json beside the baseline, so it still fails when it drops below it.
     */
    private static Map<String, Floor> floors(Path baseline) throws IOException {
        return stored(baseline.resolveSibling("floors.json"), new TypeRef<>() {});
    }

    private static <T> Map<String, T> stored(Path file, TypeRef<Map<String, T>> type)
            throws IOException {
        return Files.exists(file)
                ? McpJsonDefaults.getMapper().readValue(Files.readString(file), type)
                : Map.of();
    }

    static double minTotal(Map<String, Floor> floors, String app) {
        Floor floor = floors.get(app);
        return floor == null ? MIN_TOTAL : floor.min();
    }

    private static boolean check(PrintStream out, Map<String, Result> results, Path baseline)
            throws IOException {
        Map<String, Timing> old = stored(baseline, new TypeRef<>() {});
        Map<String, Floor> floors = floors(baseline);
        int bad = 0;
        for (Map.Entry<String, Result> e : results.entrySet()) {
            Result r = e.getValue();
            Timing base = old.get(e.getKey());
            double total = r.all().total();
            double min = minTotal(floors, e.getKey());
            if (total < min) {
                bad += fail(out, e.getKey(), "total " + total + "% under " + min + "%");
            }
            if (base == null) {
                bad += fail(out, e.getKey(), "not in the baseline: run with -Dcorpus.update=true");
            } else {
                bad += slower(out, e.getKey(), "warm ask", r.askMs(), base.askMs(), ASK_FACTOR);
                bad += slower(out, e.getKey(), "build", r.buildMs(), base.buildMs(), BUILD_FACTOR);
            }
        }
        return bad == 0;
    }

    static int slower(PrintStream out, String app, String what, long now, long was, double factor) {
        boolean over = now > was * factor && now - was > NOISE_MS;
        return over
                ? fail(out, app, what + " " + now + " ms over " + factor + "x of " + was + " ms")
                : 0;
    }

    private static int fail(PrintStream out, String app, String why) {
        out.println("FAIL " + app + ": " + why);
        return 1;
    }
}
