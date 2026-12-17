package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ColdVerbsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Order.java",
                "package p; class Order { void place() { Invoice i = new Invoice(); i.bill(); }"
                        + " void other() {} }");
        Fixtures.write(
                root,
                "p/Invoice.java",
                "package p; class Invoice { Ledger l; void bill() { l.post(); } }");
        Fixtures.write(
                root,
                "p/Ledger.java",
                "package p; class Ledger { Audit a; void post() { a.log(); } }");
        Fixtures.write(
                root,
                "p/Audit.java",
                "package p; class Audit { void log() { stamp(); } void stamp() {} }");
        Fixtures.write(
                root,
                "p/OrderApi.java",
                "package p; import org.springframework.web.bind.annotation.*;"
                        + " @RestController class OrderApi { Order order;"
                        + " @GetMapping(\"/orders/{id}\") String get() { order.place(); return \"\"; } }");
        Fixtures.write(
                root,
                "p/Props.java",
                "package p; @lombok.Data @ConfigurationProperties(prefix = \"kafka\") public class Props {"
                        + " private long updateMetricsRateMillis; }");
        Fixtures.write(
                root,
                "src/main/resources/application.yaml",
                "kafka:\n  update-metrics-rate-millis: 5\n");
        Fixtures.write(
                root,
                "src/test/java/p/OrderTest.java",
                "package p; class OrderTest { Order order; void t() { order.place(); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void flowIsACalledTreeToDepthThree(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Order.place");
        assertTrue(out.contains("calls ("), out);
        assertTrue(out.contains("Invoice.bill"), out);
        assertTrue(out.contains("Ledger.post"), out);
        assertTrue(out.contains("Audit.log"), out);
        assertFalse(out.contains("Audit.stamp"), out);
        assertTrue(project(root).answer("calls No.such").startsWith("Not found"));
    }

    @Test
    void searchAnswersADottedConfigKey(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("search kafka.update-metrics-rate-millis");
        assertTrue(out.contains("Props.updateMetricsRateMillis"), out);
        assertTrue(out.contains("src/main/resources/application.yaml:2"), out);
    }

    @Test
    void aRouteGivesItsHandlerAndUsers(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("used_by GET /orders/{id}");
        assertTrue(out.startsWith("target  OrderApi.get()  p/OrderApi.java:1"), out);
        assertTrue(ask.answer("calls GET /orders/{id}").contains("Order.place"), out);
        assertTrue(ask.answer("used_by GET /nope").startsWith("Not found"));
    }

    @Test
    void testCallersComeAfterProductionRowsTaggedTest(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("used_by Order.place");
        int prod = out.indexOf("p/OrderApi.java");
        int test = out.indexOf("src/test/java/p/OrderTest.java");
        assertTrue(prod > 0 && test > prod, out);
        assertTrue(out.contains("test]"), out);
        assertEquals(
                -1,
                ask.answer("used_by Order.other").indexOf("OrderTest.java"),
                "only real callers");
    }

    @Test
    void flowSkipsCallSitesOutsideAnyMethod(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Cart.java",
                "package p; class Cart { Item first = Item.make(); void add() { first.use(); } }");
        Fixtures.write(
                root,
                "p/Item.java",
                "package p; class Item { static Item make() { return null; }" + " void use() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Cart.add");
        assertTrue(out.contains("Item.use"), out);
        assertFalse(out.contains("failed"), out);
    }
}
