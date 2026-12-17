package com.dragonsoftworks.javablaze.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Fixed questions on each fixture project against stored answers. Rewrite the stored answers with
 * {@code -Dgolden.update=true} and review the diff.
 */
class GoldenTest {

    private static final Path GOLDEN_DIR = Path.of("src/test/resources/golden");

    private static final Map<String, List<String>> QUESTIONS =
            Map.of(
                    "spring-shop",
                    List.of(
                            "overview",
                            "entry_points",
                            "search Order*",
                            "node OrderService.place(Order)",
                            "node OrderController",
                            "callers OrderService.place(Order)",
                            "callers GET /orders/{id}",
                            "callees OrderController.create(Order)",
                            "callees OrderService.place(Order)",
                            "impact OrderService.purge()",
                            "impact Order.setStatus"),
                    "jaxrs-billing",
                    List.of(
                            "overview",
                            "entry_points",
                            "search Invoice*",
                            "node InvoiceApi",
                            "node InvoiceStore.save(Invoice)",
                            "callers InvoiceStore.load(String)",
                            "callers CustomerClient.find(String)",
                            "callees InvoiceResource.create(Invoice)",
                            "callees Dunning.remind(String)",
                            "impact InvoiceStore.save(Invoice)"),
                    "jaxrs-interface",
                    List.of(
                            "overview",
                            "entry_points",
                            "search Orders*",
                            "node OrdersApi",
                            "node OrderResource"),
                    "lombok-app",
                    List.of(
                            "overview",
                            "entry_points",
                            "search Customer*",
                            "node Customer",
                            "callers Customer.getName()",
                            "callers Address.getCity()",
                            "callers Customer.setName(String)",
                            "callees Registry.run()",
                            "callees CustomerService.describe(Customer)",
                            "impact Customer.getAge()"),
                    "multimodule",
                    List.of(
                            "overview",
                            "entry_points",
                            "search Greet*",
                            "node Greeter",
                            "node Settings",
                            "callers Greeter.greet(String)",
                            "callees GreetController.greet()",
                            "impact Greeter.greet(String)",
                            "node greeter.prefix"),
                    "generated",
                    List.of(
                            "overview",
                            "entry_points",
                            "search *Api",
                            "search Mapper",
                            "node OrderController",
                            "callers OrderController.list()",
                            "callers GET /invoices",
                            "callers GET /items",
                            "callers GET /orders",
                            "callees Handwritten.use()",
                            "impact OrderController.list()"));

    @TestFactory
    Stream<DynamicTest> everyFixtureMatchesItsStoredAnswers() throws Exception {
        boolean update = Boolean.getBoolean("golden.update");
        List<DynamicTest> tests = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : new TreeMap<>(QUESTIONS).entrySet()) {
            String name = e.getKey();
            tests.add(DynamicTest.dynamicTest(name, () -> check(name, e.getValue(), update)));
        }
        return tests.stream();
    }

    private static void check(String name, List<String> questions, boolean update)
            throws Exception {
        String actual;
        try (FixtureProject project = FixtureProject.open(name)) {
            StringBuilder out = new StringBuilder();
            for (String q : questions) {
                String reply =
                        project.grammar().answer(q).replace(project.root().toString(), "<root>");
                out.append("### ")
                        .append(q)
                        .append('\n')
                        .append(reply.stripTrailing())
                        .append("\n\n");
            }
            actual = out.toString();
        }
        Path file = GOLDEN_DIR.resolve(name + ".txt");
        if (update) {
            Files.createDirectories(GOLDEN_DIR);
            Files.writeString(file, actual);
            return;
        }
        assertTrue(
                Files.exists(file),
                "no stored answers " + file + "; run with -Dgolden.update=true");
        String expected = Files.readString(file);
        assertEquals(expected, actual, () -> diff(expected, actual));
    }

    /** The first differing line with its neighbours, so a failure shows where answers part. */
    private static String diff(String expected, String actual) {
        String[] a = expected.split("\n", -1);
        String[] b = actual.split("\n", -1);
        StringBuilder out = new StringBuilder("golden differs\n");
        int shown = 0;
        for (int i = 0; i < Math.max(a.length, b.length) && shown < 20; i++) {
            String x = i < a.length ? a[i] : "<none>";
            String y = i < b.length ? b[i] : "<none>";
            if (!x.equals(y)) {
                out.append("line ")
                        .append(i + 1)
                        .append("\n- ")
                        .append(x)
                        .append("\n+ ")
                        .append(y)
                        .append('\n');
                shown++;
            }
        }
        return out.toString();
    }
}
