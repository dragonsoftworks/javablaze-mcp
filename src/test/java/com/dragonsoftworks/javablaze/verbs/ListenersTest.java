package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ListenersTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "p/SharedEvent.java", "package p; public @interface SharedEvent {}");
        Fixtures.write(
                root,
                "p/PostEvent.java",
                "package p; public abstract class PostEvent extends ApplicationEvent {}");
        Fixtures.write(
                root,
                "p/PostUpdatedEvent.java",
                "package p; @SharedEvent public class PostUpdatedEvent extends PostEvent {}");
        Fixtures.write(
                root,
                "p/OtherEvent.java",
                "package p; public class OtherEvent extends ApplicationEvent {}");
        Fixtures.write(
                root,
                "p/Dispatcher.java",
                "package p; class Dispatcher {\n"
                        + "  @EventListener(ApplicationEvent.class)\n"
                        + "  void onApplicationEvent(ApplicationEvent event) {\n"
                        + "    if (find(event.getClass(), SharedEvent.class) == null) { return; }\n"
                        + "  }\n"
                        + "  Object find(Class<?> c, Class<?> a) { return null; }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Counter.java",
                "package p; class Counter {\n"
                        + "  @EventListener(PostEvent.class)\n"
                        + "  void onPost(PostEvent e) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Own.java",
                "package p; class Own {\n"
                        + "  @EventListener\n"
                        + "  void onUpdated(PostUpdatedEvent e) {}\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void anInterfaceListenerThroughABaseClassIsHeard(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/BaseEvent.java",
                "package p; public class BaseEvent extends ApplicationEvent {}");
        Fixtures.write(
                root, "p/ChildEvent.java", "package p; public class ChildEvent extends BaseEvent"
                        + " {}");
        Fixtures.write(
                root,
                "p/Base.java",
                "package p;\n"
                        + "import org.springframework.context.ApplicationListener;\n"
                        + "class Base implements ApplicationListener<BaseEvent> {\n"
                        + "  public void onApplicationEvent(BaseEvent e) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Child.java",
                "package p;\n"
                        + "class Child extends Base {\n"
                        + "  @Override public void onApplicationEvent(BaseEvent e) {}\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by ChildEvent");
        assertTrue(out.contains("Child.onApplicationEvent"), out);
    }

    @Test
    void usedByListsSupertypeAndMarkerForwardingListeners(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("used_by PostUpdatedEvent");
        assertTrue(out.contains("p/Dispatcher.java:2  Dispatcher.onApplicationEvent"), out);
        assertTrue(out.contains("p/Counter.java:2  Counter.onPost(PostEvent)"), out);
        assertTrue(out.contains("Own.onUpdated"), out);
        String other = ask.answer("used_by OtherEvent");
        assertFalse(other.contains("Dispatcher"), other);
    }
}
