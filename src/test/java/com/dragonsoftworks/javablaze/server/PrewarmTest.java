package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** The warm-root rules of the MCP server. */
class PrewarmTest {

    @TempDir Path tmp;

    private Path project(String name) throws IOException {
        Path d = Files.createDirectories(tmp.resolve(name).resolve("src"));
        Files.writeString(d.resolve("A.java"), "class A {}");
        return tmp.resolve(name);
    }

    private static McpSchema.Root root(Path p) {
        return new McpSchema.Root(p.toUri().toString(), null);
    }

    @Test
    void sdkExposesListRootsAndARootsChangedHandler() throws Exception {
        assertTrue(
                McpSyncServerExchange.class.getMethod("listRoots").getReturnType()
                        == McpSchema.ListRootsResult.class);
        assertTrue(
                McpServer.SyncSpecification.class
                        .getMethod("rootsChangeHandler", BiConsumer.class)
                        .getName()
                        .equals("rootsChangeHandler"));
    }

    @Test
    void theExplicitFolderWinsAndIsWarmedWithNoJava() throws Exception {
        List<Path> got = new ArrayList<>();
        Prewarm w = new Prewarm(got::add);
        Path empty = Files.createDirectories(tmp.resolve("empty"));
        w.explicit(empty);
        assertEquals(List.of(empty), got);
        assertEquals(empty, w.defaultRoot());
    }

    @Test
    void theFirstClientRootIsWarmedAndANewRootIsNot() throws Exception {
        List<Path> got = new ArrayList<>();
        Prewarm w = new Prewarm(got::add);
        Path a = project("a");
        Path b = project("b");
        w.roots(List.of(root(a)));
        w.roots(List.of(root(a), root(b)));
        assertEquals(List.of(a), got);
        assertEquals(a, w.defaultRoot());
    }

    @Test
    void aRootWithoutJavaIsSkipped() throws Exception {
        List<Path> got = new ArrayList<>();
        Prewarm w = new Prewarm(got::add);
        Path home = Files.createDirectories(tmp.resolve("home"));
        Files.writeString(home.resolve("notes.txt"), "x");
        w.roots(List.of(root(home)));
        assertTrue(got.isEmpty());
        assertNull(w.defaultRoot());
    }

    @Test
    void onlyTheFirstRootIsWarmed() throws Exception {
        List<Path> got = new ArrayList<>();
        Prewarm w = new Prewarm(got::add);
        w.roots(
                List.of(
                        root(project("a")),
                        root(project("b")),
                        root(project("c")),
                        root(project("d"))));
        assertEquals(List.of(got.get(0)), got);
        assertEquals(1, got.size());
    }

    @Test
    void theWorkingDirectoryIsTheLastResortAndOnlyWhenNothingWasWarmed() throws Exception {
        List<Path> got = new ArrayList<>();
        Prewarm w = new Prewarm(got::add);
        Path cwd = project("cwd");
        w.fallback(cwd);
        assertEquals(List.of(cwd), got);
        Prewarm w2 = new Prewarm(got::add);
        w2.roots(List.of(root(project("r"))));
        w2.fallback(project("cwd2"));
        assertEquals(2, got.size());
    }

    @Test
    void aBadUriIsSkipped() throws Exception {
        List<Path> got = new ArrayList<>();
        Prewarm w = new Prewarm(got::add);
        w.roots(List.of(new McpSchema.Root("::bad", null), root(project("a"))));
        assertEquals(1, w.warmed().size());
    }
}
