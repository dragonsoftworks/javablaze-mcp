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
}
