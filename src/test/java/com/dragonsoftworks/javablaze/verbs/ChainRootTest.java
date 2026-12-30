package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class ChainRootTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Pricing.java",
                "package p; public interface Pricing { int rate(String n); }");
        Fixtures.write(
                root,
                "p/Taxes.java",
                "package p; public class Taxes { int rate(String n) { return 0; } }");
        Fixtures.write(
                root,
                "p/Lookup.java",
                "package p; class Lookup {\n"
                        + "  static Pricing svc() { return null; }\n"
                        + "  static Taxes other() { return null; }\n"
                        + "  static Object loose() { return null; }\n"
                        + "  static int a(String n) { return svc().rate(n); }\n"
                        + "  static int b(String n) { return other().rate(n); }\n"
                        + "  static int c(String n) { return loose().rate(n); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void unqualifiedCallTypesTheChainByItsDeclaredReturnType(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Pricing.rate(String)");
        assertTrue(out.contains("Lookup.java:5  Lookup.a"), out);
    }

    @Test
    void otherReturnTypesAreNotAttributed(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by Pricing.rate(String)");
        assertFalse(FlatRows.of(out).contains("Lookup.java:6"), out);
        assertFalse(FlatRows.of(out).contains("Lookup.java:7"), out);
    }

    @Test
    void fieldTypedReceiverTypesTheChainByTheDeclaredReturnType(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Cache.java",
                "package p; public class Cache { public Pricing get(String k) { return null; } }");
        Fixtures.write(
                root,
                "p/Pricing.java",
                "package p; public interface Pricing { int rate(String n); }");
        Fixtures.write(
                root,
                "p/User.java",
                "package p; class User {\n"
                        + "  private final Cache cache = null;\n"
                        + "  int a(String n) { return cache.get(n).rate(n); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Pricing.rate(String)");
        assertTrue(out.contains("User.java:3  User.a"), out);
    }
}
