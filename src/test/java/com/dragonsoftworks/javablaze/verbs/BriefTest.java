package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class BriefTest {

    private static final String SRC = "src/main/java/p/";

    private static Grammar project(Path root) throws Exception {
        StringBuilder big = new StringBuilder("package p;\n\npublic class Big {\n");
        big.append("    private int count;\n\n");
        big.append("    void one() {\n        count++;\n        two();\n    }\n\n");
        big.append("    void two() {}\n");
        for (int i = 0; i < 60; i++) {
            big.append("    void filler").append(i).append("() {}\n");
        }
        big.append("}\n");
        Fixtures.write(root, SRC + "Big.java", big.toString());
        Fixtures.write(
                root,
                SRC + "Small.java",
                "package p;\n\npublic class Small {\n    void go() {}\n}\n");
        Fixtures.write(root, "src/main/java/a/Twin.java", "package a; public class Twin {}");
        Fixtures.write(root, "src/main/java/b/Twin.java", "package b; public class Twin {}");
        Fixtures.write(
                root,
                "src/main/java/a/Pair.java",
                "package a; public class Pair { void run() {} }");
        Fixtures.write(
                root,
                "src/main/java/b/Pair.java",
                "package b; public class Pair { void run() {} }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static int count(String text, String part) {
        return (text.length() - text.replace(part, "").length()) / part.length();
    }

    @Test
    void theFirstLineSaysTargetsAndCodeLines(@TempDir Path root) throws Exception {
        String r = project(root).answer("brief Big.{one,two}");
        assertTrue(r.startsWith("brief: 2 targets, 5 code lines\n## code\n"), r);
    }

    @Test
    void codeIsShownOnce(@TempDir Path root) throws Exception {
        String r = project(root).answer("brief Small.go, Small, src/main/java/p/Small.java:4");
        assertEquals(1, count(r, "void go() {}"), r);
    }

    @Test
    void aLongTypeAndAFileAreOutlines(@TempDir Path root) throws Exception {
        String r = project(root).answer("brief Big, Big.one, " + SRC + "Small.java");
        assertTrue(r.contains("two()") && !r.contains("void two()"), r);
        assertEquals(0, count(r, "one(): void"), r);
        assertEquals(1, count(r, "void one()"), r);
        assertTrue(r.contains("go(): void"), r);
    }

    @Test
    void problemsAreAllThatIsSaid(@TempDir Path root) throws Exception {
        Grammar.Briefed r =
                project(root).brief("brief Big.one, Twin, Pair.run, Nothing").orElseThrow();
        assertTrue(r.failed(), r.text());
        assertTrue(r.text().contains("2 types are named Twin"), r.text());
        assertTrue(r.text().contains("Pair.run names several types or files"), r.text());
        assertTrue(r.text().contains("Not found: Nothing"), r.text());
        assertFalse(r.text().contains("## code"), r.text());
    }

    @Test
    void whatNoLongerFitsIsNamed(@TempDir Path root) throws Exception {
        String body = "        int a = 0;\n".repeat(1600);
        Fixtures.write(
                root,
                SRC + "Huge.java",
                "package p;\npublic class Huge {\n    void run() {\n" + body + "    }\n}\n");
        String r = project(root).answer("brief Huge.run");
        assertTrue(r.contains("[not shown: 1602 lines]"), r);
    }

    @Test
    void theOtherQuestionsAreNoBrief(@TempDir Path root) throws Exception {
        assertTrue(project(root).brief("source Small").isEmpty());
    }
}
