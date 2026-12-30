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
                    + "import"
                    + " org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;\n"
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
    void entryPointsShowBackgroundEntries(@TempDir Path root) throws Exception {
        String entries = project(root).answer("entry_points");
        assertTrue(entries.contains("Scheduled -> Billing.sendInvoices"), entries);
        assertTrue(entries.contains("PostConstruct -> Billing.init"), entries);
        assertTrue(entries.contains("ApplicationListener -> OrderWatcher"), entries);
        assertFalse(entries.contains("by name"), entries);
    }

    @Test
    void scheduledRowsAreCountedApart(@TempDir Path root) throws Exception {
        String out = project(root).answer("entry_points");
        assertTrue(out.contains("listeners (2)") && out.contains("scheduled (1)"), out);
        assertTrue(out.contains("fixedRateString=${shop.invoice-rate:1000}"), out);
    }

    @Test
    void aScheduledFromAnotherPackageIsNotAnEntry(@TempDir Path root) throws Exception {
        String out = project(root).answer("entry_points");
        assertFalse(out.contains("Fake.tick"), out);
    }

    @Test
    void subtypesReachingApplicationListenerAreListed(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                "package p;\n"
                        + "import org.springframework.context.ApplicationListener;\n"
                        + "abstract class Base implements ApplicationListener<Event> {\n"
                        + "  public void onApplicationEvent(Event e) {}\n"
                        + "}\n");
        Fixtures.write(root, "p/Impl.java", "package p;\nclass Impl extends Base {\n}\n");
        Fixtures.write(
                root,
                "p/OnlyInterface.java",
                "package p;\ninterface OnlyInterface extends ApplicationListener<Event> {\n}\n");
        Fixtures.write(root, "p/Event.java", "package p; class Event {}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points listeners");
        assertTrue(
                out.contains(
                        "p/Base.java:4  ApplicationListener -> Base.onApplicationEvent(Event)"),
                out);
        assertTrue(out.contains("p/Impl.java:2  ApplicationListener -> Impl"), out);
        assertTrue(
                out.contains("p/OnlyInterface.java:2  ApplicationListener -> OnlyInterface"), out);
    }

    @Test
    void scheduledStringKeysAndConditionalKeysAreRead(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        assertTrue(ask.answer("search shop.invoice-rate").contains("Billing.sendInvoices"));
        assertTrue(ask.answer("search shop.invoice-on").contains("Billing"));
    }

    @Test
    void aSchedulesListBindsItsPlaceholderKeys(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/CleanupJobs.java",
                "package p;\n"
                        + "import org.springframework.scheduling.annotation.Schedules;\n"
                        + "import org.springframework.scheduling.annotation.Scheduled;\n"
                        + "class CleanupJobs {\n"
                        + "  @Schedules({ @Scheduled(cron = \"${jobs.cleanup.cron:0 0 2 * *"
                        + " *}\"), @Scheduled(fixedRateString = \"${jobs.cleanup.rate:PT1H}\")"
                        + " })\n"
                        + "  void sweep() {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/resources/application.yml",
                "jobs:\n  cleanup:\n    cron: \"0 0 2 * * *\"\n    rate: PT1H\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String cron = g.answer("used_by jobs.cleanup.cron");
        assertTrue(cron.contains("CleanupJobs.sweep"), cron);
        assertTrue(cron.contains("application.yml:3"), cron);
        String rate = g.answer("used_by jobs.cleanup.rate");
        assertTrue(rate.contains("CleanupJobs.sweep"), rate);
        assertTrue(rate.contains("application.yml:4"), rate);
    }

    @Test
    void aConstantFoldsAndANonLiteralStaysUnknown(@TempDir Path root) throws Exception {
        Grammar ask = project(root);
        assertTrue(ask.answer("search shop.customer-limit").contains("Billing.limit"));
        assertTrue(ask.answer("search shop.order-limit").startsWith("Not found"));
        assertTrue(ask.answer("search shop.fake-rate").startsWith("Not found"));
    }

    @Test
    void aClassListenerGivesARowPerHandlerWithItsTopic(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Multi.java",
                "package p;\n"
                        + "@KafkaListener(topics = \"p\")\n"
                        + "class Multi {\n"
                        + "  @KafkaHandler void text(String s) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Rab.java",
                "package p;\n"
                        + "@RabbitListener(queues = {\"q\", \"r\"})\n"
                        + "class Rab {\n"
                        + "  @RabbitHandler void on(String s) {}\n"
                        + "}");
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        String out = ask.answer("entry_points listeners");
        assertTrue(
                out.contains("p/Multi.java:4  KafkaListener -> Multi.text(String)  topics=p"), out);
        assertTrue(out.contains("p/Rab.java:4  RabbitListener -> Rab.on(String)  queues=q,r"), out);
        String unused = ask.answer("unused");
        assertFalse(unused.contains("Multi.text") || unused.contains("Rab.on"), unused);
    }

    @Test
    void crossFileConstantsFillListenerTopicsAndScheduleTiming(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/JobConstants.java",
                "package p; public class JobConstants { public static final String NIGHTLY ="
                        + " \"0 0 3 * * *\"; }");
        Fixtures.write(
                root,
                "p/Topics.java",
                "package p; public class Topics { public static final String ORDERS ="
                        + " \"orders.events\"; }");
        Fixtures.write(
                root,
                "p/Jobs.java",
                "package p;\n"
                        + "import"
                        + " org.springframework.scheduling.annotation.Scheduled;\n"
                        + "class Jobs {\n"
                        + "  @Scheduled(cron = JobConstants.NIGHTLY)\n"
                        + "  void nightly() {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/OrderListener.java",
                "package p;\n"
                        + "import org.springframework.kafka.annotation.KafkaListener;\n"
                        + "import org.springframework.kafka.annotation.KafkaHandler;\n"
                        + "@KafkaListener(topics = Topics.ORDERS)\n"
                        + "class OrderListener {\n"
                        + "  @KafkaHandler void on(String s) {}\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("Scheduled -> Jobs.nightly()  cron=0 0 3 * * *"), out);
        assertTrue(
                out.contains("KafkaListener -> OrderListener.on(String)  topics=orders.events"),
                out);
    }

    @Test
    void eachRepeatedAnnotationIsARowWithItsOwnTiming(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Jobs.java",
                "package p;\n"
                        + "class Jobs {\n"
                        + "  @Scheduled(fixedRate = 5000)\n"
                        + "  @Scheduled(cron = \"@daily\")\n"
                        + "  void twice() {}\n"
                        + "  @Schedules({\n"
                        + "      @Scheduled(fixedDelay = 1), @Scheduled(fixedDelay = 2)})\n"
                        + "\n"
                        + "  void listed() {}\n"
                        + "  @KafkaListener(topics = \"x\")\n"
                        + "  @KafkaListener(topics = \"y\")\n"
                        + "  void heard(String s) {}\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("entry_points");
        assertTrue(out.contains("p/Jobs.java") && out.contains("scheduled (4)"), out);
        assertTrue(out.contains(":3  Scheduled -> Jobs.twice()  fixedRate=5000"), out);
        assertTrue(out.contains(":4  Scheduled -> Jobs.twice()  cron=@daily"), out);
        assertTrue(out.contains(":7  Scheduled -> Jobs.listed()  fixedDelay=1"), out);
        assertTrue(out.contains(":7  Scheduled -> Jobs.listed()  fixedDelay=2"), out);
        assertTrue(out.contains(":10  KafkaListener -> Jobs.heard(String)"), out);
        assertTrue(out.contains(":11  KafkaListener -> Jobs.heard(String)"), out);
    }
}
