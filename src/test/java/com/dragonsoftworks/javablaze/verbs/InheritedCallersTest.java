package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Callers of a method a declared interface takes from a library supertype. */
class InheritedCallersTest {

    @Test
    void onlyCallsOnTheExactReceiverTypeAreCallers(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Order.java", "package p; public class Order {}");
        Fixtures.write(
                root,
                "p/OrderRepo.java",
                "package p; public interface OrderRepo extends lib.Base<Order, Integer> {}");
        Fixtures.write(
                root,
                "p/InvoiceRepo.java",
                "package p; public interface InvoiceRepo extends lib.Base<Order, Integer> {}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  OrderRepo orders;\n"
                        + "  InvoiceRepo invoices;\n"
                        + "  void a(int id) { orders.findById(id); }\n"
                        + "  void b(int id) { invoices.findById(id); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by OrderRepo.findById");
        assertTrue(out.contains("Use.java:4"), out);
        assertFalse(FlatRows.of(out).contains("Use.java:5"), out);
    }

    @Test
    void inheritedCallsAreTaggedLibrarySupertype(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Order.java", "package p; public class Order {}");
        Fixtures.write(
                root,
                "p/OrderRepo.java",
                "package p; public interface OrderRepo extends lib.Base<Order, Integer> {}");
        Fixtures.write(
                root,
                "p/InvoiceRepo.java",
                "package p; public interface InvoiceRepo extends lib.Base<Order, Integer> {}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  OrderRepo orders;\n"
                        + "  InvoiceRepo invoices;\n"
                        + "  void a(int id) { orders.findById(id); }\n"
                        + "  void b(int id) { invoices.findById(id); }\n"
                        + "}");
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        String out = ask.answer("used_by OrderRepo.findById");
        assertTrue(out.contains("Use.java:4"), out);
        assertTrue(out.contains("library supertype"), out);
        assertFalse(FlatRows.of(out).contains("Use.java:5"), out);
    }

    @Test
    void aSameNamedTypeIsNotASupertypeOfTheReceiver(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "a/OrderRepo.java",
                "package a; public interface OrderRepo extends lib.JpaRepository<Object, Long> {}");
        Fixtures.write(
                root,
                "b/OrderRepo.java",
                "package b; public class OrderRepo { public void save(Object o) {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; import a.OrderRepo;\n"
                        + "class Use {\n"
                        + "  void f(OrderRepo repo, Object o) { repo.save(o); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = g.answer("used_by b.OrderRepo.save");
        assertFalse(out.contains("Use.java"), out);
    }
}
