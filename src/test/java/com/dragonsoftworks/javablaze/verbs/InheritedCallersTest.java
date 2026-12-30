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
    void sameNamedTypesAnswerInASectionPerTarget(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "a/Thing.java", "package a; public class Thing { public void act() {} }");
        Fixtures.write(
                root, "b/Thing.java", "package b; public class Thing { public void act() {} }");
        Fixtures.write(
                root,
                "p/Caller.java",
                "package p;\nclass Caller {\n  void run(a.Thing x, b.Thing y) {\n"
                        + "    x.act();\n    y.act();\n  }\n}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = FlatRows.of(g.answer("used_by Thing.act"));
        int a = out.indexOf("== a.Thing.act()\n");
        int b = out.indexOf("\n== b.Thing.act()\n");
        assertTrue(a >= 0 && b > a, out);
        String aSection = out.substring(a, b);
        String bSection = out.substring(b);
        assertTrue(aSection.contains("Caller.java:4  Caller.run(Thing,Thing)"), aSection);
        assertFalse(aSection.contains("Caller.java:5"), aSection);
        assertTrue(bSection.contains("Caller.java:5  Caller.run(Thing,Thing)"), bSection);
        assertFalse(bSection.contains("Caller.java:4"), bSection);
        assertFalse(out.contains("x2"), out);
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

    @Test
    void theBodiesOfEnumConstantsAreNoTargetsOfTheirOwn(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Status.java",
                "package p; enum Status { A { void go() {} }, B; void go() {} }\n"
                        + "class Use { void f(Status s) { s.go(); } }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Status.go");
        assertTrue(out.contains("Use.f"), out);
        assertFalse(out.contains("=="), out);
    }
}
