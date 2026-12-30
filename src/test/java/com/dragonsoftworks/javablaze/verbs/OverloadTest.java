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
}
