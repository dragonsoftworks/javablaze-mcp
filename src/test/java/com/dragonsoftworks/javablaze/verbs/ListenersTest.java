package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class ListenersTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(root, "p/SharedEvent.java", "package p; public @interface SharedEvent {}");
        write(
                root,
                "p/PostEvent.java",
                "package p; public abstract class PostEvent extends ApplicationEvent {}");
        write(
                root,
                "p/PostUpdatedEvent.java",
                "package p; @SharedEvent public class PostUpdatedEvent extends PostEvent {}");
        write(
                root,
                "p/OtherEvent.java",
                "package p; public class OtherEvent extends ApplicationEvent {}");
        write(
                root,
                "p/Dispatcher.java",
                "package p; class Dispatcher {\n"
                        + "  @EventListener(ApplicationEvent.class)\n"
                        + "  void onApplicationEvent(ApplicationEvent event) {\n"
                        + "    if (find(event.getClass(), SharedEvent.class) == null) { return; }\n"
                        + "  }\n"
                        + "  Object find(Class<?> c, Class<?> a) { return null; }\n"
                        + "}");
        write(
                root,
                "p/Counter.java",
                "package p; class Counter {\n"
                        + "  @EventListener(PostEvent.class)\n"
                        + "  void onPost(PostEvent e) {}\n"
                        + "}");
        write(
                root,
                "p/Own.java",
                "package p; class Own {\n"
                        + "  @EventListener\n"
                        + "  void onUpdated(PostUpdatedEvent e) {}\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void impactListsSupertypeAndMarkerForwardingListeners(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("impact PostUpdatedEvent");
        assertTrue(out.contains("p/Dispatcher.java:3 affects Dispatcher.onApplicationEvent"), out);
        assertTrue(out.contains("forwards @SharedEvent"), out);
        assertTrue(out.contains("p/Counter.java:3 affects Counter.onPost(PostEvent)"), out);
        assertTrue(out.contains("listens to supertype PostEvent"), out);
        assertTrue(out.contains("Own.onUpdated"), out);
        String other = ask.answer("impact OtherEvent");
        assertFalse(other.contains("Dispatcher"), other);
    }

    @Test
    void searchListsTheSameListeners(@TempDir Path root) throws Exception {
        String out = project(root).answer("search PostUpdatedEvent");
        assertTrue(out.contains("listeners (by name)"), out);
        assertTrue(out.contains("Dispatcher.onApplicationEvent"), out);
        assertTrue(out.contains("Counter.onPost"), out);
    }
}
