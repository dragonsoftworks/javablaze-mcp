package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class AnonymousMemberTest {

    @Test
    void anonymousMembersAnswerUnderTheEnclosingType(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Tr.java", "package p; public interface Tr { void go(); }");
        Fixtures.write(
                root,
                "p/Owner.java",
                "package p; public class Owner {\n"
                        + "  Tr t = new Tr() {\n"
                        + "    public void go() { helper(); }\n"
                        + "    void helper() {}\n"
                        + "  };\n"
                        + "}");
        String r = new Grammar(SourceIndex.build(root, 2)).answer("used_by Owner.helper");
        assertFalse(r.contains("Not found"), r);
        assertTrue(r.contains("Owner.java:3"), r);
    }

    @Test
    void anOuterMethodHidesAnAnonymousMethodOfTheSameName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Outer.java",
                "package p;\n"
                        + "public class Outer {\n"
                        + "  void run() {}\n"
                        + "  void go() {\n"
                        + "    Runnable r = new Runnable() {\n"
                        + "      public void run() {}\n"
                        + "    };\n"
                        + "    r.run();\n"
                        + "  }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String calls = g.answer("calls Outer.run");
        assertTrue(calls.contains("calls (0)"), calls);
        assertFalse(calls.contains("<anon"), calls);
        String used = g.answer("used_by Outer.run");
        assertTrue(used.contains("used_by (0)"), used);
        assertFalse(used.contains("<anon"), used);
    }
}
