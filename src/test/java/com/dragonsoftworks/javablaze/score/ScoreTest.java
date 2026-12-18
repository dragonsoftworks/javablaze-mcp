package com.dragonsoftworks.javablaze.score;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.Request;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

class ScoreTest {

    @TempDir Path dir;

    @Test
    void tallyCountsHitsExtrasAndMisses() {
        Tally t = new Tally();
        t.add("q", Set.of("A.java:1", "A.java:2"), Set.of("A.java:1", "A.java:9"), 0);
        assertEquals(1, t.tp);
        assertEquals(1, t.fp);
        assertEquals(1, t.fn);
        assertEquals(50.0, t.total());
        assertEquals(List.of("q A.java:2"), t.misses);
    }

    @Test
    void aRowAToleranceLinesOffStillMatches() {
        Tally t = new Tally();
        t.add("q", Set.of("A.java:10"), Set.of("A.java:11"), 1);
        assertEquals(1, t.tp);
        assertEquals(0, t.fp);
    }

    @Test
    void nothingAskedIsFullMarks() {
        assertEquals(100.0, new Tally().total());
    }

    @Test
    void aGroupWithNoTruthRowsIsNotScored() {
        Tally none = new Tally();
        none.add("q", Set.of(), Set.of("A.java:1", "A.java:2"), 0);
        Tally some = new Tally();
        some.add("q", Set.of("B.java:1"), Set.of("B.java:1"), 0);
        assertTrue(none.undefined());
        Score.Result r = new Score.Result(Map.of("listeners", none, "routes", some), 0, 0);
        assertEquals(100.0, r.all().total());
        assertEquals(0, r.all().fp);
    }

    @Test
    void pickPrefersTheCiteTheIndexHas() {
        Set<String> keys =
                Score.pick(List.of(List.of("A.java:3", "A.java:50")), Set.of("A.java:50"));
        assertEquals(Set.of("A.java:50"), keys);
    }

    @Test
    void oracleReadsEngineRowsSavesAndLoadsThem() throws Exception {
        Path index = Files.createDirectories(dir.resolve("run/index"));
        Path graph = Files.createDirectories(dir.resolve("run/graph"));
        Files.writeString(
                index.resolve("files.ndjson"),
                "{\"path\":\"T.java\",\"test\":true}\n{\"path\":\"A.java\",\"test\":false}\n");
        Files.writeString(index.resolve("members.ndjson"), "{\"owner\":\"p.Dao\"}\n");
        String target = "p.Dao#find(int)";
        String caller = "p.Svc#run()";
        Files.writeString(
                index.resolve("calls.ndjson"),
                row("A.java", 5, "java", caller, target)
                        + row("A.java", 6, "unresolved", caller, target)
                        + row("T.java", 7, "java", caller, target));
        Files.writeString(
                graph.resolve("nodes.ndjson"),
                "{\"kind\":\"entry\",\"sub\":\"http\",\"name\":\"GET /x\",\"cites\":[\"A.java:3\"],\"confidence\":\"resolved\"}\n"
                        + "{\"kind\":\"entry\",\"sub\":\"http\",\"name\":\"GET /y\",\"cites\":[\"A.java:4\"],\"confidence\":\"unknown\"}\n");
        Files.writeString(
                graph.resolve("edges.ndjson"),
                "{\"kind\":\"consumes\",\"from\":\"a/topic:event:E\",\"sites\":[{\"cites\":[\"A.java:8\"]}]}\n");
        Oracle o = Oracle.read(dir.resolve("run"));
        assertEquals(List.of(List.of("A.java:3")), o.routes());
        assertEquals(List.of(List.of("A.java:8")), o.listeners());
        assertEquals(Set.of("T.java"), o.tests());
        // only the sampled keys are kept: whichever are, their sites are the resolved, non-test one
        o.callers().values().forEach(s -> assertEquals(Set.of("A.java:5"), s));
        o.calls().values().forEach(s -> assertEquals(Set.of("A.java:5"), s));
        Path file = dir.resolve("truth/app.json");
        o.save(file);
        assertEquals(o, Oracle.load(file));
    }

    @Test
    void requestRowsKeepTheSiteVerbAndPathAndRoundTrip() throws Exception {
        Route route = new Route("GET", "/api/x", "A.java", 3, "h", "A");
        Join.Edge edge = new Join.Edge(new Request("GET", "/api/x", "ui/a.ts", 9, "f"), route);
        assertEquals("ui/a.ts:9 GET /api/x", Score.row(edge));
        Oracle o =
                new Oracle(
                        List.of(),
                        List.of(),
                        Map.of(),
                        Map.of(),
                        Set.of(),
                        Set.of("ui/a.ts:9 GET /api/x"));
        Path file = dir.resolve("truth/req.json");
        o.save(file);
        assertEquals(o, Oracle.load(file));
        Tally t = new Tally();
        t.addNames("request", o.requests(), Set.of("ui/a.ts:9 GET /api/y"));
        assertEquals(1, t.fn);
        assertEquals(1, t.fp);
    }

    @Test
    void requestTypeRowsNameTheTypeAndRoundTrip() throws Exception {
        Route route = new Route("GET", "/api/x", "A.java", 3, "h", "A");
        Join.Edge edge =
                new Join.Edge(new Request("GET", "/api/x", "ui/a.ts", 9, "f", "Order"), route);
        assertEquals("ui/a.ts:9 GET /api/x  Order", Score.typeRow(edge));
        Oracle o =
                new Oracle(
                        List.of(),
                        List.of(),
                        Map.of(),
                        Map.of(),
                        Set.of(),
                        Set.of(),
                        Set.of("ui/a.ts:9 GET /api/x  Order"));
        Path file = dir.resolve("truth/types.json");
        o.save(file);
        assertEquals(o, Oracle.load(file));
    }

    private static String row(String file, int line, String origin, String method, String target) {
        return "{\"origin\":\""
                + origin
                + "\",\"kind\":\"call\",\"file\":\""
                + file
                + "\",\"line\":"
                + line
                + ",\"method\":\""
                + method
                + "\",\"targets\":[{\"id\":\""
                + target
                + "\"}]}\n";
    }

    @Test
    @SuppressWarnings("PMD.CloseResource")
    void timingGrowthPastTheFactorAndTheNoiseFails() {
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream saved = System.err;
        try (PrintStream capture = new PrintStream(err)) {
            System.setErr(capture);
            assertEquals(1, Score.slower("a", "build", 1000, 500, 1.5));
            assertEquals(0, Score.slower("a", "build", 700, 500, 1.5));
            assertEquals(0, Score.slower("a", "warm ask", 9, 3, 2.0));
        } finally {
            System.setErr(saved);
        }
        assertTrue(
                err.toString().contains("FAIL a: build 1000 ms over 1.5x of 500 ms"),
                err.toString());
    }

    @Test
    void anAppIsCheckedOutAtItsPinAndTheCacheStaysBounded() throws Exception {
        Path remote = Files.createDirectories(dir.resolve("remote"));
        Files.writeString(remote.resolve("A.java"), "class A {}");
        run(remote, "init", "-q");
        run(remote, "add", ".");
        run(remote, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "x");
        String commit = run(remote, "rev-parse", "HEAD");
        Path pins = dir.resolve("apps.json");
        Files.writeString(
                pins,
                "[{\"name\":\"app\",\"remote\":\"" + remote + "\",\"commit\":\"" + commit + "\"}]");
        Path cache = dir.resolve("cache");
        Apps apps = new Apps(pins, cache);
        Path checkout = apps.checkout("app").orElseThrow();
        assertTrue(Files.exists(checkout.resolve("A.java")));
        Files.createDirectories(cache.resolve("dead-1"));
        for (int i = 0; i < Apps.KEEP + 2; i++) {
            Files.createFile(Files.createDirectories(cache.resolve("old" + i)).resolve(".done"));
        }
        assertTrue(apps.checkout("app").isPresent());
        try (var left = Files.list(cache)) {
            assertEquals(Apps.KEEP, left.count());
        }
        assertTrue(apps.checkout("missing").isEmpty());
    }

    @Test
    void theUsedCheckoutSurvivesCleaningWhenTiedOrOldest() throws Exception {
        Path remote = Files.createDirectories(dir.resolve("remote"));
        Files.writeString(remote.resolve("A.java"), "class A {}");
        run(remote, "init", "-q");
        run(remote, "add", ".");
        run(remote, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "x");
        String commit = run(remote, "rev-parse", "HEAD");
        Path pins = dir.resolve("apps.json");
        Files.writeString(
                pins,
                "[{\"name\":\"app\",\"remote\":\"" + remote + "\",\"commit\":\"" + commit + "\"}]");
        Path cache = dir.resolve("cache");
        Apps apps = new Apps(pins, cache);
        Path checkout = apps.checkout("app").orElseThrow();
        for (long age : new long[] {0, 100_000}) {
            // age 0: every dir ties with the used one; age 100000: the used one is the oldest
            FileTime base =
                    FileTime.fromMillis(1_700_000_000_000L);
            for (int i = 0; i < Apps.KEEP + 2; i++) {
                Path old = cache.resolve("old" + i);
                Files.deleteIfExists(old.resolve(".done"));
                Files.createFile(Files.createDirectories(old).resolve(".done"));
                Files.setLastModifiedTime(old, base);
            }
            Files.setLastModifiedTime(
                    checkout, FileTime.fromMillis(base.toMillis() - age));
            Files.createFile(checkout.resolve("marker" + age));
            Files.setLastModifiedTime(
                    checkout, FileTime.fromMillis(base.toMillis() - age));
            assertEquals(checkout, apps.checkout("app").orElseThrow());
            assertTrue(Files.exists(checkout.resolve("marker" + age)));
            try (var left = Files.list(cache)) {
                assertEquals(Apps.KEEP, left.count());
            }
        }
    }

    @Test
    void aLocalAppScoresWithTruthAndBaselineInItsOwnFolder() throws Exception {
        Path app = Path.of("src/test/resources/fixtures/local-app").toAbsolutePath();
        Files.writeString(
                dir.resolve("apps.json"), "[{\"name\":\"tiny\",\"source\":\"" + app + "\"}]");
        Path run = Files.createDirectories(dir.resolve("run"));
        Files.createDirectories(run.resolve("index"));
        Files.createDirectories(run.resolve("graph"));
        for (String f :
                List.of(
                        "index/files",
                        "index/members",
                        "index/calls",
                        "graph/nodes",
                        "graph/edges")) {
            Files.writeString(run.resolve(f + ".ndjson"), "");
        }
        Oracle.read(run).save(Files.createDirectories(dir.resolve("truth")).resolve("tiny.json"));
        Score.Config cfg = Score.Config.local(dir, true);
        assertEquals(List.of("tiny"), Apps.names(dir.resolve("apps.json")));
        assertTrue(Score.run(List.of("tiny"), cfg));
        assertTrue(Files.readString(dir.resolve("baseline.json")).contains("tiny"));
        assertTrue(Score.run(List.of("tiny"), Score.Config.local(dir, false)));
    }

    private static String run(Path in, String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("git"));
        cmd.addAll(List.of(args));
        Path log = Files.createTempFile("git-out", ".txt");
        try {
            int code =
                    new ProcessBuilder(cmd)
                            .directory(in.toFile())
                            .redirectErrorStream(true)
                            .redirectOutput(log.toFile())
                            .start()
                            .waitFor();
            String out = Files.readString(log).strip();
            assertEquals(0, code, out);
            return out;
        } finally {
            Files.delete(log);
        }
    }
}
