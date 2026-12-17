package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class BackgroundTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Billing.java",
                "package p;\n"
                        + "import org.springframework.scheduling.annotation.Scheduled;\n"
                        + "import jakarta.annotation.PostConstruct;\n"
                        + "import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;\n"
                        + "import org.springframework.beans.factory.annotation.Value;\n"
                        + "@ConditionalOnProperty(prefix = \"shop\", name = \"invoice-on\")\n"
                        + "class Billing {\n"
                        + "  static final String PREFIX = \"shop.\";\n"
                        + "  static final String DYN = compute();\n"
                        + "  @Value(\"${\" + PREFIX + \"customer-limit:5}\") int limit;\n"
                        + "  @Value(\"${\" + DYN + \"order-limit:5}\") int other;\n"
                        + "  @Scheduled(fixedRateString = \"${shop.invoice-rate:1000}\")\n"
                        + "  void sendInvoices() {}\n"
                        + "  @PostConstruct\n"
                        + "  void init() {}\n"
                        + "  static String compute() { return \"x\"; }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Fake.java",
                "package p;\n"
                        + "import acme.Scheduled;\n"
                        + "class Fake {\n"
                        + "  @Scheduled(fixedRateString = \"${shop.fake-rate:1}\")\n"
                        + "  void tick() {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/OrderWatcher.java",
                "package p; class OrderWatcher implements ApplicationListener<OrderPlaced> {\n"
                        + "  public void onApplicationEvent(OrderPlaced e) {}\n"
                        + "}");
        Fixtures.write(root, "p/OrderPlaced.java", "package p; class OrderPlaced {}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void overviewAndEntryPointsShowBackgroundEntriesTagged(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        String overview = ask.answer("overview");
        assertTrue(overview.contains("background entries"), overview);
        assertTrue(overview.contains("Scheduled -> Billing.sendInvoices"), overview);
        assertTrue(overview.contains("PostConstruct -> Billing.init"), overview);
        assertTrue(overview.contains("ApplicationListener -> OrderWatcher"), overview);
        assertTrue(overview.contains("[by name; runs on its own]"), overview);
        String entries = ask.answer("entry_points");
        assertTrue(entries.contains("Scheduled -> Billing.sendInvoices"), entries);
    }

    @Test
    void scheduledRowsAreCountedApartAndEndOnTheirCite(@TempDir Path root) throws Exception {
        String out = project(root).answer("entry_points");
        assertTrue(out.contains("listeners (2)") && out.contains("scheduled (1)"), out);
        assertTrue(
                out.contains(
                        "fixedRateString=${shop.invoice-rate:1000}  [by name; runs on its own]  p/Billing.java:"),
                out);
    }

    @Test
    void aScheduledFromAnotherPackageIsNotAnEntry(@TempDir Path root) throws Exception {
        String out = project(root).answer("entry_points");
        assertFalse(out.contains("Fake.tick"), out);
    }

    @Test
    void scheduledStringKeysAndConditionalKeysAreRead(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        assertTrue(ask.answer("callers shop.invoice-rate").contains("Billing.sendInvoices"));
        assertTrue(ask.answer("callers shop.invoice-on").contains("Billing"));
    }

    @Test
    void aConstantFoldsAndANonLiteralStaysUnknown(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        assertTrue(ask.answer("callers shop.customer-limit").contains("Billing.limit"));
        assertTrue(ask.answer("callers shop.order-limit").startsWith("Not found"));
        assertTrue(ask.answer("callers shop.fake-rate").startsWith("Not found"));
    }
}
