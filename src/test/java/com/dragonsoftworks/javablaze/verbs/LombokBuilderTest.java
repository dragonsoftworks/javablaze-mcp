package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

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
        String build = FlatRows.of(g.answer("used_by ItemBuilder.build"));
        assertTrue(build.contains("Use.java:2") && build.contains("Use.java:3"), build);
        assertFalse(build.contains("Use.java:4"), build);
        assertTrue(FlatRows.of(g.answer("used_by ItemBuilder.size")).contains("Use.java:2"));
        assertTrue(FlatRows.of(g.answer("used_by Item.toBuilder")).contains("Use.java:3"));
        assertTrue(FlatRows.of(g.answer("used_by Item.builder")).contains("Use.java:2"));
    }

    @Test
    void aDeclaredBuilderClassIsNotDuplicated(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by OwnBuilder.name"));
        assertFalse(out.contains("Not found"), out);
    }

    @Test
    void generatedAccessorsAndBuilderKeepArrayTypes(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Packet.java",
                "package p; @lombok.Data @lombok.Builder public class Packet { byte[] payload; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void a(Packet p, byte[] b) {\n"
                        + "    p.setPayload(b);\n"
                        + "    byte[] r = p.getPayload();\n"
                        + "    Packet.builder().payload(b).build();\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String setter = FlatRows.of(g.answer("used_by Packet.setPayload(byte[])"));
        assertTrue(setter.contains("Use.java:3  Use.a"), setter);
        String getter = FlatRows.of(g.answer("used_by Packet.getPayload()"));
        assertTrue(getter.contains("Use.java:4  Use.a"), getter);
        String builder = FlatRows.of(g.answer("used_by PacketBuilder.payload(byte[])"));
        assertTrue(builder.contains("Use.java:5  Use.a"), builder);
    }

    @Test
    void chainedAndFluentAccessorsReturnTheirType(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Dto.java",
                "package p; @lombok.Data @lombok.experimental.Accessors(chain = true)\n"
                        + "class Dto { String a; String b; }");
        Fixtures.write(
                root,
                "p/Flu.java",
                "package p; @lombok.Data class Flu {\n"
                        + "  @lombok.experimental.Accessors(fluent = true) String a;\n"
                        + "  @lombok.experimental.Accessors(fluent = true) String b; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void a() { new Dto().setA(\"1\").setB(\"2\"); }\n"
                        + "  void b() { new Flu().a(\"1\").b(\"2\").a(); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String chained = FlatRows.of(g.answer("used_by Dto.setB"));
        assertTrue(chained.contains("Use.java:2  Use.a"), chained);
        String fluent = FlatRows.of(g.answer("used_by Flu.b(String)"));
        assertTrue(fluent.contains("Use.java:3  Use.b"), fluent);
        String getter = FlatRows.of(g.answer("used_by Flu.a()"));
        assertTrue(getter.contains("Use.java:3  Use.b"), getter);
    }

    @Test
    void aBuilderOnAConstructorBuildsByItsParameters(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Ent.java",
                "package p; class Ent { @lombok.Builder public Ent(String n) {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  void a() { Ent.builder().n(\"x\").build(); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (String target :
                List.of("Ent.builder", "EntBuilder.n", "EntBuilder.build", "Ent.<init>(String)")) {
            String out = FlatRows.of(g.answer("used_by " + target));
            assertTrue(out.contains("Use.java:2  Use.a"), target + ": " + out);
        }
    }

    @Test
    void aBuilderOnACompactConstructorBuildsByTheRecordsComponents(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root, "p/Rec.java", "package p; record Rec(String n) { @lombok.Builder Rec {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n  void a() { Rec.builder().n(\"x\").build(); }\n}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (String target : List.of("RecBuilder.n", "Rec.<init>(String)")) {
            String out = FlatRows.of(g.answer("used_by " + target));
            assertTrue(out.contains("Use.java:2  Use.a"), target + ": " + out);
        }
    }

    @Test
    void toBuilderOnAVarWithAKnownInitializerType(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Item.java",
                "package p; @lombok.Builder(toBuilder = true) public class Item { String name; }");
        Fixtures.write(
                root,
                "p/Plain.java",
                "package p; @lombok.Builder public class Plain { String name; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  Item make() { return null; }\n"
                        + "  void a() { var i = make(); i.toBuilder().build(); }\n"
                        + "  void b() { var j = new Item(); j.toBuilder().build(); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = FlatRows.of(g.answer("used_by Item.toBuilder"));
        assertTrue(out.contains("Use.java:3") && out.contains("Use.java:4"), out);
    }
}
