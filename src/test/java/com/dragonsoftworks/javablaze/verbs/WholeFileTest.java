package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** A path gives {@code source} the file as an editor needs it. */
class WholeFileTest {

    private static final String SPEC =
            "import { add } from './row';\n"
                    + "describe('add', () => {\n"
                    + "  it('adds', () => add(1));\n"
                    + "});\n";

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, ".gitignore", "Made.java\n");
        Fixtures.write(
                root, "a/p/Small.java", "package p;\n\nimport java.util.List;\n\nclass Small {}\n");
        Fixtures.write(root, "a/p/Made.java", "package p;\nclass Made {}\n");
        Fixtures.write(
                root,
                "a/p/Big.java",
                "package p;\n\nimport java.util.List;\n\nclass Big {\n"
                        + "  int a;\n".repeat(200)
                        + "}\n");
        Fixtures.write(
                root,
                "a/p/Huge.java",
                "package p;\nclass Huge {\n" + "  int a;\n".repeat(900) + "}\n");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/src/row.ts", "export const add = (n: number) => n + 1;\n");
        Fixtures.write(root, "web/src/row.spec.ts", SPEC);
        Fixtures.write(
                root,
                "web/src/helped.spec.ts",
                "function help() {\n  return 1;\n}\n" + "// line\n".repeat(300));
        Fixtures.write(root, "web/src/empty.spec.ts", "");
        Fixtures.write(root, "web/src/long.spec.ts", "// line\n".repeat(900));
        new ProcessBuilder("git", "init", "-q").directory(root.toFile()).start().waitFor();
        return new Grammar(SourceIndex.build(root, 1));
    }

    @Test
    void aFileOfUpToTwoHundredLinesIsGivenWhole(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String small = g.answer("source a/p/Small.java");
        assertEquals(
                "a/p/Small.java:1-5\n"
                        + "1: package p;\n"
                        + "2:\n"
                        + "3: import java.util.List;\n"
                        + "4:\n"
                        + "5: class Small {}\n",
                small);
        assertEquals(small, g.answer("source Small.java"));
        assertTrue(g.answer("source row.ts").startsWith("web/src/row.ts:1-1\n1: export const add"));
    }

    @Test
    void aLongFileOrTypeEndsWithTheCallForItsCode(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String big = g.answer("source p/Big.java");
        assertFalse(big.contains("6:   int a;"), big);
        assertTrue(big.endsWith("all code: source a/p/Big.java:1-206\n"), big);
        assertTrue(g.answer("source Big").endsWith("all code: source a/p/Big.java:5-206\n"));
        String huge = g.answer("source Huge.java");
        assertTrue(huge.endsWith("903 lines, the first 800: source a/p/Huge.java:1-800\n"), huge);
        String all = g.answer("source a/p/Big.java:1-206");
        assertTrue(all.startsWith("a/p/Big.java:1-206\n1: package p;\n"), all);
        assertTrue(all.endsWith("206: }\n"), all);
    }

    @Test
    void aSpecFileIsReadByItsPathAndLines(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String whole = "web/src/row.spec.ts:1-4\n1: import { add } from './row';\n";
        assertTrue(g.answer("source web/src/row.spec.ts").startsWith(whole));
        assertTrue(g.answer("source row.spec.ts").startsWith(whole));
        assertEquals(
                "web/src/row.spec.ts:3-3\n3:   it('adds', () => add(1));\n",
                g.answer("source web/src/row.spec.ts:3"));
        assertTrue(g.answer("source helped.spec.ts").endsWith("\n303: // line\n"));
        String rest = g.answer("source web/src/long.spec.ts");
        assertEquals("web/src/empty.spec.ts has 0 lines\n", g.answer("source empty.spec.ts"));
        assertTrue(rest.contains("\n400: // line\n"), rest);
        assertTrue(
                rest.endsWith("900 lines, the next: source web/src/long.spec.ts:401-900\n"), rest);
    }

    @Test
    void aCodeFileTheIndexLeavesOutIsReadByItsPath(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals(
                "a/p/Made.java:1-2\n1: package p;\n2: class Made {}\n",
                g.answer("source a/p/Made.java"));
        assertEquals("a/p/Made.java:2-2\n2: class Made {}\n", g.answer("source a/p/Made.java:2"));
        assertTrue(g.answer("used_by a/p/Made.java").startsWith("Not found"));
    }

    @Test
    void nothingOutsideTheProjectIsRead(@TempDir Path dir) throws Exception {
        Path root = Files.createDirectory(dir.resolve("project"));
        Fixtures.write(dir, "Out.java", "class Out {}\n");
        Grammar g = project(root);
        Files.createSymbolicLink(root.resolve("a/Link.java"), dir.resolve("Out.java"));
        Files.createSymbolicLink(root.resolve("linked"), dir);
        for (String path :
                new String[] {"../Out.java", "a/Link.java", "linked/Out.java", dir + "/Out.java"}) {
            String reply = g.answer("source " + path);
            assertFalse(reply.contains("class Out"), path);
            assertFalse(reply.contains("on disk without an outline"), reply);
            assertFalse(g.answer("source " + path + ":1").contains("class Out"), path);
        }
    }

    @Test
    void latin1BytesAreTextAndNulBytesAreNot(@TempDir Path root) throws Exception {
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        Files.createDirectories(root.resolve("a/p"));
        Files.write(
                root.resolve("a/p/Latin.java"),
                "package p;\n// café\nclass Latin {}\n".getBytes(StandardCharsets.ISO_8859_1));
        Files.createDirectories(root.resolve("dist"));
        Files.write(root.resolve("dist/blob.js"), new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 1, 2});
        String latin = g.answer("source a/p/Latin.java");
        assertTrue(latin.contains("1: package p;") && latin.contains("2: // café"), latin);
        assertTrue(g.answer("source a/p/Latin.java:2").contains("café"));
        assertEquals("dist/blob.js is not text\n", g.answer("source dist/blob.js"));
        assertEquals("dist/blob.js is not text\n", g.answer("source dist/blob.js:1"));
    }

    @Test
    void aLongLineIsCutAndARepliesCharactersAreLimited(@TempDir Path root) throws Exception {
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        Fixtures.write(root, "dist/bundle.min.js", "var a=1;".repeat(30000));
        Fixtures.write(root, "dist/many.js", ("var x = '" + "a".repeat(200) + "';\n").repeat(500));
        Fixtures.write(root, "dist/classes.js", "var c = '" + "flex ".repeat(200) + "';\n");
        assertFalse(g.answer("source dist/classes.js").contains("cut"));
        String one = g.answer("source dist/bundle.min.js");
        assertTrue(one.length() <= Source.REPLY_CHARS, "length " + one.length());
        assertTrue(one.contains("cut"), one);
        assertTrue(one.startsWith("dist/bundle.min.js:1-1\n1: var a=1;"), one);
        String many = g.answer("source dist/many.js");
        assertTrue(many.length() <= Source.REPLY_CHARS, "length " + many.length());
        assertTrue(many.contains("reply cut"), many.substring(many.length() - 80));
        assertTrue(
                many.contains("ask for the lines after these"), many.substring(many.length() - 80));
    }
}
