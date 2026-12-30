package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

class BrokenSourceTest {

    @Test
    void aBrokenFileLeavesTheOtherFilesCounted(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("Good.java"), "class Good { void run() {} }");
        Files.writeString(
                root.resolve("Cut.java"),
                "class Cut { @GetMapping(\"/a\") void a( { String s = \"");
        Files.write(
                root.resolve("Latin.java"),
                "class Latin { String s = \"é\"; }".getBytes(StandardCharsets.ISO_8859_1));

        SourceIndex index = SourceIndex.build(root, 1);

        assertEquals(1, index.types("Good").size());
        assertEquals(1, index.methods("run").size());
        assertEquals(0, index.types("Latin").size());
    }

    @Test
    void aByteOrderMarkHidesNothing(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("Paths.java"), "class Paths { static final String A = \"/a\"; }");
        Files.writeString(
                root.resolve("Marked.java"),
                "\uFEFFimport org.springframework.web.bind.annotation.*;\n"
                        + "@RestController class Marked { @GetMapping(Paths.A) void get() {} }");
        Files.createDirectories(root.resolve("web/src"));
        Files.writeString(root.resolve("web/package.json"), "\uFEFF{}");
        Files.writeString(
                root.resolve("web/src/api.ts"), "\uFEFFexport const load = () => fetch('/a');");

        SourceIndex index = SourceIndex.build(root, 1);

        assertEquals(1, index.types("Marked").size());
        assertEquals(1, index.routes.size());
        assertEquals(1, index.web().requests().size());
    }
}
