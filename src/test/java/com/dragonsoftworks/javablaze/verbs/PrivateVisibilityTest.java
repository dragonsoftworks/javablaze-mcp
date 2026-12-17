package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class PrivateVisibilityTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(root, "p/Order.java", "package p; public class Order {}");
        write(
                root,
                "p/OrderRepository.java",
                "package p; public interface OrderRepository extends Base {}");
        write(
                root,
                "p/OrderService.java",
                "package p; class OrderService {\n"
                        + "  OrderRepository orderRepository;\n"
                        + "  Order a(Order o) { return save(o); }\n"
                        + "  private Order save(Order o) { return orderRepository.save(o); }\n"
                        + "  static class Inner { Order b(OrderService s, Order o) { return s.save(o); } }\n"
                        + "}");
        write(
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
        String out = project(root).answer("callers OrderService.save(Order)");
        assertFalse(out.contains("OrderService.java:4 calls"), out);
        assertFalse(out.contains("Other.java:3 calls"), out);
    }

    @Test
    void privateMethodStaysReachableInsideItsOutermostType(@TempDir Path root) throws Exception {
        String out = project(root).answer("callers OrderService.save(Order)");
        assertTrue(out.contains("OrderService.java:3 calls OrderService.a"), out);
        assertTrue(out.contains("OrderService.java:5 calls OrderService.Inner.b"), out);
    }

    @Test
    void nonPrivateMethodKeepsItsByNameCallers(@TempDir Path root) throws Exception {
        String out = project(root).answer("callers Other.save(Order)");
        assertTrue(out.contains("Other.java:4 calls Other.d"), out);
    }
}
