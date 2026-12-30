package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class TestMemberRowsTest {

    private static Grammar grammar(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Section.java",
                "package p; public enum Section { FAQ, HOME, UNUSED }");
        Fixtures.write(
                root,
                "src/main/java/p/Holder.java",
                "package p; @lombok.Getter public class Holder { private int size; private int"
                        + " idle; }");
        Fixtures.write(
                root,
                "src/main/java/p/Main.java",
                "package p; class Main { Section s() { return Section.FAQ; } int n(Holder h) {"
                        + " return h.getSize(); } }");
        Fixtures.write(
                root,
                "src/test/java/p/MainTest.java",
                "package p; import static p.Section.HOME;\n"
                    + "class MainTest {\n"
                    + "  void direct() { Section s = Section.FAQ; }\n"
                    + "  void sw(Section s) { switch (s) { case FAQ: break; default: break; } }\n"
                    + "  void stat() { Object o = HOME; }\n"
                    + "  int arrow(Section s) { return switch (s) { case FAQ -> 1; default -> 0; };"
                    + " }\n"
                    + "  void getter(Holder h) { h.getSize(); }\n"
                    + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void constantReadInTestClassIsATestRow(@TempDir Path root) throws Exception {
        String r = FlatRows.of(grammar(root).answer("used_by Section.FAQ"));
        assertTrue(r.contains("MainTest.java:3") && r.contains("test"), r);
        assertTrue(r.contains("MainTest.java:4"), r);
        assertTrue(r.contains("MainTest.java:6"), r);
    }

    @Test
    void staticImportedConstantIsATestRow(@TempDir Path root) throws Exception {
        String r = FlatRows.of(grammar(root).answer("used_by Section.HOME"));
        assertTrue(r.contains("MainTest.java:5"), r);
    }

    @Test
    void fieldReachedThroughGeneratedGetterIsATestRow(@TempDir Path root) throws Exception {
        String r = FlatRows.of(grammar(root).answer("used_by Holder.size"));
        assertTrue(r.contains("MainTest.java:7"), r);
    }

    @Test
    void unusedConstantHasNoTestRow(@TempDir Path root) throws Exception {
        String r = FlatRows.of(grammar(root).answer("used_by Section.UNUSED"));
        assertFalse(r.contains("MainTest"), r);
        assertFalse(r.contains("[test]"), r);
    }
}
