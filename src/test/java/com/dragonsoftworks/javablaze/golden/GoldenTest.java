package com.dragonsoftworks.javablaze.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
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
                            "entry_points",
                            "search Order*",
                            "used_by OrderService.place(Order)",
                            "used_by GET /orders/{id}",
                            "calls OrderController.create(Order)",
                            "calls OrderService.place(Order)",
                            "used_by OrderService.purge() depth 5",
                            "used_by Order.setStatus depth 5"),
                    "orders-web",
                    List.of(
                            "entry_points",
                            "search Order",
                            "used_by GET /api/orders/{id}",
                            "used_by POST /api/orders"),
                    "fullstack",
                    List.of(
                            "entry_points",
                            "entry_points ui routes",
                            "used_by GET /api/orders/{id}",
                            "used_by POST /api/orders",
                            "used_by DELETE /api/orders/{id}",
                            "calls GET /api/orders/{}",
                            "calls web/src/App.tsx:5",
                            "used_by OrderRepository.load(Long) depth 5"),
                    "angular-routes",
                    List.of("entry_points ui routes"),
                    "jaxrs-billing",
                    List.of(
                            "entry_points",
                            "search Invoice*",
                            "used_by InvoiceStore.load(String)",
                            "used_by CustomerClient.find(String)",
                            "calls InvoiceResource.create(Invoice)",
                            "calls Dunning.remind(String)",
                            "used_by InvoiceStore.save(Invoice) depth 5"),
                    "jaxrs-interface",
                    List.of(
                            "entry_points",
                            "search Orders*",
                            "used_by OrdersApi",
                            "calls OrderResource.get(String)"),
                    "lombok-app",
                    List.of(
                            "entry_points",
                            "search Customer*",
                            "used_by Customer.getName()",
                            "used_by Address.getCity()",
                            "used_by Customer.setName(String)",
                            "calls Registry.run()",
                            "calls CustomerService.describe(Customer)",
                            "used_by Customer.getAge() depth 5"),
                    "multimodule",
                    List.of(
                            "entry_points",
                            "search Greet*",
                            "used_by Greeter.greet(String)",
                            "calls GreetController.greet()",
                            "used_by Greeter.greet(String) depth 5",
                            "search greeter.prefix"),
                    "members-app",
                    List.of(
                            "used_by UiSection.STATS",
                            "used_by UiSection.STATS depth 2",
                            "used_by Booking.guestName",
                            "used_by Limits.MAX",
                            "used_by Slot.hour",
                            "search STATS",
                            "search guestName",
                            "search Limits.MAX",
                            "calls UiSection.STATS"),
                    "generated",
                    List.of(
                            "entry_points",
                            "search *Api",
                            "search Mapper",
                            "used_by OrderController.list()",
                            "used_by GET /invoices",
                            "used_by GET /items",
                            "used_by GET /orders",
                            "calls Handwritten.use()",
                            "used_by OrderController.list() depth 5"));

    @Test
    void entryPointsGroupNameSelectsTheWholeGroup() throws Exception {
        try (FixtureProject project = FixtureProject.open("fullstack")) {
            String ui = project.grammar().answer("entry_points ui routes");
            assertTrue(ui.contains("ui routes (1)"), ui);
            assertTrue(ui.contains("/orders -> Orders"), ui);
            assertFalse(ui.contains("POST /api/orders"), ui);
            String routes = project.grammar().answer("entry_points routes");
            assertTrue(routes.contains("routes (3)"), routes);
            assertFalse(routes.contains("/orders -> Orders"), routes);
        }
    }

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
