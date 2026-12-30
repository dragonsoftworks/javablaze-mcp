package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;

class MainTest {

    @Test
    void theFlagsOfAskStandInAnyOrder(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("Shop.java"), "class Shop {}");
        String dir = root.toString();
        for (List<String> args :
                List.of(
                        List.of("ask", "--source", dir, "search Shop"),
                        List.of("ask", "search Shop", "--source", dir),
                        List.of("ask", "--timing", "--source", dir, "search Shop"),
                        List.of("ask", "--source", "--timing", dir, "search Shop"))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertEquals(OptionalInt.of(0), run(args, out), args.toString());
            assertTrue(out.toString(StandardCharsets.UTF_8).contains("Shop.java:1  Shop"));
        }
    }

    @Test
    void anAskWithoutARootOrAQuestionShowsTheUsage() {
        for (List<String> args :
                List.of(
                        List.of("ask", "search Shop"),
                        List.of("ask", "--source", "."),
                        List.of("ask", "a", "b", "--source"))) {
            assertEquals(OptionalInt.of(2), run(args, new ByteArrayOutputStream()));
        }
    }

    private static OptionalInt run(List<String> args, ByteArrayOutputStream out) {
        PrintStream err =
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        return Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8), err);
    }
}
