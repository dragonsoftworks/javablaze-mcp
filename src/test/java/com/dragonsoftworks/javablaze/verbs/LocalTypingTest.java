package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class LocalTypingTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "p/Spec.java", "package p; public class Spec { void publish() {} }");
        Fixtures.write(root, "p/Other.java", "package p; public class Other { void publish() {} }");
        Fixtures.write(
                root,
                "p/Post.java",
                "package p; public class Post { Spec getSpec() { return null; } }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void a(Post post) { var spec = post.getSpec(); spec.publish(); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void varLocalTakesTheTypeOfItsCallInitializer(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(g.answer("used_by Spec.publish").contains("Use.java:2"));
        assertFalse(FlatRows.of(g.answer("used_by Other.publish")).contains("Use.java:2"));
    }

    @Test
    void singleStaticImportBeatsALibrarySupertype(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Utils.java",
                "package p; public class Utils { public static void check() {} }");
        Fixtures.write(
                root,
                "q/Handler.java",
                "package q; import static p.Utils.check;\n"
                        + "class Handler extends org.lib.Base { void run() { check(); } }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by Utils.check").contains("Handler.java:2"));
    }
}
