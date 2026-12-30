package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code source}: declarations, code lines, field uses, generated members and the line cap. */
class SourceTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Order.java",
                "package p;\n"
                        + "\n"
                        + "/** An order. */\n"
                        + "public class Order {\n"
                        + "  /** Status field. */\n"
                        + "  private String status;\n"
                        + "  private int total;\n"
                        + "  private static final int LIMIT = 10;\n"
                        + "\n"
                        + "  /**\n"
                        + "   * Places the order.\n"
                        + "   */\n"
                        + "  @Deprecated\n"
                        + "  public void place(Order o) {\n"
                        + "    this.status = \"x\";\n"
                        + "    total = 1;\n"
                        + "    int local = total + 1;\n"
                        + "  }\n"
                        + "\n"
                        + "  public void place(int n) { total += n; }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Shape.java",
                "package p; public interface Shape {\n"
                        + "  /** Area. */\n"
                        + "  int area();\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Circle.java",
                "package p; class Circle implements Shape {\n"
                        + "  public int area() { return 1; }\n"
                        + "}");
        Fixtures.write(
                root, "p/Rec.java", "package p; public record Rec(int hour, String name) {}");
        Fixtures.write(
                root,
                "p/Customer.java",
                "package p; @lombok.Getter public class Customer { private String name; }");
        Fixtures.write(
                root,
                "p/Made.java",
                "package p; class Made {\n"
                        + "  int total;\n"
                        + "  Made(int n) {\n"
                        + "    total = n;\n"
                        + "  }\n"
                        + "}");
        Fixtures.write(root, "p/Plain.java", "package p; class Plain { int n; }");
        Fixtures.write(
                root,
                "src/test/java/p/OrderTest.java",
                "package p; class OrderTest { void checks() { new Order(); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void methodShowsJavadocAnnotationsLinesAndOwnFieldsUsedOnce(@TempDir Path root)
            throws Exception {
        String out = FlatRows.of(project(root).answer("source Order.place(Order)"));
        assertTrue(out.startsWith("p/Order.java:"), out);
        assertTrue(out.contains("-18  Order.place(Order)\n"), out);
        assertTrue(out.contains("  10:   /**\n") || out.contains("10:   /**"), out);
        assertTrue(out.contains("@Deprecated"), out);
        assertTrue(out.contains("Places the order."), out);
        assertTrue(out.contains("public void place(Order o) {"), out);
        assertTrue(out.contains("18:   }"), out);
        assertTrue(out.contains("uses (2)"), out);
        assertTrue(out.contains("p/Order.java:6  Order.status  String"), out);
        assertTrue(out.contains("p/Order.java:7  Order.total  int"), out);
        assertFalse(out.contains("LIMIT"), out);
        assertEquals(1, out.split("Order.total", -1).length - 1, out);
    }

    @Test
    void overloadedNameWithoutParametersShowsEveryOverload(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String all = FlatRows.of(g.answer("source Order.place"));
        assertTrue(all.contains("Order.place(Order)"), all);
        assertTrue(all.contains("Order.place(int)"), all);
        String one = FlatRows.of(g.answer("source Order.place(Order)"));
        assertFalse(one.contains("Order.place(int)"), one);
    }

    @Test
    void constructorShowsDeclarationLinesAndUses(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("source Made(int)"));
        assertTrue(out.contains("Made.<init>(int)"), out);
        assertTrue(out.contains("total = n;"), out);
        assertTrue(out.contains("p/Made.java:2  Made.total  int"), out);
        String plain = FlatRows.of(project(root).answer("source Plain()"));
        assertTrue(plain.contains("p/Plain.java:1  Plain.<init>()"), plain);
    }

    @Test
    void typeShowsDeclarationAndMemberRowsWithoutBodies(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("source Order"));
        assertTrue(out.contains("p/Order.java:4  Order"), out);
        assertTrue(out.contains("p/Order.java:6  Order.status"), out);
        assertTrue(out.contains("p/Order.java:14  Order.place(Order)"), out);
        assertTrue(out.contains("p/Order.java:20  Order.place(int)"), out);
        assertFalse(out.contains("this.status = \"x\""), out);
    }

    @Test
    void fieldShowsItsDeclarationLines(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("source Order.status"));
        assertTrue(out.contains("Order.status"), out);
        assertTrue(out.contains("-6  Order.status"), out);
        assertTrue(out.contains("private String status;"), out);
        assertFalse(out.contains("this.status"), out);
    }

    @Test
    void generatedRecordAccessorAndLombokGetterShowTheFieldLines(@TempDir Path root)
            throws Exception {
        Grammar g = project(root);
        String record = FlatRows.of(g.answer("source Rec.hour"));
        assertTrue(record.contains("p/Rec.java:1-1  Rec.hour"), record);
        assertTrue(record.contains("int hour"), record);
        String recordCall = FlatRows.of(g.answer("source Rec.hour()"));
        assertTrue(recordCall.contains("p/Rec.java:1-1  Rec.hour"), recordCall);
        String lombok = FlatRows.of(g.answer("source Customer.getName()"));
        assertTrue(lombok.contains("p/Customer.java:1-1  Customer.name"), lombok);
        assertFalse(lombok.contains("return"), lombok);
    }

    @Test
    void interfaceMethodShowsDeclarationThenImplementationRows(@TempDir Path root)
            throws Exception {
        String out = FlatRows.of(project(root).answer("source Shape.area"));
        assertTrue(out.contains("Shape.area()"), out);
        assertTrue(out.contains("int area();"), out);
        int decl = out.indexOf("int area();");
        int impl = out.indexOf("p/Circle.java:2  Circle.area()");
        assertTrue(decl >= 0 && impl > decl, out);
    }

    @Test
    void replyShowsAtMostFourHundredCodeLinesAndNamesSkippedMethod(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/A.java",
                "package p; class A {\n  int a() {\n"
                        + "    int x = 0;\n".repeat(250)
                        + "    return x;\n  }\n}");
        Fixtures.write(
                root,
                "p/B.java",
                "package p; class B {\n  int b() {\n"
                        + "    int y = 0;\n".repeat(200)
                        + "    return y;\n  }\n}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String one = FlatRows.of(g.answer("source A.a"));
        assertTrue(
                one.contains("A.a()") && !one.contains("not shown"),
                one.lines().findFirst().orElse(one));
        String two = FlatRows.of(g.answer("source A.a, B.b"));
        assertTrue(two.contains("A.a()"), two);
        assertTrue(two.contains("B.b()") && two.contains("[not shown: 203 lines]"), two);
        long codeLines = two.lines().filter(l -> l.matches("^\\d+: .*")).count();
        assertTrue(codeLines <= 400, "code lines " + codeLines);
    }

    @Test
    void multipleTargetsShareOneReply(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("source Order.status, Order.place(int)"));
        assertTrue(out.startsWith("== Order.status\n"), out);
        assertTrue(out.contains("\n== Order.place(int)\n"), out);
    }

    @Test
    void testMethodsAreNotInTheIndex(@TempDir Path root) throws Exception {
        assertTrue(
                FlatRows.of(project(root).answer("source OrderTest.checks"))
                        .startsWith("Not found: "));
    }
}
