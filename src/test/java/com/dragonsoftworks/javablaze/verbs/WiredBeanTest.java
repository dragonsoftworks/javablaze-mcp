package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class WiredBeanTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Processor.java",
                "package p; public interface Processor { void process(String r); }");
        Fixtures.write(
                root,
                "p/CartProcessor.java",
                "package p; @Component(\"cartBean\") public class CartProcessor implements"
                        + " Processor { public void process(String r) {} }");
        Fixtures.write(
                root,
                "p/CustomerProcessor.java",
                "package p; @Component(\"customerBean\") public class CustomerProcessor implements"
                        + " Processor { public void process(String r) {} }");
        Fixtures.write(
                root,
                "p/Login.java",
                "package p; class Login {\n"
                        + "  @Resource(name = \"customerBean\") Processor customerProcessor;\n"
                        + "  @Resource(name = \"cartBean\") Processor cartProcessor;\n"
                        + "  @Resource(name = \"externalBean\") Processor external;\n"
                        + "  Processor plain;\n"
                        + "  void run(String r) {\n"
                        + "    customerProcessor.process(r);\n"
                        + "    cartProcessor.process(r);\n"
                        + "    external.process(r);\n"
                        + "    plain.process(r);\n"
                        + "  }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aFieldWiredToAnotherBeanDoesNotReachTheTarget(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by CartProcessor.process(String)");
        assertTrue(out.contains("Login.java:8  "), out);
        assertFalse(FlatRows.of(out).contains("Login.java:7  "), out);
    }

    @Test
    void unknownOrUnwiredBeansStayCallers(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by CartProcessor.process(String)");
        // the three unexcluded fields fold to one row: first line 8, three lines
        assertTrue(out.contains("Login.java:8  Login.run(String) x3"), out);
    }

    private static Grammar senders(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/NotificationSender.java",
                "package p; public interface NotificationSender { void send(String m); }");
        Fixtures.write(
                root,
                "p/EmailSender.java",
                "package p; public class EmailSender implements NotificationSender {"
                        + " public void send(String m) {} }");
        Fixtures.write(
                root,
                "p/SmsSender.java",
                "package p; public class SmsSender implements NotificationSender {"
                        + " public void send(String m) {} }");
        Fixtures.write(
                root,
                "p/SenderConfig.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Configuration public class SenderConfig {\n"
                        + "  @Bean @Primary public EmailSender emailSender() { return new"
                        + " EmailSender(); }\n"
                        + "  @Bean public SmsSender smsSender() { return new SmsSender(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/OrderService.java",
                "package p; @Service public class OrderService {\n"
                        + "  private final NotificationSender sender;\n"
                        + "  public OrderService(NotificationSender sender) { this.sender ="
                        + " sender; }\n"
                        + "  public void order() { sender.send(\"o\"); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/SmsNotifyService.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "public class SmsNotifyService {\n"
                        + "  private final NotificationSender sender;\n"
                        + "  public SmsNotifyService(@Qualifier(\"smsSender\") NotificationSender"
                        + " sender) { this.sender = sender; }\n"
                        + "  public void notifyUser() { sender.send(\"n\"); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aConstructorQualifierAndAPrimaryBeanPickTheSender(@TempDir Path root) throws Exception {
        Grammar g = senders(root);
        String sms = g.answer("used_by SmsSender.send(String)");
        assertTrue(sms.contains("SmsNotifyService.notifyUser"), sms);
        assertFalse(sms.contains("OrderService.order"), sms);
        String email = g.answer("used_by EmailSender.send(String)");
        assertTrue(email.contains("OrderService.order"), email);
        assertFalse(email.contains("SmsNotifyService.notifyUser"), email);
    }

    @Test
    void aClassPrimaryAndALombokConstructorQualifierPickTheSender(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/NotificationSender.java",
                "package p; public interface NotificationSender { void send(String m); }");
        Fixtures.write(
                root,
                "p/EmailSender.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Primary @Component public class EmailSender implements"
                        + " NotificationSender { public void send(String m) {} }");
        Fixtures.write(
                root,
                "p/SmsSender.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Component public class SmsSender implements NotificationSender {"
                        + " public void send(String m) {} }");
        Fixtures.write(
                root,
                "p/OrderService.java",
                "package p; import lombok.*;\n"
                        + "@Service @RequiredArgsConstructor public class OrderService {\n"
                        + "  private final NotificationSender sender;\n"
                        + "  public void order() { sender.send(\"o\"); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/SmsNotifyService.java",
                "package p; import lombok.*; import"
                        + " org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "@RequiredArgsConstructor public class SmsNotifyService {\n"
                        + "  @Qualifier(\"smsSender\") private final NotificationSender sender;\n"
                        + "  public void notifyUser() { sender.send(\"n\"); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String sms = g.answer("used_by SmsSender.send(String)");
        assertTrue(sms.contains("SmsNotifyService.notifyUser"), sms);
        assertFalse(sms.contains("OrderService.order"), sms);
        String email = g.answer("used_by EmailSender.send(String)");
        assertTrue(email.contains("OrderService.order"), email);
        assertFalse(email.contains("SmsNotifyService.notifyUser"), email);
    }

    /** A primary and a second sender; what else is written decides which one a call reaches. */
    private static void twoBeans(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Sender.java",
                "package p; public interface Sender { void send(String m); }");
        Fixtures.write(
                root,
                "src/main/java/p/SmsSender.java",
                "package p; @Component public class SmsSender implements Sender {"
                        + " public void send(String m) {} }");
    }

    @Test
    void aPrimaryBeanOfTheTestsHidesNoCallerInMain(@TempDir Path root) throws Exception {
        twoBeans(root);
        Fixtures.write(
                root,
                "src/main/java/p/OrderService.java",
                "package p; @Service public class OrderService {\n"
                        + "  private final Sender sender;\n"
                        + "  OrderService(Sender sender) { this.sender = sender; }\n"
                        + "  void order() { sender.send(\"o\"); }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/test/java/p/FakeConfig.java",
                "package p; @TestConfiguration class FakeConfig {\n"
                        + "  static class FakeSender implements Sender {"
                        + " public void send(String m) {} }\n"
                        + "  @Bean @Primary FakeSender fake() { return new FakeSender(); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by SmsSender.send");
        assertTrue(out.contains("OrderService.order"), out);
    }

    @Test
    void aFieldTheClassFillsItselfIsNotGivenThePrimaryBean(@TempDir Path root) throws Exception {
        twoBeans(root);
        Fixtures.write(
                root,
                "src/main/java/p/EmailSender.java",
                "package p; @Primary @Component public class EmailSender implements Sender {"
                        + " public void send(String m) {} }");
        Fixtures.write(
                root,
                "src/test/java/p/SmsSenderTest.java",
                "package p; class SmsSenderTest {\n"
                        + "  private final Sender sender = new SmsSender();\n"
                        + "  void sends() { sender.send(\"o\"); }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/main/java/p/SmsJob.java",
                "package p; @Component class SmsJob {\n"
                        + "  private final Sender sender = new SmsSender();\n"
                        + "  void remind() { sender.send(\"o\"); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by SmsSender.send");
        assertTrue(out.contains("SmsSenderTest.sends"), out);
        assertTrue(out.contains("SmsJob.remind"), out);
    }

    /** Renamed constructor parameters, setters and class qualifiers pick their bean. */
    private static Grammar qualifiers(Path root) throws Exception {
        renderers(root);
        alerts(root);
        codecs(root);
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static void renderers(Path root) throws Exception {
        Fixtures.write(
                root, "p/Renderer.java", "package p; public interface Renderer { void render(); }");
        Fixtures.write(
                root,
                "p/TextRenderer.java",
                "package p; @Component public class TextRenderer implements Renderer {"
                        + " public void render() {} }");
        Fixtures.write(
                root,
                "p/HtmlRenderer.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Primary @Component public class HtmlRenderer implements Renderer {"
                        + " public void render() {} }");
        Fixtures.write(
                root,
                "p/CliService.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "@Service public class CliService {\n"
                        + "  private final Renderer r;\n"
                        + "  CliService(@Qualifier(\"textRenderer\") Renderer param) { this.r ="
                        + " param; }\n"
                        + "  void format() { r.render(); }\n"
                        + "}");
    }

    private static void alerts(Path root) throws Exception {
        Fixtures.write(root, "p/Alert.java", "package p; public interface Alert { void fire(); }");
        Fixtures.write(
                root,
                "p/PagerAlert.java",
                "package p; @Component(\"pager\") public class PagerAlert implements Alert {"
                        + " public void fire() {} }");
        Fixtures.write(
                root,
                "p/SlackAlert.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Primary @Component public class SlackAlert implements Alert {"
                        + " public void fire() {} }");
        Fixtures.write(
                root,
                "p/OpsService.java",
                "package p; import org.springframework.beans.factory.annotation.*;\n"
                        + "@Service public class OpsService {\n"
                        + "  private Alert alert;\n"
                        + "  @Autowired void setAlert(@Qualifier(\"pager\") Alert alert) {"
                        + " this.alert = alert; }\n"
                        + "  void notifyOps() { alert.fire(); }\n"
                        + "}");
    }

    private static void codecs(Path root) throws Exception {
        Fixtures.write(
                root, "p/Codec.java", "package p; public interface Codec { void encode(); }");
        Fixtures.write(
                root,
                "p/JsonCodec.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                    + "@Component @Qualifier(\"json\") public class JsonCodec implements Codec {"
                    + " public void encode() {} }");
        Fixtures.write(
                root,
                "p/XmlCodec.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Primary @Component public class XmlCodec implements Codec {"
                        + " public void encode() {} }");
        Fixtures.write(
                root,
                "p/SameNameClient.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "@Service public class SameNameClient {\n"
                        + "  @Qualifier(\"json\") Codec codec;\n"
                        + "  void run() { codec.encode(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/PrimaryClient.java",
                "package p; import org.springframework.beans.factory.annotation.Autowired;\n"
                        + "@Service public class PrimaryClient {\n"
                        + "  @Autowired Codec codec;\n"
                        + "  void run() { codec.encode(); }\n"
                        + "}");
    }

    @Test
    void aRenamedConstructorParameterTakesTheQualifierOfTheFieldItFills(@TempDir Path root)
            throws Exception {
        String out = qualifiers(root).answer("used_by TextRenderer.render");
        assertTrue(out.contains("CliService.format"), out);
    }

    @Test
    void aSetterQualifierTakesTheBeanItNames(@TempDir Path root) throws Exception {
        String out = qualifiers(root).answer("used_by PagerAlert.fire");
        assertTrue(out.contains("OpsService.notifyOps"), out);
    }

    @Test
    void aClassQualifierTakesTheBeanItNames(@TempDir Path root) throws Exception {
        Grammar g = qualifiers(root);
        String out = g.answer("used_by XmlCodec.encode");
        assertTrue(out.contains("PrimaryClient.run"), out);
        assertFalse(out.contains("SameNameClient.run"), out);
    }

    private static Grammar gateways(Path root) throws Exception {
        Fixtures.write(
                root, "p/Gateway.java", "package p; public interface Gateway { void send(); }");
        Fixtures.write(
                root,
                "p/PrimaryGateway.java",
                "package p; public class PrimaryGateway implements Gateway {"
                        + " public void send() {} }");
        Fixtures.write(
                root,
                "p/AltGateway.java",
                "package p; public class AltGateway implements Gateway { public void send() {} }");
        Fixtures.write(
                root,
                "p/GwConfig.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Configuration public class GwConfig {\n"
                        + "  @Bean(\"primaryGw\") @Primary Gateway primaryGateway() { return new"
                        + " PrimaryGateway(); }\n"
                        + "  @Bean(name={\"altGw\",\"backupGw\"}) Gateway altGateway() {"
                        + " return new AltGateway(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/DefaultSender.java",
                "package p; import org.springframework.beans.factory.annotation.Autowired;\n"
                        + "@Service public class DefaultSender {\n"
                        + "  @Autowired Gateway gw;\n"
                        + "  void sendDefault() { gw.send(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/PrimarySender.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "@Service public class PrimarySender {\n"
                        + "  @Qualifier(\"primaryGw\") Gateway gw;\n"
                        + "  void sendPrimary() { gw.send(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/AltSender.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "@Service public class AltSender {\n"
                        + "  @Qualifier(\"altGw\") Gateway gw;\n"
                        + "  void sendAlt() { gw.send(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/BackupSender.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "@Service public class BackupSender {\n"
                        + "  @Qualifier(\"backupGw\") Gateway gw;\n"
                        + "  void sendBackup() { gw.send(); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aBeanFactoryReturningNewKeepsItsConcreteTypeAndAllNames(@TempDir Path root)
            throws Exception {
        Grammar g = gateways(root);
        String primary = g.answer("used_by PrimaryGateway.send");
        assertTrue(primary.contains("DefaultSender.sendDefault"), primary);
        assertTrue(primary.contains("PrimarySender.sendPrimary"), primary);
        assertFalse(primary.contains("AltSender.sendAlt"), primary);
        assertFalse(primary.contains("BackupSender.sendBackup"), primary);
        String alt = g.answer("used_by AltGateway.send");
        assertTrue(alt.contains("AltSender.sendAlt"), alt);
        assertTrue(alt.contains("BackupSender.sendBackup"), alt);
        assertFalse(alt.contains("DefaultSender.sendDefault"), alt);
        assertFalse(alt.contains("PrimarySender.sendPrimary"), alt);
    }

    private static Grammar stores(Path root) throws Exception {
        Fixtures.write(root, "p/Store.java", "package p; public interface Store { void get(); }");
        Fixtures.write(
                root,
                "p/MemStore.java",
                "package p; public class MemStore implements Store { public void get() {} }");
        Fixtures.write(
                root,
                "p/RedisStore.java",
                "package p; public class RedisStore implements Store { public void get() {} }");
        Fixtures.write(
                root,
                "p/StoreConfig.java",
                "package p; import org.springframework.context.annotation.*;\n"
                        + "@Configuration public class StoreConfig {\n"
                        + "  @Bean @Primary Store memStore() { return new MemStore(); }\n"
                        + "  @Bean Store redisStore() { return new RedisStore(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/CacheReader.java",
                "package p; import org.springframework.beans.factory.annotation.Autowired;\n"
                        + "@Service public class CacheReader {\n"
                        + "  @Autowired Store store;\n"
                        + "  void read() { store.get(); }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/RedisReader.java",
                "package p; import org.springframework.beans.factory.annotation.Qualifier;\n"
                        + "@Service public class RedisReader {\n"
                        + "  @Qualifier(\"redisStore\") Store store;\n"
                        + "  void readRedis() { store.get(); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aBeanFactoryReturningNewSeparatesThePrimaryAndQualifiedStores(@TempDir Path root)
            throws Exception {
        Grammar g = stores(root);
        String mem = g.answer("used_by MemStore.get");
        assertTrue(mem.contains("CacheReader.read"), mem);
        assertFalse(mem.contains("RedisReader.readRedis"), mem);
        String redis = g.answer("used_by RedisStore.get");
        assertTrue(redis.contains("RedisReader.readRedis"), redis);
        assertFalse(redis.contains("CacheReader.read"), redis);
    }

    @Test
    void callsThroughWiredFieldsReachOnlyTheirBean(@TempDir Path root) throws Exception {
        Grammar qual = qualifiers(root);
        String same = qual.answer("calls SameNameClient.run");
        assertTrue(same.contains("JsonCodec.encode()"), same);
        assertFalse(same.contains("XmlCodec.encode"), same);
        Path gatewaysRoot = root.resolve("gateways");
        Grammar gate = gateways(gatewaysRoot);
        String direct = gate.answer("calls DefaultSender.sendDefault");
        assertTrue(direct.contains("PrimaryGateway.send()"), direct);
        assertFalse(direct.contains("AltGateway.send"), direct);
    }

    @Test
    void aPrimaryBeanOfOneProfileLeavesTheOthersReachable(@TempDir Path root) throws Exception {
        twoBeans(root);
        Fixtures.write(
                root,
                "src/main/java/p/EmailSender.java",
                "package p; @Primary @Profile(\"prod\") @Component"
                        + " public class EmailSender implements Sender {"
                        + " public void send(String m) {} }");
        Fixtures.write(
                root,
                "src/main/java/p/OrderService.java",
                "package p; @Service public class OrderService {\n"
                        + "  @Autowired Sender sender;\n"
                        + "  void order() { sender.send(\"o\"); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by SmsSender.send");
        assertTrue(out.contains("OrderService.order"), out);
    }

    /** What the bean method {@code made} names is what a field qualified with it holds. */
    private static String throughBean(Path root, String made) throws Exception {
        twoBeans(root);
        Fixtures.write(
                root,
                "src/main/java/p/EmailSender.java",
                "package p; public class EmailSender implements Sender {"
                        + " public void send(String m) {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Cfg.java",
                "package p; @Configuration class Cfg {\n" + made + "\n}");
        Fixtures.write(
                root,
                "src/main/java/p/Pay.java",
                "package p; @Service class Pay {\n"
                        + "  @Autowired @Qualifier(\"made\") Sender sender;\n"
                        + "  void pay() { sender.send(\"p\"); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2)).answer("calls Pay.pay");
    }

    @Test
    void aBeanIsWhatItsOwnMethodReturns(@TempDir Path root) throws Exception {
        String inLambda =
                throughBean(
                        root,
                        "@Bean Sender made(Reg reg) {\n"
                                + "  reg.add(() -> { return new SmsSender(); });\n"
                                + "  EmailSender m = new EmailSender();\n"
                                + "  return m;\n}");
        assertTrue(inLambda.contains("EmailSender.send"), inLambda);
        assertFalse(inLambda.contains("SmsSender.send"), inLambda);
    }

    @Test
    void aBeanOfTwoKindsMayBeEither(@TempDir Path root) throws Exception {
        String out =
                throughBean(
                        root,
                        "@Bean Sender made(boolean b) {\n"
                                + "  if (b) { return new SmsSender(); }\n"
                                + "  return new EmailSender();\n}");
        assertTrue(out.contains("EmailSender.send"), out);
        assertTrue(out.contains("SmsSender.send"), out);
    }

    /** One file per source, each with its package. */
    private static Grammar beans(Path root, String... sources) throws Exception {
        for (int i = 0; i < sources.length; i++) {
            Fixtures.write(root, "p/F" + i + ".java", "package p; " + sources[i]);
        }
        return new Grammar(SourceIndex.build(root, 2));
    }

    /** Whether the user's method reaches the method: both questions have to say the same. */
    private static boolean reaches(Grammar g, String user, String bean) {
        String calls = g.answer("calls " + user);
        String usedBy = g.answer("used_by " + bean);
        assertEquals(calls.contains(bean + "("), usedBy.contains(user + "("), calls + usedBy);
        return calls.contains(bean + "(");
    }

    private static final String CACHE = "interface Cache { void read(); }";

    private static String cache(String annotations, String name) {
        return annotations + " class " + name + " implements Cache { public void read() {} }";
    }

    @Test
    void anAnnotationThatCarriesAQualifierPicksTheBeanThatHasIt(@TempDir Path root)
            throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        "@Qualifier @interface Fast {}",
                        "@Qualifier @interface Durable {}",
                        cache("@Component @Fast", "Memory"),
                        cache("@Component @Durable", "Disk"),
                        "@Service class Reader {\n"
                                + "  private final Cache a;\n"
                                + "  private final Cache b;\n"
                                + "  @Autowired @Durable Cache c;\n"
                                + "  Reader(@Fast Cache fast, @Durable Cache durable) {"
                                + " this.a = fast; this.b = Objects.requireNonNull(durable); }\n"
                                + "  void fast() { a.read(); }\n"
                                + "  void durable() { b.read(); }\n"
                                + "  void field() { c.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.fast", "Memory.read"));
        assertFalse(reaches(g, "Reader.fast", "Disk.read"));
        assertFalse(reaches(g, "Reader.durable", "Memory.read"));
        assertTrue(reaches(g, "Reader.durable", "Disk.read"));
        assertFalse(reaches(g, "Reader.field", "Memory.read"));
        assertTrue(reaches(g, "Reader.field", "Disk.read"));
    }

    @Test
    void theValuesOfAQualifierTellBeansOfOneAnnotationApart(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        "enum Kind { HOT, COLD }",
                        "@Qualifier @interface Tier { Kind kind(); String zone(); }",
                        "@Qualifier(\"nightly\") @interface Nightly {}",
                        "class Made implements Cache { public void read() {} }",
                        "class Slow implements Cache { public void read() {} }",
                        "class Night implements Cache { public void read() {} }",
                        "@Configuration class Config {\n"
                                + "  @Bean @Tier(kind = Kind.HOT, zone = \"eu\") Cache made() {"
                                + " return new Made(); }\n"
                                + "  @Bean @Tier(kind = Kind.COLD, zone = \"eu\") Cache slow() {"
                                + " return new Slow(); }\n"
                                + "  @Bean(\"nightly\") Cache night() { return new Night(); }\n"
                                + "}",
                        "@Service class Reader {\n"
                                + "  @Autowired @Tier(kind = Kind.HOT, zone = \"eu\") Cache hot;\n"
                                + "  @Autowired @Tier(kind = Kind.COLD, zone = Zones.EU)"
                                + " Cache cold;\n"
                                + "  @Autowired @Nightly Cache nightly;\n"
                                + "  void hot() { hot.read(); }\n"
                                + "  void cold() { cold.read(); }\n"
                                + "  void nightly() { nightly.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.hot", "Made.read"));
        assertFalse(reaches(g, "Reader.hot", "Slow.read"));
        assertFalse(reaches(g, "Reader.hot", "Night.read"));
        // a value that is not known leaves every bean
        assertTrue(reaches(g, "Reader.cold", "Slow.read"));
        assertTrue(reaches(g, "Reader.cold", "Made.read"));
        assertTrue(reaches(g, "Reader.nightly", "Night.read"));
        assertFalse(reaches(g, "Reader.nightly", "Made.read"));
    }

    @Test
    void theQualifierGoesBeforeThePrimaryBean(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        "@Qualifier @interface Fast {}",
                        cache("@Component @Fast", "Memory"),
                        cache("@Component @Primary", "Disk"),
                        "@Service class Reader {\n"
                                + "  @Autowired @Fast Cache fast;\n"
                                + "  @Autowired Cache plain;\n"
                                + "  @Autowired @Qualifier(Names.FAST) Cache named;\n"
                                + "  void fast() { fast.read(); }\n"
                                + "  void plain() { plain.read(); }\n"
                                + "  void named() { named.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Reader.fast", "Memory.read"));
        assertFalse(reaches(g, "Reader.fast", "Disk.read"));
        assertFalse(reaches(g, "Reader.plain", "Memory.read"));
        assertTrue(reaches(g, "Reader.plain", "Disk.read"));
        assertTrue(reaches(g, "Reader.named", "Memory.read"));
    }

    @Test
    void aPrimaryBeanThatWrapsAnotherIsNotGivenItself(@TempDir Path root) throws Exception {
        Grammar g =
                beans(
                        root,
                        CACHE,
                        cache("@Component", "Disk"),
                        "@Primary @Component class Counted implements Cache {\n"
                                + "  private final Cache next;\n"
                                + "  Counted(Cache next) { this.next = next; }\n"
                                + "  public void read() { next.read(); }\n"
                                + "}");
        assertTrue(reaches(g, "Counted.read", "Disk.read"));
    }
}
