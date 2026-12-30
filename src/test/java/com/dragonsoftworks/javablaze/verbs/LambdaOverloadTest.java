package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** The overload a lambda or a method reference picks by its shape. */
class LambdaOverloadTest {

    private static List<String> calls(Path root, String body, String... overloads)
            throws Exception {
        Fixtures.write(
                root,
                "p/Exec.java",
                """
                package p;
                import java.util.List;
                import java.util.concurrent.Callable;
                import java.util.function.Consumer;
                import java.util.function.Function;
                import org.vendor.Handler;
                class Exec {
                  int count() { return 1; }
                  void work() {}
                """
                        + String.join("\n", overloads)
                        + "\n  void go(List<String> l) { int n = 0;\n"
                        + body
                        + "\n  }\n}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        return g.answer("calls Exec.go")
                .lines()
                .filter(line -> line.contains("Exec.on("))
                .map(line -> line.substring(line.indexOf("Exec.on(")))
                .toList();
    }

    private static final String RUN = "void on(Runnable r) {}";
    private static final String CALL = "<T> T on(Callable<T> c) { return null; }";
    private static final String TEXT = "void on(String s) {}";

    @Test
    void aBodyThatOnlyThrowsGoesToTheOneThatGivesBack(@TempDir Path root) throws Exception {
        assertEquals(
                List.of("Exec.on(Callable)"),
                calls(root, "on(() -> { throw new IllegalStateException(); });", RUN, CALL));
    }

    @Test
    void aBlockWithoutAValueRuns(@TempDir Path root) throws Exception {
        assertEquals(
                List.of("Exec.on(Runnable)"),
                calls(root, "on(() -> { if (n > 1) { return; } work(); });", CALL, RUN));
    }

    @Test
    void aBlockWhoseBranchesGiveBackIsCalled(@TempDir Path root) throws Exception {
        assertEquals(
                List.of("Exec.on(Callable)"),
                calls(
                        root,
                        "on(() -> { try { return count(); } finally { work(); } });",
                        RUN,
                        CALL));
    }

    @Test
    void aCallThatGivesNothingBackRuns(@TempDir Path root) throws Exception {
        assertEquals(List.of("Exec.on(Runnable)"), calls(root, "on(() -> work());", CALL, RUN));
        assertEquals(List.of("Exec.on(Runnable)"), calls(root, "on(this::work);", CALL, RUN));
    }

    @Test
    void aCallThatGivesBackIsCalled(@TempDir Path root) throws Exception {
        assertEquals(List.of("Exec.on(Callable)"), calls(root, "on(() -> l.size());", RUN, CALL));
        assertEquals(List.of("Exec.on(Callable)"), calls(root, "on(this::count);", RUN, CALL));
    }

    @Test
    void aValueWithoutAStatementIsNoRunnable(@TempDir Path root) throws Exception {
        assertEquals(List.of("Exec.on(Callable)"), calls(root, "on(() -> n + 1);", RUN, CALL));
    }

    @Test
    void onlyAnInterfaceTakesALambdaOrAReference(@TempDir Path root) throws Exception {
        assertEquals(List.of("Exec.on(Runnable)"), calls(root, "on(this::count);", TEXT, RUN));
        assertEquals(List.of("Exec.on(Runnable)"), calls(root, "on(() -> count());", TEXT, RUN));
    }

    @Test
    void anUnknownLibraryInterfaceMayTakeIt(@TempDir Path root) throws Exception {
        assertEquals(
                List.of("Exec.on(Handler)"),
                calls(root, "on(x -> x.foo());", TEXT, "void on(Handler h) {}"));
    }

    @Test
    void untypedParametersLeaveBodyExpressionsOpen(@TempDir Path root) throws Exception {
        String take = "void on(Consumer<String> c) {}";
        String map = "<T> T on(Function<String, T> f) { return null; }";
        assertEquals(
                List.of("Exec.on(Consumer)"),
                calls(root, "on(s -> { System.out.println(s); });", map, take));
        assertEquals(
                List.of("Exec.on(Function)"),
                calls(root, "on(s -> { return s.length(); });", take, map));
        assertEquals(
                List.of("Exec.on(Function)"),
                calls(root, "on((String s) -> s.length());", take, map));
    }
}
