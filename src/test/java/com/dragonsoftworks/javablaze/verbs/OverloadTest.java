package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class OverloadTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(root, "p/Post.java", "package p; public class Post {}");
        write(
                root,
                "p/Svc.java",
                "package p; public class Svc {\n"
                        + "  void read(String name) {}\n"
                        + "  void read(Post post) {}\n"
                        + "}");
        write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  Svc svc;\n"
                        + "  void a(Post post) { svc.read(post); }\n"
                        + "  void b(String s) { svc.read(s); }\n"
                        + "  void c(Object o) { svc.read(o.get()); }\n"
                        + "  void d(java.util.List<Post> l) { l.forEach(svc::read); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void callersSaysWhichOverloadDecidedByArgumentType(@TempDir Path root) throws Exception {
        String out = project(root).answer("callers Svc.read(Post)");
        assertTrue(out.contains("Use.java:3") && out.contains("overload Svc.read(Post)"), out);
        assertFalse(out.contains("Use.java:4"), out);
        assertTrue(out.contains("overload unknown"), out);
    }

    @Test
    void impactCarriesTheTag(@TempDir Path root) throws Exception {
        String out = project(root).answer("impact Svc.read(Post)");
        assertTrue(out.contains("overload Svc.read(Post)"), out);
    }
}
