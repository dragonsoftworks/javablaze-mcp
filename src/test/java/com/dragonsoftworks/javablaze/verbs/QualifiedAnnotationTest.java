package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class QualifiedAnnotationTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(
                root,
                "p/Ids.java",
                "package p; public class Ids { public static long next() { return 1; } }");
        write(root, "p/OrderEvent.java", "package p; public class OrderEvent {}");
        write(
                root,
                "p/Billing.java",
                "package p; class Billing {\n"
                        + "  @java.lang.Deprecated\n"
                        + "  long invoice() { return Ids.next(); }\n"
                        + "  @q.Marker(OrderEvent.class)\n"
                        + "  void onOrder(OrderEvent e) {}\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void qualifiedAnnotationDoesNotDropTheFile(@TempDir Path root) throws Exception {
        String out = project(root).answer("callers Ids.next()");
        assertTrue(out.contains("p/Billing.java:3 calls Billing.invoice"), out);
    }

    @Test
    void qualifiedNonListenerAnnotationIsNotAListener(@TempDir Path root) throws Exception {
        String out = project(root).answer("impact OrderEvent");
        assertFalse(out.contains("Billing.onOrder") && out.contains("listens"), out);
    }
}
