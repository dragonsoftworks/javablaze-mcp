package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class PrivateVisibilityTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "p/Order.java", "package p; public class Order {}");
        Fixtures.write(
                root,
                "p/OrderRepository.java",
                "package p; public interface OrderRepository extends Base {}");
        Fixtures.write(
                root,
                "p/OrderService.java",
                "package p; class OrderService {\n"
                    + "  OrderRepository orderRepository;\n"
                    + "  Order a(Order o) { return save(o); }\n"
                    + "  private Order save(Order o) { return orderRepository.save(o); }\n"
                    + "  static class Inner { Order b(OrderService s, Order o) { return s.save(o);"
                    + " } }\n"
                    + "}");
        Fixtures.write(
                root,
                "p/Other.java",
                "package p; class Other {\n"
                        + "  OrderRepository orderRepository;\n"
                        + "  Order c(Order o) { return orderRepository.save(o); }\n"
                        + "  Order d(Order o) { return save(o); }\n"
                        + "  Order save(Order o) { return o; }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void privateMethodIsNotPickedByNameFromAnotherType(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by OrderService.save(Order)"));
        assertFalse(out.contains("OrderService.java:4  "), out);
        assertFalse(out.contains("Other.java:3  "), out);
    }

    @Test
    void privateMethodStaysReachableInsideItsOutermostType(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by OrderService.save(Order)"));
        assertTrue(out.contains("OrderService.java:3  OrderService.a"), out);
        assertTrue(out.contains("OrderService.java:5  OrderService.Inner.b"), out);
    }

    @Test
    void nonPrivateMethodKeepsItsByNameCallers(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by Other.save(Order)"));
        assertTrue(out.contains("Other.java:4  Other.d"), out);
    }

    @Test
    void privateMethodOfAnotherTypeIsNotGuessedByName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "q/CatalogImportPlanner.java",
                "package q; public class CatalogImportPlanner { private void group() {} }");
        Fixtures.write(
                root,
                "p/Match.java",
                "package p; class Match {\n  <T> void call(T found) {\n    found.group();\n  }\n}");
        String out =
                FlatRows.of(
                        new Grammar(SourceIndex.build(root, 2))
                                .answer("used_by CatalogImportPlanner.group"));
        assertFalse(out.contains("Match.java"), out);
    }

    @Test
    void packageVisibleMethodOfAnotherPackageIsNotGuessedByName(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "q/Helper.java", "package q; public class Helper { void group() {} }");
        Fixtures.write(
                root,
                "p/Match.java",
                "package p; class Match {\n  <T> void call(T found) {\n    found.group();\n  }\n}");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Helper.group"));
        assertFalse(out.contains("Match.java"), out);
    }

    @Test
    void privateMethodIsNotGuessedThroughAMethodReference(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "q/CatalogImportPlanner.java",
                "package q; public class CatalogImportPlanner { private void group() {} }");
        Fixtures.write(
                root,
                "p/Match.java",
                "package p; class Match {\n"
                        + "  <T> java.util.function.Consumer<T> ref(T found) {\n"
                        + "    return found::group;\n"
                        + "  }\n"
                        + "}");
        String out =
                FlatRows.of(
                        new Grammar(SourceIndex.build(root, 2))
                                .answer("used_by CatalogImportPlanner.group"));
        assertFalse(out.contains("Match.java"), out);
    }

    @Test
    void privateMethodGuessedByNameStaysInsideItsOutermostType(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Owner.java",
                "package p; class Owner {\n"
                        + "  private void group() {}\n"
                        + "  <T> void use(T found) {\n"
                        + "    found.group();\n"
                        + "  }\n"
                        + "  static class Inner {\n"
                        + "    <T> void nested(T found) {\n"
                        + "      found.group();\n"
                        + "    }\n"
                        + "  }\n"
                        + "}");
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Owner.group"));
        assertTrue(out.contains("Owner.java:4"), out);
        assertTrue(out.contains("Owner.java:8"), out);
    }
}
