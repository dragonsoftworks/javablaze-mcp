package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class NotIndexedTest {

    private static void write(Path root, String rel, byte[] bytes) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.write(p, bytes);
    }

    private static void ok(Path root) throws Exception {
        write(root, "p/Ok.java", "package p; class Ok { void a() {} }".getBytes());
    }

    @Test
    void unreadableFileIsCountedAndOthersStay(@TempDir Path root) throws Exception {
        ok(root);
        write(root, "p/Bad.java", new byte[] {(byte) 0xFF, (byte) 0xFE, (byte) 0xFF});
        String out = new Grammar(SourceIndex.build(root, 2)).answer("overview");
        assertTrue(
                out.contains("files not indexed: 1 (e.g. p/Bad.java MalformedInputException)"),
                out);
        assertTrue(out.contains("1 files"), out);
    }

    @Test
    void cleanProjectHasNoLine(@TempDir Path root) throws Exception {
        ok(root);
        String out = new Grammar(SourceIndex.build(root, 2)).answer("overview");
        assertFalse(out.contains("not indexed"), out);
    }
}
