package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Callers of an override: a call on a sibling type that inherits the base method is no caller. */
class OverrideCallersTest {

    @Test
    void siblingReceiverOfTheInheritedBaseMethodIsNoCaller(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "p/Base.java", "package p; public class Base { int id() { return 1; } }");
        Fixtures.write(
                root,
                "p/A.java",
                "package p; public class A extends Base { @Override int id() { return super.id(); }"
                        + " }");
        Fixtures.write(root, "p/B.java", "package p; public class B extends Base {}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void a(A a) { a.id(); }\n"
                        + "  void b(B b) { b.id(); }\n"
                        + "  void c(Base x) { x.id(); }\n"
                        + "}");
        String out = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by A.id"));
        assertTrue(out.contains("Use.java:2"), out);
        assertFalse(out.contains("Use.java:3"), out);
        assertTrue(out.contains("Use.java:4"), out);
    }

    @Test
    void superCallInASiblingOverrideIsNoCaller(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "p/Base.java", "package p; public class Base { int id() { return 1; } }");
        Fixtures.write(
                root,
                "p/A.java",
                "package p; public class A extends Base { @Override int id() { return 2; } }");
        Fixtures.write(
                root,
                "p/B.java",
                "package p; public class B extends Base {\n"
                        + "  @Override int id() { return super.id(); }\n"
                        + "}");
        String out = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by A.id"));
        assertFalse(out.contains("B.java"), out);
    }

    @Test
    void receiverOfUnknownTypeDoesNotReachTheOverride(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "p/Base.java", "package p; public class Base { int id() { return 1; } }");
        Fixtures.write(
                root,
                "p/A.java",
                "package p; public class A extends Base { @Override int id() { return 2; } }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void a(lib.Thing t) { t.next().id(); }\n"
                        + "  void b(Base x) { x.id(); }\n"
                        + "}");
        String out = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by A.id"));
        assertFalse(out.contains("Use.java:2"), out);
        assertTrue(out.contains("Use.java:3"), out);
    }
}
