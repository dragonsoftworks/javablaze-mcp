package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The overload a conditional or a switch expression picks, as javac picks it. */
class ChoiceTypingTest {

    /** Each choice, and the parameter type of the overload javac takes for it. */
    private static final List<String> CHOICES =
            List.of(
                    "f ? (byte) 1 : (short) 2 -> short",
                    "f ? 'a' : -1 -> int",
                    "f ? 'a' : 60 + 5 -> char",
                    "f ? 1 : 2L -> long",
                    "f ? null : true -> Boolean",
                    "f ? Boolean.TRUE : false -> boolean",
                    "f ? (byte) 1 : 200 -> int",
                    "f ? (byte) 1 : 1 << 4 -> byte",
                    "f ? 1 : \"x\" -> Object",
                    "f ? 1 : 2 -> int",
                    "f ? (short) 1 : ~0 -> short",
                    "f ? 'a' : k -> int",
                    "f ? n : 0 -> int",
                    "f ? n : null -> Integer",
                    "f ? (byte) 1 : 9 % 5 * 2 - 3 -> byte",
                    "f ? 'a' : 70000 / 7 -> char",
                    "f ? 'a' : 0x41 | 2 -> char",
                    "Long.MIN_VALUE -> long",
                    "switch (k) { case 1 -> 'a'; case 2 -> 66; default -> 'c'; } -> int");

    private static List<String> rows(Grammar g, String question) {
        return FlatRows.of(g.answer(question))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(String::strip)
                .toList();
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
                        "p/Calc.java:4  Calc.num(char)",
                        "p/Calc.java:4  Calc.num(short)",
                        "p/Calc.java:5  Calc.num(int)",
                        "p/Calc.java:6  Calc.arith(int)"),
                rows(g, "calls Calc.run"));
        assertTrue(rows(g, "used_by Calc.arith(Integer)").get(0).startsWith("p/Calc.java:4"));
    }

    @Test
    void aChoiceTakesTheOverloadJavacTakes(@TempDir Path root) throws Exception {
        List<String> types =
                List.of(
                        "byte", "short", "char", "int", "long", "boolean", "Boolean", "Integer",
                        "Object");
        StringBuilder code = new StringBuilder("package p; class Pick {\n");
        for (String c : CHOICES) {
            code.append("  void c")
                    .append(CHOICES.indexOf(c))
                    .append("(boolean f, int k, Integer n) { pick(");
            code.append(c, 0, c.lastIndexOf(" -> ")).append("); }\n");
        }
        types.forEach(t -> code.append("  void pick(").append(t).append(" x) {}\n"));
        Fixtures.write(root, "p/Pick.java", code.append("}\n").toString());
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        for (int i = 0; i < CHOICES.size(); i++) {
            String choice = CHOICES.get(i);
            String type = choice.substring(choice.lastIndexOf(" -> ") + 4);
            assertEquals(
                    List.of("p/Pick.java:" + (i + 2) + "  Pick.pick(" + type + ")"),
                    rows(g, "calls Pick.c" + i),
                    choice);
        }
    }

    private static Grammar shapes(Path root, String use) throws Exception {
        Fixtures.write(root, "p/Shape.java", "package p; interface Shape { void draw(); }");
        Fixtures.write(root, "p/Named.java", "package p; interface Named { void name(); }");
        for (String type : List.of("Circle", "Square")) {
            Fixtures.write(
                    root,
                    "p/" + type + ".java",
                    "package p; class "
                            + type
                            + " implements Shape, Named { public void draw() {}"
                            + " public void name() {} }");
        }
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; import java.util.*; import java.util.stream.*;\n"
                        + "class Use {\n"
                        + use
                        + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void anElementOfAChoiceHasTheTypeItsBranchesShare(@TempDir Path root) throws Exception {
        List<String> forms =
                List.of(
                        "(f ? circles : squares).get(0).",
                        "(f ? circles : squares).iterator().next().",
                        "(f ? byC : byS).get(1).",
                        "(f ? byC : byS).values().iterator().next().",
                        "(f ? oc : os).get().",
                        "(f ? oc : os).orElseThrow().",
                        "(f ? circles : squares).stream().findFirst().get().",
                        "(switch (k) { case 1 -> circles; default -> squares; }).get(0).",
                        "var x = f ? circles : squares; x.get(0).",
                        "var y = f ? circles : squares; for (var e : y) e.",
                        "for (var e : f ? circles : squares) e.",
                        "(f ? circles : squares).forEach(e -> e.",
                        "(f ? circles : squares).stream().forEach(e -> e.",
                        "(f ? ac : as)[0].",
                        "(f ? nested : other).get(0).get(0).");
        StringBuilder use = new StringBuilder();
        for (int i = 0; i < forms.size(); i++) {
            for (String called : List.of("draw", "name")) {
                String body = forms.get(i);
                use.append("  void ").append(called).append(i);
                use.append(
                        "(boolean f, int k, List<Circle> circles, List<Square> squares,"
                                + " Map<Integer, Circle> byC, Map<Integer, Square> byS,"
                                + " Optional<Circle> oc, Optional<Square> os, Circle[] ac,"
                                + " Square[] as, List<List<Circle>> nested,"
                                + " List<List<Square>> other) { ");
                use.append(body).append(called).append("()");
                use.append(body.endsWith("e -> e.") ? ");" : ";").append(" }\n");
            }
        }
        Grammar g = shapes(root, use.toString());
        for (String called : List.of("Shape.draw", "Named.name")) {
            String users = g.answer("used_by " + called);
            String method = called.substring(called.indexOf('.') + 1);
            List<String> missing = new ArrayList<>();
            for (int i = 0; i < forms.size(); i++) {
                if (!users.contains("Use." + method + i + "(")) {
                    missing.add(forms.get(i));
                }
            }
            assertEquals(List.of(), missing, users);
        }
    }

    @Test
    void aChoiceFitsTheOverloadsThatItsSharedTypesFit(@TempDir Path root) throws Exception {
        Grammar g =
                shapes(
                        root,
                        "  void any(Object o) {}\n"
                                + "  void any(String s) {}\n"
                                + "  void shape(Object o) {}\n"
                                + "  void shape(Shape s) {}\n"
                                + "  void all(Iterable<? extends Shape> s) {}\n"
                                + "  void all(String s) {}\n"
                                + "  void use(boolean f, Circle c, Square s, List<Circle> cs,"
                                + " Set<Square> ss) {\n"
                                + "    any(f ? c : s);\n"
                                + "    shape(f ? c : s);\n"
                                + "    all(f ? cs : ss);\n"
                                + "    (f ? (f ? c : s) : c).draw();\n"
                                + "  }\n");
        List<String> rows = rows(g, "calls Use.use");
        String out = String.join("\n", rows);
        assertTrue(out.contains("Use.any(Object)") && !out.contains("any(String)"), out);
        assertTrue(out.contains("Use.shape(Shape)") && !out.contains("shape(Object)"), out);
        assertTrue(out.contains("Use.all(Iterable)"), out);
        assertTrue(out.contains("Shape.draw"), out);
    }
}
