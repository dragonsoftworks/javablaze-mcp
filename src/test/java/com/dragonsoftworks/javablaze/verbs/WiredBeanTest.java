package com.dragonsoftworks.javablaze.verbs;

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
}
