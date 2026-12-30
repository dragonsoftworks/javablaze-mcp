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
}
