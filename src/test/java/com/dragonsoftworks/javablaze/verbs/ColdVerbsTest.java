package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class ColdVerbsTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(
                root,
                "p/Order.java",
                "package p; class Order { void place() { Invoice i = new Invoice(); i.bill(); }"
                        + " void other() {} }");
        write(
                root,
                "p/Invoice.java",
                "package p; class Invoice { Ledger l; void bill() { l.post(); } }");
        write(
                root,
                "p/Ledger.java",
                "package p; class Ledger { Audit a; void post() { a.log(); } }");
        write(
                root,
                "p/Audit.java",
                "package p; class Audit { void log() { stamp(); } void stamp() {} }");
        write(
                root,
                "p/OrderApi.java",
                "package p; import org.springframework.web.bind.annotation.*;"
                        + " @RestController class OrderApi { Order order;"
                        + " @GetMapping(\"/orders/{id}\") String get() { order.place(); return \"\"; } }");
        write(
                root,
                "p/Props.java",
                "package p; @lombok.Data @ConfigurationProperties(prefix = \"kafka\") public class Props {"
                        + " private long updateMetricsRateMillis; }");
        write(
                root,
                "src/main/resources/application.yaml",
                "kafka:\n  update-metrics-rate-millis: 5\n");
        write(
                root,
                "src/test/java/p/OrderTest.java",
                "package p; class OrderTest { Order order; void t() { order.place(); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void flowIsACalleeTreeToDepthThree(@TempDir Path root) throws Exception {
        String out = project(root).answer("callees Order.place");
        assertTrue(out.startsWith("Read as: callees Order.place"), out);
        assertTrue(out.contains("calls Invoice.bill") || out.contains("Invoice.bill"), out);
        assertTrue(out.contains("Ledger.post"), out);
        assertTrue(out.contains("Audit.log"), out);
        assertFalse(out.contains("Audit.stamp"), out);
        assertTrue(project(root).answer("callees No.such").startsWith("Not found"));
    }

    @Test
    void searchAndExplainAnswerADottedConfigKey(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        for (String verb : new String[] {"search", "node"}) {
            String out = ask.answer(verb + " kafka.update-metrics-rate-millis");
            assertTrue(out.contains("Props.updateMetricsRateMillis"), verb + out);
            assertTrue(out.contains("src/main/resources/application.yaml:2"), verb + out);
        }
    }

    @Test
    void aRouteGivesItsHandlerAndCallers(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        for (String verb : new String[] {"node", "callers"}) {
            String out = ask.answer(verb + " GET /orders/{id}");
            assertTrue(out.contains("OrderApi.get"), verb + out);
            assertTrue(out.contains("p/OrderApi.java:1"), verb + out);
        }
        assertTrue(ask.answer("callers GET /nope").startsWith("Not found"));
    }

    @Test
    void testCallersComeAfterProductionRowsTaggedTest(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String out = ask.answer("callers Order.place");
        int prod = out.indexOf("p/OrderApi.java");
        int test = out.indexOf("src/test/java/p/OrderTest.java");
        assertTrue(prod > 0 && test > prod, out);
        assertTrue(out.contains("test]"), out);
        assertTrue(out.contains("Found 1 (0 ambiguous)."), out);
        assertTrue(ask.answer("callers Order.place").contains("OrderTest.java"));
        String impact = ask.answer("impact Order.place");
        assertTrue(impact.contains("OrderTest.java"), impact);
        assertEquals(
                -1,
                ask.answer("callers Order.other").indexOf("OrderTest.java"),
                "only real callers");
    }

    @Test
    void flowSkipsCallSitesOutsideAnyMethod(@TempDir Path root) throws Exception {
        write(
                root,
                "p/Cart.java",
                "package p; class Cart { Item first = Item.make(); void add() { first.use(); } }");
        write(
                root,
                "p/Item.java",
                "package p; class Item { static Item make() { return null; }" + " void use() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("callees Cart.add");
        assertTrue(out.contains("Item.use"), out);
        assertFalse(out.contains("failed"), out);
    }
}
