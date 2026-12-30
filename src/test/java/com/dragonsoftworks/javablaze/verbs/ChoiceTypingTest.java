package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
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
}
