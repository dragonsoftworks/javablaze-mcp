package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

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

    /** The rows of an answer without its header. */
    private static List<String> rows(Grammar g, String question) {
        return FlatRows.of(g.answer(question))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(String::strip)
                .toList();
    }

    @Test
    void anArrayGoesToTheOverloadItIsASubtypeOf(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Shape.java", "package p; class Shape {}");
        Fixtures.write(root, "p/Circle.java", "package p; class Circle extends Shape {}");
        Fixtures.write(
                root,
                "p/Print.java",
                """
                package p;
                import java.io.Serializable;
                import java.util.List;
                class Print {
                  void row(String[] a) {}
                  void row(Object[] a) {}
                  void row(Object a) {}
                  void draw(Shape[] a) {}
                  void draw(Circle[] a) {}
                  void keep(Serializable a) {}
                  void keep(Object a) {}
                  void sort(int[] a) {}
                  void sort(long[] a) {}
                  <T> void sort(T[] a) {}
                  void run(String[] names, int[] counts, String[][] table, Circle[] circles, Shape[] shapes) {
                    row(names);
                    row(circles);
                    row(table);
                    row(counts);
                    row(names[0]);
                    draw(circles);
                    draw(shapes);
                    keep(counts);
                    keep(shapes[0]);
                    sort(counts);
                    sort(names);
                  }
                  void refs(List<int[]> counts, List<Circle[]> circles) {
                    counts.forEach(this::row);
                    circles.forEach(this::row);
                  }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(
                List.of(
                        "p/Print.java:16  Print.row(String[])",
                        "p/Print.java:17  Print.row(Object[]) x2  [also :18]",
                        "p/Print.java:19  Print.row(Object) x2  [also :20]",
                        "p/Print.java:21  Print.draw(Circle[])",
                        "p/Print.java:22  Print.draw(Shape[])",
                        "p/Print.java:23  Print.keep(Serializable)",
                        "p/Print.java:24  Print.keep(Object)",
                        "p/Print.java:25  Print.sort(int[])",
                        "p/Print.java:26  Print.sort(T[])"),
                rows(g, "calls Print.run"));
        assertEquals(
                List.of(
                        "p/Print.java:29  Print.row(Object)",
                        "p/Print.java:30  Print.row(Object[])"),
                rows(g, "calls Print.refs"));
    }

    @Test
    void varargsWaitUntilNoFixedOverloadFits(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Log.java",
                """
                package p;
                class Log {
                  void log(String s, Object a) {}
                  void log(String s, Object... a) {}
                  void log(String s, Throwable t) {}
                  void sum(int... a) {}
                  void sum(double... a) {}
                  void join(String s, String... a) {}
                  void join(String s, Object... a) {}
                  void lines(Exception e, Object[] all, String[] names, int[] counts) {
                    log("a", 1);
                    log("a");
                    log("a", 1, e);
                    log("a", all);
                    log("a", e);
                    sum();
                    sum(1, 2);
                    sum(counts);
                    sum(1, 2.0);
                    join("a");
                    join("a", "b");
                    join("a", names);
                    join("a", "b", 1);
                    join("a", all);
                  }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(
                List.of(
                        "p/Log.java:11  Log.log(String,Object)",
                        "p/Log.java:12  Log.log(String,Object...) x3  [also :13, :14]",
                        "p/Log.java:15  Log.log(String,Throwable)",
                        "p/Log.java:16  Log.sum(int...) x3  [also :17, :18]",
                        "p/Log.java:19  Log.sum(double...)",
                        "p/Log.java:20  Log.join(String,String...) x3  [also :21, :22]",
                        "p/Log.java:23  Log.join(String,Object...) x2  [also :24]"),
                rows(g, "calls Log.lines"));
    }

    @Test
    void aValueIsBoxedOnlyWhenNoOverloadTakesItAsItIs(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Box.java",
                """
                package p;
                class Box {
                  void box(long a) {}
                  void box(Integer a) {}
                  void box(Object a) {}
                  void num(Number a) {}
                  void num(Object a) {}
                  void boxes(Integer boxed, Long big) {
                    box(1);
                    box(boxed);
                    box(big);
                    num(1);
                    num("a");
                  }
                }
                """);
        assertEquals(
                List.of(
                        "p/Box.java:9  Box.box(long)",
                        "p/Box.java:10  Box.box(Integer)",
                        "p/Box.java:11  Box.box(Object)",
                        "p/Box.java:12  Box.num(Number)",
                        "p/Box.java:13  Box.num(Object)"),
                rows(new Grammar(SourceIndex.build(root, 2)), "calls Box.boxes"));
    }

    @Test
    void varargsCallSitesCreditOnlyOverloadsWhoseArityFits(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Pick.java",
                """
                package p;
                class Pick {
                  void pick(int i) {}
                  void pick(Integer i) {}
                  void pick(int... i) {}
                  void take(int a, String b) {}
                  void take(int a, int b) {}
                  void take(int a, int... b) {}
                  void run(Integer boxed) {
                    pick(1, 2);
                    take(1, 2, 3);
                    pick(boxed);
                  }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String calls = FlatRows.of(g.answer("calls Pick.run"));
        assertTrue(
                calls.contains("Pick.pick(int...)") && calls.contains("Pick.take(int,int...)"),
                calls);
        String integer = FlatRows.of(g.answer("used_by Pick.pick(Integer)"));
        assertFalse(integer.contains("Pick.java:10"), integer);
        assertFalse(integer.contains("Pick.java:11"), integer);
        assertTrue(integer.contains("Pick.java:12"), integer);
        assertFalse(FlatRows.of(g.answer("used_by Pick.pick(int)")).contains("Pick.java:10"));
        assertFalse(
                FlatRows.of(g.answer("used_by Pick.take(int,String)")).contains("Pick.java:11"));
        assertFalse(FlatRows.of(g.answer("used_by Pick.take(int,int)")).contains("Pick.java:11"));
        assertTrue(FlatRows.of(g.answer("used_by Pick.take(int,int...)")).contains("Pick.java:11"));
    }

    @Test
    void lambdasOfDifferentShapesPickTheirFunctionalOverload(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Submit.java",
                """
                package p;
                import java.util.concurrent.Callable;
                import java.util.function.Consumer;
                class Submit {
                  String workVal() { return "ok"; }
                  void work() {}
                  void consume(String s) {}
                  void submit(Runnable r) {}
                  void submit(Callable<String> c) {}
                  void submit(Consumer<String> c) {}
                  void run() {
                    submit(() -> work());
                    submit(() -> { work(); return "ok"; });
                    submit(() -> workVal());
                    submit(x -> consume(x));
                  }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(
                List.of(
                        "p/Submit.java:12  Submit.submit(Runnable)",
                        "p/Submit.java:12  Submit.work() x2  [also :13]",
                        "p/Submit.java:13  Submit.submit(Callable) x2  [also :14]",
                        "p/Submit.java:14  Submit.workVal()",
                        "p/Submit.java:15  Submit.consume(String)",
                        "p/Submit.java:15  Submit.submit(Consumer)"),
                rows(g, "calls Submit.run"));
        assertEquals(
                List.of("p/Submit.java:12  Submit.run()"),
                rows(g, "used_by Submit.submit(Runnable)"));
        assertEquals(
                List.of("p/Submit.java:13  Submit.run() x2  [also :14]"),
                rows(g, "used_by Submit.submit(Callable)"));
        assertEquals(
                List.of("p/Submit.java:15  Submit.run()"),
                rows(g, "used_by Submit.submit(Consumer)"));
    }

    @Test
    void aConcreteOverloadBeatsAnUnboundedGenericOne(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Emit.java",
                """
                package p;
                class Emit {
                  void emit(String s) {}
                  <T> void emit(T t) {}
                  void useA() {
                    emit("hello");
                  }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(List.of("p/Emit.java:6  Emit.emit(String)"), rows(g, "calls Emit.useA"));
        assertEquals(List.of("p/Emit.java:6  Emit.useA()"), rows(g, "used_by Emit.emit(String)"));
        assertTrue(rows(g, "used_by Emit.emit(T)").isEmpty());
    }

    @Test
    void boundedGenericOverloadsAreDistinguishedByTheirBounds(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Calc.java",
                """
                package p;
                class Num {}
                class Str {}
                class Calc {
                  <T extends Num> void calc(T t) {}
                  <T extends Str> void calc(T t) {}
                  void useB(Num n, Str s) {
                    calc(n);
                    calc(s);
                  }
                }
                """);
        SourceIndex index = SourceIndex.build(root, 2);
        ReceiverTyping typing = new ReceiverTyping(index);
        List<FMethod> calcs = index.methods("calc");
        FMethod num =
                calcs.stream()
                        .filter(m -> "Calc".equals(m.owner.simple))
                        .filter(m -> List.of("Num").equals(m.typeParams.get("T")))
                        .findFirst()
                        .orElseThrow();
        FMethod str =
                calcs.stream()
                        .filter(m -> "Calc".equals(m.owner.simple))
                        .filter(m -> List.of("Str").equals(m.typeParams.get("T")))
                        .findFirst()
                        .orElseThrow();
        List<Site> calls =
                index.sites("calc").stream().sorted(Comparator.comparingInt(s -> s.line)).toList();
        assertEquals(2, calls.size());
        assertEquals(num.line, typing.resolve(calls.get(0)).candidates().get(0).line);
        assertEquals(str.line, typing.resolve(calls.get(1)).candidates().get(0).line);
    }

    @Test
    void aConditionalTakesItsBranchesCommonSupertype(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Take.java",
                """
                package p;
                class Take {
                  void take(CharSequence s) {}
                  void take(String s) {}
                  void take(Object o) {}
                  void use(boolean flag) {
                    take(flag ? "a" : new StringBuilder("b"));
                  }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(List.of("p/Take.java:7  Take.take(CharSequence)"), rows(g, "calls Take.use"));
        assertEquals(
                List.of("p/Take.java:7  Take.use(boolean)"),
                rows(g, "used_by Take.take(CharSequence)"));
        assertTrue(rows(g, "used_by Take.take(String)").isEmpty());
        assertTrue(rows(g, "used_by Take.take(Object)").isEmpty());
    }

    @Test
    void numericConditionalsAndSwitchesFollowPromotionAndConstants(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Calc.java",
                """
                package p; class Calc {
                  void arith(double d) {} void arith(Integer i) {} void arith(int i) {} void num(short s) {} void num(char c) {} void num(int i) {}
                  void run(boolean flag, int k) {
                    arith(flag ? 1 : 1.0); arith(flag ? 1 : null); num(flag ? (short) 1 : (byte) 2); num(flag ? 'a' : 65); num(flag ? (short) 1 : 2);
                    arith(switch (k) { case 1 -> 1; default -> 1.0; }); arith(switch (k) { case 1 -> 1; default -> null; }); num(switch (k) { case 1 -> 'a'; default -> 65; }); num(switch (k) { case 1 -> (short) 1; default -> 2; });
                    arith(flag ? Integer.valueOf(1) : 2); } }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(
                List.of(
                        "p/Calc.java:4  Calc.arith(Integer) x2  [also :5]",
                        "p/Calc.java:4  Calc.arith(double) x2  [also :5]",
                        "p/Calc.java:4  Calc.num(char) x2  [also :5]",
                        "p/Calc.java:4  Calc.num(short) x2  [also :5]",
                        "p/Calc.java:6  Calc.arith(int)"),
                rows(g, "calls Calc.run"));
        assertTrue(rows(g, "used_by Calc.arith(Integer)").get(0).startsWith("p/Calc.java:4"));
    }

    @Test
    void anExceptionGoesToTheNearestHandler(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/ShopException.java",
                "package p; class ShopException extends RuntimeException {}");
        Fixtures.write(
                root,
                "p/Fail.java",
                """
                package p;
                import java.io.FileNotFoundException;
                import java.io.IOException;
                import jakarta.persistence.EntityNotFoundException;
                import org.opentest4j.AssertionFailedError;
                class Fail {
                  void fail(IOException e) {}
                  void fail(RuntimeException e) {}
                  void fail(Exception e) {}
                  void fail(Throwable e) {}
                  void tell(Exception e) {}
                  void tell(Throwable e) {}
                  void run() {
                    try {
                      go();
                    } catch (FileNotFoundException e) {
                      fail(e);
                    } catch (IllegalStateException | ShopException e) {
                      fail(e);
                    } catch (InterruptedException e) {
                      fail(e);
                    } catch (OutOfMemoryError e) {
                      fail(e);
                    } catch (EntityNotFoundException e) {
                      tell(e);
                    } catch (AssertionFailedError e) {
                      tell(e);
                    }
                  }
                  void go() {}
                }
                """);
        assertEquals(
                List.of(
                        "p/Fail.java:15  Fail.go()",
                        "p/Fail.java:17  Fail.fail(IOException)",
                        "p/Fail.java:19  Fail.fail(RuntimeException)",
                        "p/Fail.java:21  Fail.fail(Exception)",
                        "p/Fail.java:23  Fail.fail(Throwable)",
                        "p/Fail.java:25  Fail.tell(Exception)",
                        "p/Fail.java:27  Fail.tell(Throwable)"),
                rows(new Grammar(SourceIndex.build(root, 2)), "calls Fail.run"));
    }
}
