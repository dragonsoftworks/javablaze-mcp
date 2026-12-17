package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class LombokBuilderTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Item.java",
                "package p; @lombok.Builder(toBuilder = true) public class Item {\n"
                        + "  String name; int size; }");
        Fixtures.write(
                root,
                "p/Plain.java",
                "package p; @lombok.Builder public class Plain { String name; }");
        Fixtures.write(
                root,
                "p/Own.java",
                "package p; @lombok.Builder public class Own {\n"
                        + "  String name;\n"
                        + "  public static class OwnBuilder { public OwnBuilder name(String n) {"
                        + " return this; } } }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  Item a() { return Item.builder().name(\"x\").size(1).build(); }\n"
                        + "  Item b(Item i) { return i.toBuilder().build(); }\n"
                        + "  Plain c() { return Plain.builder().name(\"y\").build(); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void builderChainResolvesToTheGeneratedBuilderType(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String build = g.answer("callers ItemBuilder.build");
        assertTrue(build.contains("Use.java:2") && build.contains("Use.java:3"), build);
        assertFalse(build.contains("Use.java:4"), build);
        assertTrue(g.answer("callers ItemBuilder.size").contains("Use.java:2"));
        assertTrue(g.answer("callers Item.toBuilder").contains("Use.java:3"));
        assertTrue(g.answer("callers Item.builder").contains("Use.java:2"));
    }

    @Test
    void aDeclaredBuilderClassIsNotDuplicated(@TempDir Path root) throws Exception {
        String out = project(root).answer("callers OwnBuilder.name");
        assertFalse(out.contains("Not found"), out);
    }
}
