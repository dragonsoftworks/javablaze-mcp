package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class OverloadTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "p/Post.java", "package p; public class Post {}");
        Fixtures.write(
                root,
                "p/Svc.java",
                "package p; public class Svc {\n"
                        + "  void read(String name) {}\n"
                        + "  void read(Post post) {}\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n"
                        + "  Svc svc;\n"
                        + "  void a(Post post) { svc.read(post); }\n"
                        + "  void b(String s) { svc.read(s); }\n"
                        + "  void c(Object o) { svc.read(o.get()); }\n"
                        + "  void d(java.util.List<Post> l) { l.forEach(svc::read); }\n"
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void usedByPicksTheOverloadByArgumentType(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("used_by Svc.read(Post)"));
        assertTrue(out.contains("Use.java:3"), out);
        assertFalse(out.contains("Use.java:4"), out);
        assertFalse(out.contains("overload"), out);
    }

    @Test
    void callsPicksTheOverloadTheKnownArgumentTypesFit(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Money.java", "package p; public class Money {}");
        Fixtures.write(
                root, "p/Box.java", "package p; @lombok.Data public class Box { Money amount; }");
        Fixtures.write(
                root,
                "p/Calc.java",
                "package p; public class Calc {\n"
                        + "  static void r(double d, Integer i) {}\n"
                        + "  static void r(Money m, Integer i) {}\n"
                        + "  void plus(Iterable<Money> m) {}\n"
                        + "  void plus(Money m) {}\n"
                        + "  void chk(Box b) {}\n"
                        + "  void chk(Money m) {}\n"
                        + "  void run(Box b, Money m, Calc c) {\n"
                        + "    Calc.r(m, null);\n"
                        + "    c.plus(b.getAmount());\n"
                        + "    chk(b.getAmount());\n"
                        + "  }\n"
                        + "}");
        String out =
                FlatRows.of(
                        new Grammar(SourceIndex.build(root, 2))
                                .answer("calls Calc.run(Box, Money, Calc)"));
        assertTrue(out.contains("Calc.r(Money,Integer)"), out);
        assertFalse(out.contains("Calc.r(double"), out);
        assertTrue(out.contains("Calc.plus(Money)"), out);
        assertFalse(out.contains("Calc.plus(Iterable"), out);
        assertTrue(out.contains("Calc.chk(Money)"), out);
        assertFalse(out.contains("Calc.chk(Box)"), out);
    }

    @Test
    void literalAndExpressionArgumentsPickTheirOverload(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Num.java",
                "package p; class Num {\n"
                        + "  void f(int i) {}\n"
                        + "  void f(long l) {}\n"
                        + "  void f(boolean b) {}\n"
                        + "  void f(char c) {}\n"
                        + "  void f(double d) {}\n"
                        + "  void f(float f) {}\n"
                        + "  void f(Integer i) {}\n"
                        + "  void use() {\n"
                        + "    f(1);\n"
                        + "    f(1L);\n"
                        + "    f(true);\n"
                        + "    f('c');\n"
                        + "    f(1.5);\n"
                        + "    f(1 + 2L);\n"
                        + "    f(1.0f);\n"
                        + "    f(-1);\n"
                        + "    f('c' + 1);\n"
                        + "    f(!true);\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String calls = FlatRows.of(g.answer("calls Num.use"));
        for (String sig :
                new String[] {
                    "Num.f(int)",
                    "Num.f(long)",
                    "Num.f(boolean)",
                    "Num.f(char)",
                    "Num.f(double)",
                    "Num.f(float)"
                }) {
            assertTrue(calls.contains(sig), calls);
        }
        assertTrue(FlatRows.of(g.answer("used_by Num.f(int)")).contains("Num.java:10"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(long)")).contains("Num.java:11"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(boolean)")).contains("Num.java:12"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(char)")).contains("Num.java:13"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(double)")).contains("Num.java:14"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(long)")).contains("also :15"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(float)")).contains("Num.java:16"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(int)")).contains("also :17, :18"));
        assertTrue(FlatRows.of(g.answer("used_by Num.f(boolean)")).contains("also :19"));
    }

    @Test
    void fixedAndVarargsOverloadsAreDistinctSignatures(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Var.java",
                "package p; class Var {\n"
                        + "  static void a(String s) {}\n"
                        + "  static void a(String... s) {}\n"
                        + "  static void b(String[] s) {}\n"
                        + "  void call() {\n"
                        + "    a(\"x\");\n"
                        + "    a(\"x\", \"y\");\n"
                        + "    b(new String[] {\"x\"});\n"
                        + "  }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String fixed = FlatRows.of(g.answer("used_by Var.a(String)"));
        assertTrue(fixed.contains("Var.java:6"), fixed);
        assertFalse(fixed.contains("Var.java:7"), fixed);
        String varargs = FlatRows.of(g.answer("used_by Var.a(String...)"));
        assertTrue(varargs.contains("Var.java:7"), varargs);
        assertFalse(varargs.contains("Var.java:6"), varargs);
        assertTrue(FlatRows.of(g.answer("used_by Var.a(String[])")).contains("Var.java:7"));
        assertTrue(FlatRows.of(g.answer("used_by Var.b(String[])")).contains("Var.java:8"));
        assertTrue(FlatRows.of(g.answer("used_by Var.b(String...)")).contains("Var.java:8"));
        String calls = FlatRows.of(g.answer("calls Var.call"));
        assertTrue(calls.contains("Var.a(String)"), calls);
        assertTrue(calls.contains("Var.a(String...)"), calls);
    }

    @Test
    void callsPicksTheOverloadAReferenceIsHanded(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Call.java",
                "package p; class Call {\n"
                        + "  static java.util.Optional<Call> parse(String s) { return null; }\n"
                        + "}");
        Fixtures.write(
                root,
                "p/Gram.java",
                "package p; class Gram {\n"
                        + "  String answer(String q) {\n"
                        + "    return Call.parse(q).map(this::answer).orElse(\"\");\n"
                        + "  }\n"
                        + "  String answer(Call c) { return \"\"; }\n"
                        + "}");
        String out =
                FlatRows.of(
                        new Grammar(SourceIndex.build(root, 2))
                                .answer("calls Gram.answer(String)"));
        assertTrue(out.contains("Gram.answer(Call)"), out);
    }

    @Test
    void aCallThatLeavesTheOverloadOpenIsStillACall(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/U.java",
                """
                package p;
                class Item { void touch() {} }
                class B { B add(String s) { return this; } B add(Integer i) { return this; } Item build() { return null; } }
                class U {
                  void open(ext.Foreign f) { new B().add(f.x()).build().touch(); }
                  void sum(Integer n) { new B().add(n + 1).build().touch(); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String touch = g.answer("used_by Item.touch");
        assertTrue(touch.contains("U.open") && touch.contains("U.sum"), touch);
        String add = g.answer("used_by B.add");
        assertTrue(add.contains("U.open") && add.contains("U.sum"), add);
        String number = g.answer("used_by B.add(Integer)");
        assertTrue(number.contains("U.sum") && !number.contains("U.open"), number);
        String open = g.answer("calls U.open");
        assertTrue(open.contains("B.add(String) or another overload"), open);
        String sum = g.answer("calls U.sum");
        assertTrue(sum.contains("B.add(Integer)") && !sum.contains("another"), sum);
    }

    @Test
    void superclassOverloadsCompeteWithSubclassOnes(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                """
                package p;
                class Base {
                  void put(CharSequence s) {}
                  void put(Object o) {}
                }
                """);
        Fixtures.write(
                root,
                "p/Sub.java",
                """
                package p;
                class Sub extends Base {
                  void put(String s) {}
                  void use() {
                    put("x");
                    put((Object) "y");
                    put((CharSequence) "z");
                  }
                }
                """);
        String calls = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("calls Sub.use"));
        assertTrue(calls.contains("Sub.put(String)"), calls);
        assertTrue(calls.contains("Base.put(Object)"), calls);
        assertTrue(calls.contains("Base.put(CharSequence)"), calls);
        assertFalse(calls.contains("x3"), calls);
        assertFalse(calls.contains("another overload"), calls);
    }

    @Test
    void nullPicksTheMostSpecificReferenceOverload(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/O.java",
                """
                package p;
                class O {
                  void f(int i) {}
                  void f(long l) {}
                  void f(Integer i) {}
                  void f(Object o) {}
                  void use() { f(null); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String calls = FlatRows.of(g.answer("calls O.use"));
        assertTrue(calls.contains("O.f(Integer)"), calls);
        assertFalse(calls.contains("another overload"), calls);
        assertTrue(g.answer("used_by O.f(Integer)").contains("O.use"), calls);
        assertFalse(g.answer("used_by O.f(Object)").contains("O.use"), calls);
        assertFalse(g.answer("used_by O.f(int)").contains("O.use"), calls);
    }

    @Test
    void methodAndConstructorReferencesBindByExpectedType(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Sink.java", "package p; interface Sink<T> { void accept(T t); }");
        Fixtures.write(
                root,
                "p/Base.java",
                "package p; class Base { void put(Object o) {} void put(CharSequence c) {} }");
        Fixtures.write(
                root,
                "p/Sub.java",
                "package p; class Sub extends Base {\n"
                        + "  void put(String s) {}\n"
                        + "  void use(Sub s) { Sink<String> k = s::put; }\n"
                        + "}");
        Fixtures.write(root, "p/Obj2.java", "package p; class Obj2 { Obj2() {} Obj2(int i) {} }");
        Fixtures.write(
                root,
                "p/Ref.java",
                "package p; import java.util.function.Supplier;\n"
                        + "class Ref { Supplier<Obj2> s = Obj2::new; }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by Sub.put(String)").contains("Sub.use"));
        assertFalse(g.answer("used_by Base.put(Object)").contains("Sub.use"));
        assertFalse(g.answer("used_by Base.put(CharSequence)").contains("Sub.use"));
        assertTrue(g.answer("used_by Obj2()").contains("Ref"));
        assertFalse(g.answer("used_by Obj2(int)").contains("Ref"));
        String unused = g.answer("unused");
        assertTrue(unused.contains("Obj2.<init>(int)"), unused);
        assertFalse(unused.contains("Obj2.<init>()"), unused);
    }
}
