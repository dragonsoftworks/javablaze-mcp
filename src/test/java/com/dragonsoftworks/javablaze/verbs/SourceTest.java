package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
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
        project(root);
        Path order = root.resolve("p/Order.java");
        Fixtures.writeLong(root, "p/Order.java", Files.readString(order));
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String out = FlatRows.of(g.answer("source p/Order.java"));
        assertTrue(out.contains("p/Order.java:4-21  Order"), out);
        assertTrue(out.contains("p/Order.java:6  status: String"), out);
        assertTrue(out.contains("p/Order.java:14-18  place(Order): void"), out);
        assertTrue(out.contains("p/Order.java:20  place(int): void"), out);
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
    void replyShowsAtMostEightHundredCodeLinesAndNamesSkippedMethod(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/A.java",
                "package p; class A {\n  int a() {\n"
                        + "    int x = 0;\n".repeat(500)
                        + "    return x;\n  }\n}");
        Fixtures.write(
                root,
                "p/B.java",
                "package p; class B {\n  int b() {\n"
                        + "    int y = 0;\n".repeat(400)
                        + "    return y;\n  }\n}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String one = FlatRows.of(g.answer("source A.a"));
        assertTrue(
                one.contains("A.a()") && !one.contains("not shown"),
                one.lines().findFirst().orElse(one));
        String two = FlatRows.of(g.answer("source A.a, B.b"));
        assertTrue(two.contains("A.a()"), two);
        assertTrue(two.contains("B.b()") && two.contains("[not shown: 403 lines]"), two);
        long codeLines = two.lines().filter(l -> l.matches("^\\d+: .*")).count();
        assertTrue(codeLines <= 800, "code lines " + codeLines);
    }

    @Test
    void aShortTypeGivesItsCodeAndALongOneItsOutline(@TempDir Path root) throws Exception {
        String fields = "    int a;\n".repeat(197);
        Fixtures.write(
                root, "p/Fits.java", "package p;\n/** Fits. */\nclass Fits {\n" + fields + "}");
        Fixtures.write(
                root,
                "p/Long.java",
                "package p;\n/** Too long. */\nclass Long {\n" + fields + "\n}");
        Fixtures.write(root, "src/test/java/p/T.java", "package p;\n@Deprecated\nclass T {}\n");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/src/a.ts",
                "export class Box {\n  n = 1;\n}\nexport interface Item {\n  id: number;\n}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String fits = g.answer("source Fits");
        assertTrue(
                fits.startsWith("p/Fits.java:2-201  Fits\n2: /** Fits. */\n3: class Fits {"), fits);
        assertTrue(fits.contains("\n201: }\n"), fits);
        String tooLong = g.answer("source Long");
        assertFalse(tooLong.contains("class Long {"), tooLong);
        String test = g.answer("source T");
        assertTrue(
                test.startsWith("src/test/java/p/T.java:2-3  T  [test]\n2: @Deprecated\n"), test);
        String box = g.answer("source Box");
        assertTrue(box.startsWith("web/src/a.ts:1-3  Box\n1: export class Box {\n"), box);
        String item = g.answer("source Item");
        assertTrue(item.startsWith("web/src/a.ts:4-6  Item\n4: export interface Item {\n"), item);
    }

    @Test
    void aFileAndLinesGiveWhatHoldsThem(@TempDir Path root) throws Exception {
        String fields = "    int a%d;\n";
        StringBuilder big = new StringBuilder("package p;\nclass Big {\n");
        for (int i = 3; i <= 70; i++) {
            big.append(fields.formatted(i));
        }
        big.append("    void f() {\n        a3 = 1;\n    }\n}\n");
        Fixtures.write(root, "a/p/Big.java", big.toString());
        Fixtures.write(root, "src/test/java/p/T.java", "package p;\nclass T {\n  int n;\n}\n");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/src/row.html", "<div>\n  <b></b>\n</div>\n");
        Fixtures.write(
                root,
                "web/src/a.ts",
                "import x from 'y';\nexport class Box {\n  size() {\n    return 1;\n  }\n}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String method = g.answer("source p/Big.java:72");
        assertTrue(method.startsWith("a/p/Big.java:71-73  Big.f()\n71:     void f() {"), method);
        assertTrue(g.answer("source Big.java:5").startsWith("a/p/Big.java:5-5  Big.a5\n"));
        String lines = g.answer("source a/p/Big.java:70-71");
        assertTrue(
                "a/p/Big.java:70-71\n70:     int a70;\n71:     void f() {\n".equals(lines), lines);
        String past = g.answer("source Big.java:99");
        assertTrue("a/p/Big.java has 74 lines\n".equals(past), past);
        assertTrue(g.answer("source Big.java:74-80").endsWith("a/p/Big.java has 74 lines\n"));
        String test = g.answer("source T.java:2-3");
        assertTrue(test.startsWith("src/test/java/p/T.java:2-4  T  [test]\n"), test);
        assertTrue(g.answer("source a.ts:4").startsWith("web/src/a.ts:3-5  Box.size\n"));
        assertTrue(g.answer("source a.ts:2").startsWith("web/src/a.ts:2-6  Box\n"));
        assertTrue(g.answer("source a.ts:1").startsWith("web/src/a.ts:1-1\n1: import x"));
        String html = g.answer("source row.html:2");
        assertTrue("web/src/row.html:2-2\n2:   <b></b>\n".equals(html), html);
        assertTrue(g.answer("source Nope.java:3").startsWith("Not found: Nope.java:3"));
    }

    @Test
    void typesThatShareANameAreListedNotOutlined(@TempDir Path root) throws Exception {
        Fixtures.write(root, "a/Item.java", "package a;\npublic class Item {\n  int n;\n}\n");
        Fixtures.write(root, "b/Item.java", "package b;\npublic record Item(int x, int y) {}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String out = FlatRows.of(g.answer("source Item"));
        assertTrue(out.startsWith("2 types are named Item; ask for one by its full name:\n"), out);
        assertTrue(out.contains("a/Item.java:2-4  a.Item (1 member)\n"), out);
        assertTrue(out.contains("b/Item.java:2  b.Item (2 members)\n"), out);
        assertFalse(out.contains("n: int"), out);
        assertTrue(g.answer("source a.Item").startsWith("a/Item.java:2-4  Item\n"));
    }

    @Test
    void outlineRowsKeepTypeArguments(@TempDir Path root) throws Exception {
        Fixtures.writeLong(
                root,
                "p/A.java",
                """
                package p;
                import java.util.*;
                class A {
                    List<OrderItem> items;
                    List<Order> find(java.util.Map<String, Order> m, List<? extends Order>[] a, Set<?>... s) {
                        return null;
                    }
                    record Page(List<Order> rows) {}
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String out = g.answer("source p/A.java");
        assertTrue(out.contains("items: List<OrderItem>\n"), out);
        assertTrue(
                out.contains(
                        "find(Map<String,Order>,List<? extends Order>[],Set<?>...): List<Order>"),
                out);
        assertTrue(g.answer("source A.find").contains("A.find(Map,List[],Set...)"));
    }

    @Test
    void multipleTargetsShareOneReply(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("source Order.status, Order.place(int)"));
        assertTrue(out.startsWith("== Order.status\n"), out);
        assertTrue(out.contains("\n== Order.place(int)\n"), out);
    }

    @Test
    void testCodeAnswersForANameMainCodeLacksAndItsRowsSayTest(@TempDir Path root)
            throws Exception {
        Grammar g = project(root);
        Fixtures.write(
                root,
                "src/test/java/p/Order.java",
                "package p; class Order { void onlyInTest() {} void place(long n) {} }");
        Fixtures.writeLong(
                root,
                "src/test/java/p/CartTest.java",
                """
                package p;

                class CartTest {
                    int count;

                    CartTest() {}

                    void checks() {
                        count = 1;
                    }
                }
                """);
        g = new Grammar(SourceIndex.build(root, 2));
        String method = g.answer("source CartTest.checks");
        assertTrue(
                method.startsWith(
                        "src/test/java/p/CartTest.java:8-10  CartTest.checks()  [test]\n"),
                method);
        assertTrue(
                method.contains("src/test/java/p/CartTest.java:4  CartTest.count  int  [test]"),
                method);
        String type = FlatRows.of(g.answer("source CartTest.java"));
        assertTrue(type.contains(":3-11  CartTest  [test]\n"), type);
        assertTrue(type.contains(":4  count: int\n"), type);
        assertTrue(g.answer("source CartTest()").contains("CartTest.<init>()  [test]"));
        assertTrue(g.answer("source CartTest.count").contains("CartTest.count  [test]"));
        assertTrue(g.answer("source Order.onlyInTest").contains("[test]"));
        assertFalse(g.answer("source Order").contains("[test]"));
        assertFalse(g.answer("source Order.java").contains("onlyInTest"));
        assertTrue(g.answer("source src/test/java/p/Order.java").contains("onlyInTest"));
        String otherParameters = g.answer("source Order.place(long)");
        assertTrue(otherParameters.startsWith("Not found: "), otherParameters);
        assertTrue(g.answer("used_by CartTest.checks").contains("used_by (0)"));
        assertTrue(g.answer("calls CartTest.checks").contains("calls (0)"));
    }

    @Test
    void typeRowsGiveSignaturesAndTheFirstDocSentence(@TempDir Path root) throws Exception {
        Fixtures.writeLong(
                root,
                "p/A.java",
                """
                package p;

                public class A {
                    /** The {@code store} of rows. More text. */
                    private final Store store = null;
                    static int MAX = 3;

                    /**
                     * Creates a connection from a request
                     * and keeps it. Second sentence.
                     */
                    public java.util.List<String> create(String request, int... n) { return null; }
                    /** Aaaaaaaaaa aaaaaaaaaa aaaaaaaaaa aaaaaaaaaa aaaaaaaaaa aaaaaaaaaa aaaaaaaaaa aaaaaaaaaa end */
                    void longDoc() {}
                }
                """);
        String out = new Grammar(SourceIndex.build(root, 1)).answer("source p/A.java");
        assertTrue(out.contains(":5  store: Store  The store of rows.\n"), out);
        assertTrue(out.contains(":6  static MAX: int\n"), out);
        assertTrue(
                out.contains(
                        ":12  create(String,int...): java.util.List<String>  Creates a connection"
                                + " from a request and keeps it.\n"),
                out);
        assertTrue(out.contains("longDoc(): void  Aaaaaaaaaa"), out);
        assertTrue(out.contains(" ...\n"), out);
        assertFalse(out.contains("A.create"), out);
    }

    @Test
    void angularClassRowsGiveDecoratorAndMemberSignatures(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/src/row.html", "<div></div>");
        Fixtures.writeLong(
                root,
                "web/src/row.ts",
                """
                import { Component, Pipe, input, output, signal } from '@angular/core';

                @Component({ selector: 'app-row', templateUrl: './row.html', styles: ':host{}' })
                export class Row {
                  /** Number of rows. */
                  count = input(3);
                  url = input.required<string>();
                  changed = output<string>();
                  open = signal<Item | null>(null);
                  list = [1, 2];
                  get size(): number { return 1; }
                  async save(a: string, b = 2): Promise<X> {}
                }

                @Pipe({ name: 'short' })
                export class ShortPipe {
                  transform(value: string): string { return value; }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String row = g.answer("source web/src/row.ts");
        assertTrue(row.contains("Row  <app-row>  template: row.html  style: inline\n"), row);
        assertTrue(row.contains(":6  input count = 3  Number of rows.\n"), row);
        assertTrue(row.contains(":7  input.required url: string\n"), row);
        assertTrue(row.contains(":8  output changed: string\n"), row);
        assertTrue(row.contains(":9  signal open: Item | null = null\n"), row);
        assertTrue(row.contains(":10  list = [1, 2]\n"), row);
        assertTrue(row.contains(":11  get size(): number\n"), row);
        assertTrue(row.contains(":12  method save(a: string, b = 2): Promise<X>\n"), row);
        assertTrue(g.answer("source web/src/row.ts").contains("ShortPipe  pipe short\n"));
    }

    @Test
    void aFilePathGivesTheOutlineOfTheFile(@TempDir Path root) throws Exception {
        Fixtures.writeLong(
                root, "a/p/A.java", "package p;\npublic class A { void f() {} }\nclass B {}\n");
        Fixtures.write(root, "a/p/Same.java", "package p; class Same {}");
        Fixtures.write(root, "b/p/Same.java", "package p; class Same {}");
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(root, "web/src/row.html", "<div></div>");
        Fixtures.writeLong(
                root,
                "web/src/row.ts",
                """
                import { Component } from '@angular/core';
                @Component({ selector: 'app-row', templateUrl: './row.html' })
                export class Row { n = 1; }
                /** Adds one. */
                export function add(n: number): number { return n + 1; }
                export const twice = (n: number) => n * 2;
                export interface Item { id: number; }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        String java = FlatRows.of(g.answer("source p/A.java"));
        assertTrue(java.contains("a/p/A.java:2  A\n"), java);
        assertTrue(java.contains("a/p/A.java:2  f(): void\n"), java);
        assertTrue(java.contains("a/p/A.java:3  B\n"), java);
        assertTrue(g.answer("source a/p/A.java").equals(g.answer("source A.java")), java);
        String ts = FlatRows.of(g.answer("source row.ts"));
        assertTrue(ts.contains(":3  Row  <app-row>  template: row.html\n"), ts);
        assertTrue(ts.contains(":3  n = 1\n"), ts);
        assertTrue(ts.contains(":5  function add(n: number): number  Adds one.\n"), ts);
        assertTrue(ts.contains(":6  const twice(n: number)\n"), ts);
        assertTrue(ts.contains(":7  Item\n"), ts);
        assertTrue(ts.contains(":7  id: number\n"), ts);
        String html = FlatRows.of(g.answer("source web/src/row.html"));
        assertTrue(html.contains("web/src/row.ts:3  Row  <app-row>"), html);
        String several = g.answer("source Same.java");
        assertTrue(several.contains("  a/p/Same.java\n  b/p/Same.java\n"), several);
        assertTrue(g.answer("source p/Nope.java").startsWith("Not found: p/Nope.java"));
        assertTrue(g.answer("used_by a/p/A.java").startsWith("Not found"));
    }

    @Test
    void aSelectorOrPipeNameAnswersForItsClass(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { Component, Directive, Pipe } from '@angular/core';
                @Component({ selector: 'app-row', template: '' })
                export class Row {}
                @Directive({ selector: 'button[appIcon]' })
                export class Icon {}
                @Pipe({ name: 'short' })
                export class ShortPipe {}
                @Component({ selector: 'app-page', imports: [Row], template: '<app-row></app-row>' })
                export class Page {}
                @Directive({ selector: '[Taken]' })
                export class Other {}
                export class Taken {}
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        assertTrue(g.answer("source app-row").startsWith("web/src/a.ts:2-3  Row\n"));
        assertTrue(g.answer("source appIcon").startsWith("web/src/a.ts:4-5  Icon\n"));
        assertTrue(g.answer("source short").startsWith("web/src/a.ts:6-7  ShortPipe\n"));
        String used = g.answer("used_by app-row");
        assertTrue(used.startsWith("target  Row  web/src/a.ts:3\n"), used);
        assertTrue(used.contains("Page"), used);
        String found = g.answer("search app-row");
        assertTrue(found.contains("web/src/a.ts:3  Row  [class]"), found);
        assertTrue(g.answer("source button").startsWith("Not found"));
        String declared = g.answer("source Taken");
        assertTrue(declared.contains("Taken") && !declared.contains("Other"), declared);
    }

    @Test
    void pathsWithParenthesesOrSpacesArePathsWithOrWithoutLines(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/src/app/(auth)/login.ts",
                "export const login = () => true;\nexport const out = () => false;\n");
        Fixtures.write(
                root,
                "src/my dir/Spaced.java",
                "package p;\npublic class Spaced {\n  public void go() {}\n}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 1));
        for (String path : new String[] {"web/src/app/(auth)/login.ts", "src/my dir/Spaced.java"}) {
            String plain = g.answer("source " + path);
            assertFalse(plain.startsWith("Not found"), path + "\n" + plain);
            assertTrue(plain.startsWith(path + ":1-"), plain);
        }
        String line = g.answer("source web/src/app/(auth)/login.ts:2");
        assertTrue(line.startsWith("web/src/app/(auth)/login.ts:2-2  out\n2: "), line);
        String range = g.answer("source src/my dir/Spaced.java:2-3");
        assertTrue(range.startsWith("src/my dir/Spaced.java:2-4  Spaced\n2: "), range);
        assertTrue(g.answer("source Order.place(Order)").contains("Order.place(Order)"));
    }
}
