package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class TypeUsersTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/CustomerEvent.java",
                "package p; public class CustomerEvent { CustomerEvent(Object c) {} }");
        Fixtures.write(
                root,
                "p/OrderEvent.java",
                "package p; public class OrderEvent { OrderEvent(Object c) {} }");
        Fixtures.write(
                root,
                "p/AddressListener.java",
                "package p; class AddressListener {\n"
                    + "  void changed(Object e) {\n"
                    + "    Sync.register(new Sync() { public void afterCommit() { Bus.publish(new"
                    + " CustomerEvent(e)); } });\n"
                    + "  }\n"
                    + "}");
        Fixtures.write(
                root,
                "p/PhoneListener.java",
                "package p; class PhoneListener {\n"
                    + "  void changed(Object e) {\n"
                    + "    Sync.register(new Sync() { public void afterCommit() { Bus.publish(new"
                    + " CustomerEvent(e)); } });\n"
                    + "  }\n"
                    + "}");
        Fixtures.write(
                root,
                "p/OrderListener.java",
                "package p; class OrderListener { void changed(Object e) { Bus.publish(new"
                        + " OrderEvent(e)); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void usedByListsEveryPublisherOfAType(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by CustomerEvent"));
        assertTrue(out.contains("AddressListener.java:3"), out);
        assertTrue(out.contains("PhoneListener.java:3"), out);
        assertFalse(out.contains("OrderListener"), out);
    }

    @Test
    void usedByListsTypesNamedInBodiesAndTests(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Kind.java",
                "package p; public enum Kind { TEXT; public static Kind of() { return TEXT; } }");
        Fixtures.write(
                root,
                "src/main/java/p/Box.java",
                "package p; public class Box { public record Lid() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Reader.java",
                "package p; class Reader {\n"
                        + "  Object read() { return Kind.TEXT; }\n"
                        + "  Object make() { return Kind.of(); }\n"
                        + "  Object lid(Object o) { return (Box.Lid) o; }\n"
                        + "  Object shadowed(String Kind) { return Kind.length(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/test/java/p/ReaderTest.java",
                "package p; class ReaderTest { void reads() { Object k = Kind.TEXT; } }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = FlatRows.of(g.answer("used_by Kind"));
        assertTrue(out.contains("Reader.java:2  Reader.read()"), out);
        assertTrue(out.contains("Reader.java:3  Reader.make()"), out);
        assertFalse(out.contains("shadowed"), out);
        assertTrue(out.indexOf("ReaderTest.reads()  [test]") > out.indexOf("Reader.make()"), out);
        assertTrue(FlatRows.of(g.answer("used_by Box")).contains("Reader.lid"), out);
        assertTrue(FlatRows.of(g.answer("used_by Box.Lid")).contains("Reader.lid"), out);
    }

    @Test
    void staticImportOfANestedTypeNamesIt(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/b/Outer.java",
                "package b; public class Outer { public enum Kind { A } }");
        Fixtures.write(
                root,
                "src/main/java/b/StaticUse.java",
                """
                package b;
                import static b.Outer.Kind;
                class StaticUse {
                  Kind k = Kind.A;
                  void use(Kind k) {}
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = FlatRows.of(g.answer("used_by b.Outer.Kind"));
        assertTrue(out.contains("StaticUse.java:4"), out);
        assertTrue(out.contains("StaticUse.use"), out);
    }
}
