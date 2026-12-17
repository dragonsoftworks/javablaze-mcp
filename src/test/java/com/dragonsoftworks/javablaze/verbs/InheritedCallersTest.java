package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

/** Callers of a method a declared interface takes from a library supertype. */
class InheritedCallersTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @Test
    void onlyCallsOnTheExactReceiverTypeAreCallers(@TempDir Path root) throws Exception {
        write(root, "p/Order.java", "package p; public class Order {}");
        write(
                root,
                "p/OrderRepo.java",
                "package p; public interface OrderRepo extends lib.Base<Order, Integer> {}");
        write(
                root,
                "p/InvoiceRepo.java",
                "package p; public interface InvoiceRepo extends lib.Base<Order, Integer> {}");
        write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  OrderRepo orders;\n"
                        + "  InvoiceRepo invoices;\n"
                        + "  void a(int id) { orders.findById(id); }\n"
                        + "  void b(int id) { invoices.findById(id); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("callers OrderRepo.findById");
        assertTrue(out.contains("Use.java:4"), out);
        assertFalse(out.contains("Use.java:5"), out);
    }

    @Test
    void impactAndReferencesListTheSameSites(@TempDir Path root) throws Exception {
        write(root, "p/Order.java", "package p; public class Order {}");
        write(
                root,
                "p/OrderRepo.java",
                "package p; public interface OrderRepo extends lib.Base<Order, Integer> {}");
        write(
                root,
                "p/InvoiceRepo.java",
                "package p; public interface InvoiceRepo extends lib.Base<Order, Integer> {}");
        write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  OrderRepo orders;\n"
                        + "  InvoiceRepo invoices;\n"
                        + "  void a(int id) { orders.findById(id); }\n"
                        + "  void b(int id) { invoices.findById(id); }\n"
                        + "}");
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        for (String verb : new String[] {"impact", "callers"}) {
            String out = ask.answer(verb + " OrderRepo.findById");
            assertTrue(out.contains("Use.java:4"), out);
            assertTrue(out.contains("library supertype"), out);
            assertFalse(out.contains("Use.java:5"), out);
        }
    }
}
