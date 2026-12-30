package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/**
 * A receiver's type as written, qualifier and type arguments included, decides what a call reaches.
 */
class TypedReceiverTest {

    private static Grammar project(Path root) throws Exception {
        for (String life : new String[] {"Door", "Trapdoor"}) {
            Fixtures.write(
                    root,
                    "src/main/java/shop/" + life + "Life.java",
                    "package shop;\n"
                            + "public class "
                            + life
                            + "Life {\n"
                            + "  public interface Answer {}\n"
                            + "  public record Next(String state) implements Answer {}\n"
                            + "}\n");
        }
        Fixtures.write(
                root,
                "src/main/java/shop/Size.java",
                "package shop;\npublic enum Size { SMALL }\n");
        Fixtures.write(
                root,
                "src/main/java/shop/Tag.java",
                "package shop;\npublic record Tag(String name, Size size) {}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/Item.java",
                "package shop;\npublic record Item(Tag tag, int price) {}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/Link.java",
                "package shop;\n"
                    + "import java.net.URI;\n"
                    + "public class Link {\n"
                    + "  public String getScheme() { return \"\"; }\n"
                    + "  static String of(String s) { URI u = URI.create(s); return u.getScheme();"
                    + " }\n"
                    + "}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/Basket.java",
                "package shop;\n"
                    + "import java.util.*;\n"
                    + "public record Basket(List<Item> items, Map<String, List<Item>> byShelf) {\n"
                    + "  int total() { return items.stream().mapToInt(i -> i.price()).sum(); }\n"
                    + "  void each() { for (var i : items) { i.tag(); } }\n"
                    + "  void shelves() { for (var e : byShelf.entrySet()) { for (var i :"
                    + " e.getValue()) { i.price(); } } }\n"
                    + "  void tags() { items.stream().map(Item::tag).forEach(t -> t.size()); }\n"
                    + "  String state(TrapdoorLife.Next next) { return next.state(); }\n"
                    + "  String size() { return Size.SMALL.name(); }\n"
                    + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void theQualifierOfANestedTypeIsKept(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(
                FlatRows.of(g.answer("calls Basket.state")).contains("TrapdoorLife.Next.state()"));
        assertFalse(FlatRows.of(g.answer("used_by DoorLife.Next.state")).contains("Basket"));
        assertFalse(FlatRows.of(g.answer("used_by DoorLife.Answer")).contains("Trapdoor"));
    }

    @Test
    void typeArgumentsReachLoopsAndLambdas(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(FlatRows.of(g.answer("calls Basket.total")).contains("Item.price()"));
        assertTrue(FlatRows.of(g.answer("calls Basket.each")).contains("Item.tag()"));
        assertTrue(FlatRows.of(g.answer("calls Basket.shelves")).contains("Item.price()"));
        assertTrue(FlatRows.of(g.answer("calls Basket.tags")).contains("Tag.size()"));
    }

    @Test
    void aKnownReceiverWithoutTheMethodIsNoGuess(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertFalse(FlatRows.of(g.answer("calls Basket.size")).contains("Tag.name()"));
        assertFalse(FlatRows.of(g.answer("used_by Link.getScheme")).contains("Link.of"));
    }

    @Test
    void lombokWritesTheConstructorsItIsAskedFor(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/Order.java",
                "package shop;\nimport lombok.*;\n"
                        + "@NoArgsConstructor(force = true) @RequiredArgsConstructor\n"
                        + "public class Order {\n"
                        + "  private final String id;\n"
                        + "  private final int count = 1;\n"
                        + "  private String note;\n"
                        + "  static Order of(String id) { return new Order(id); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String calls = FlatRows.of(g.answer("calls Order.of"));
        assertTrue(calls.contains("Order.<init>(String)"), calls);
    }

    @Test
    void aNameOfAFieldAndAMethodAnswersInASectionPerTarget(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/Notes.java",
                "package shop;\n"
                        + "public class Notes {\n"
                        + "  private final int drafts = 1;\n"
                        + "  int drafts(int n) { return drafts; }\n"
                        + "  int both() { return drafts(2); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String all = FlatRows.of(g.answer("used_by Notes.drafts"));
        int method = all.indexOf("== Notes.drafts(int)\n");
        int field = all.indexOf("\n== Notes.drafts\n");
        assertTrue(method >= 0 && field > method, all);
        String methodSection = all.substring(method, field);
        String fieldSection = all.substring(field);
        assertTrue(methodSection.contains("Notes.java:5  Notes.both()"), methodSection);
        assertFalse(methodSection.contains("Notes.java:4  Notes.drafts(int)"), methodSection);
        assertTrue(fieldSection.contains("Notes.java:4  Notes.drafts(int)"), fieldSection);
        assertFalse(fieldSection.contains("Notes.java:5  Notes.both()"), fieldSection);
        assertFalse(
                FlatRows.of(g.answer("used_by Notes.drafts(int)"))
                        .contains("Notes.java:4  Notes.drafts(int)\n  "),
                all);
    }
}
