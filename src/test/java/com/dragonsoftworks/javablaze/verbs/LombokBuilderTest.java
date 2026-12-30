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

    @Test
    void superBuilderSingularAndWithFieldsListTheirFieldsAsUsed(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/BaseEvent.java",
                "package p; @lombok.experimental.SuperBuilder public class BaseEvent {"
                        + " String eventId; }");
        Fixtures.write(
                root,
                "p/OrderEvent.java",
                "package p; import java.util.List;\n"
                        + "@lombok.experimental.SuperBuilder public class OrderEvent extends"
                        + " BaseEvent { @lombok.Singular List<String> lines; }");
        Fixtures.write(
                root,
                "p/Money.java",
                "package p; @lombok.Value @lombok.With public class Money { String currency; }");
        Fixtures.write(
                root,
                "p/LombokConsumer.java",
                "package p;\n"
                        + "class LombokConsumer {\n"
                        + "  OrderEvent order(String line) {\n"
                        + "    return OrderEvent.builder().eventId(\"e1\").line(line).build();\n"
                        + "  }\n"
                        + "  Money money(Money m, String c) { return m.withCurrency(c); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String event = FlatRows.of(g.answer("used_by BaseEvent.eventId"));
        assertTrue(event.contains("LombokConsumer.order"), event);
        String lines = FlatRows.of(g.answer("used_by OrderEvent.lines"));
        assertTrue(lines.contains("LombokConsumer.order"), lines);
        String currency = FlatRows.of(g.answer("used_by Money.currency"));
        assertTrue(currency.contains("LombokConsumer.money"), currency);
        String builder = FlatRows.of(g.answer("used_by OrderEventBuilder.line"));
        assertTrue(builder.contains("LombokConsumer.order"), builder);
    }

    @Test
    void builderAttributesStaticMethodAndFieldWithAreRead(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Tag.java",
                "package p; @lombok.Builder(setterPrefix = \"with\", builderMethodName ="
                        + " \"create\") public class Tag { String name; }");
        Fixtures.write(
                root,
                "p/Thing.java",
                "package p; public class Thing { Thing(String label, int size) {} }");
        Fixtures.write(
                root,
                "p/Factory.java",
                "package p;\n"
                        + "public class Factory {\n"
                        + "  @lombok.Builder public static Thing make(String label, int size) {\n"
                        + "    return new Thing(label, size);\n"
                        + "  }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Point.java",
                "package p; public class Point { @lombok.With int x; int y; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p;\n"
                    + "class Use {\n"
                    + "  Tag tag() { return Tag.create().withName(\"n\").build(); }\n"
                    + "  Thing thing() { return Factory.builder().label(\"l\").size(1).build(); }\n"
                    + "  Point point(Point p) { return p.withX(2); }\n"
                    + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(FlatRows.of(g.answer("used_by Tag.name")).contains("Use.tag"), "Tag.name");
        assertTrue(FlatRows.of(g.answer("used_by TagBuilder.withName")).contains("Use.tag"));
        assertTrue(FlatRows.of(g.answer("used_by Tag.create")).contains("Use.tag"));
        assertTrue(FlatRows.of(g.answer("used_by ThingBuilder.label")).contains("Use.thing"));
        assertTrue(FlatRows.of(g.answer("used_by Factory.make")).contains("Use.thing"));
        assertTrue(FlatRows.of(g.answer("used_by Point.x")).contains("Use.point"));
        String withY = FlatRows.of(g.answer("used_by Point.withY"));
        assertTrue(withY.contains("Not found"), withY);
    }

    @Test
    void aRecordWithWithersListsTheirCallers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Page.java",
                "package p; @lombok.With public record Page(String title, int size) {}");
        Fixtures.write(
                root, "p/Part.java", "package p; public record Part(@lombok.With int at) {}");
        Fixtures.write(
                root,
                "p/Use.java",
                """
                package p;
                class Use {
                  String run(Page page) { return page.withTitle("x").withSize(2).title(); }
                  Part move(Part part) { return part.withAt(1); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String run = FlatRows.of(g.answer("calls Use.run"));
        assertTrue(run.contains("Page.withTitle(String)"), run);
        assertTrue(run.contains("Page.withSize(int)"), run);
        assertTrue(run.contains("Page.title()"), run);
        String size = FlatRows.of(g.answer("used_by Page.size"));
        assertTrue(size.contains("Use.run"), size);
        String at = FlatRows.of(g.answer("used_by Part.at"));
        assertTrue(at.contains("Use.move"), at);
    }
}
