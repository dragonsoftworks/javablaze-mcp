package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

class GrammarTest {

    @Test
    void callersNarrowByReceiverStaticImportAndArity(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "u/Util.java",
                "package u; public class Util { public static boolean isDeleted(Order o) { return"
                        + " true; } }");
        Fixtures.write(
                root,
                "u/Order.java",
                "package u; public class Order { boolean isDeleted() { return false; } }");
        Fixtures.write(
                root,
                "a/Q.java",
                "package a; import u.Util; import u.Order; class Q { boolean x(Order o) { return"
                        + " Util.isDeleted(o); } }");
        Fixtures.write(
                root,
                "a/S.java",
                "package a; import static u.Util.isDeleted; import u.Order; class S { boolean"
                        + " y(Order o) { return isDeleted(o); } }");
        Fixtures.write(
                root,
                "a/R.java",
                "package a; import u.Order; class R { boolean isDeleted(Order o) { return false; }"
                        + " boolean z(Order o) { return isDeleted(o) || o.isDeleted(); } }");
        Fixtures.write(
                root,
                "a/M.java",
                "package a; import u.Util; import java.util.List; class M { long w(List<u.Order> l)"
                        + " { return l.stream().filter(Util::isDeleted).count(); } }");
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        String out = ask.answer("used_by Util.isDeleted(Order)");
        assertTrue(out.contains("a/Q.java:1  Q.x"), out);
        assertTrue(out.contains("a/S.java:1  S.y"), out);
        assertTrue(out.contains("a/M.java:1  M.w"), out);
        assertFalse(out.contains("R.java"), out);
        assertFalse(out.contains("[by name"), out);
    }

    @Test
    void lombokGetterIsACalledTarget(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Props.java",
                "package p; @lombok.Data public class Props { private String workDir; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use { Props props; String r() { return props.getWorkDir(); } }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by Props.getWorkDir");
        assertTrue(out.contains("p/Use.java:1  Use.r"), out);
    }

    @Test
    void callLineIsTheMethodNameLine(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "a/E.java",
                "package a; class E {\n void m(E e) {\n e\n .x(\n 1);\n }\n void x(int i) {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by E.x(int)");
        assertTrue(out.contains("a/E.java:4  E.m"), out);
    }

    @Test
    void aFileWithSyntaxErrorsLeavesTheNextFilesBodiesRead(@TempDir Path root) throws Exception {
        Fixtures.write(root, "a/A.java", "package a; class A { void m() { int x = ; } }");
        Fixtures.write(
                root, "a/B.java", "package a; class B { void m(B b) { b.x(); } void x() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("used_by B.x");
        assertTrue(out.contains("a/B.java:1  B.m"), out);
    }

    private Grammar fixture(Path root) throws Exception {
        Fixtures.write(
                root, "a/Svc.java", "package a; public interface Svc { String run(String s); }");
        Fixtures.write(
                root,
                "a/SvcImpl.java",
                "package a; public class SvcImpl implements Svc { public String run(String s) {"
                        + " return s.trim(); } }");
        Fixtures.write(
                root,
                "a/Use.java",
                "package a; import org.springframework.web.bind.annotation.GetMapping; import"
                        + " org.springframework.context.event.EventListener; import"
                        + " org.springframework.web.bind.annotation.RestController; @RestController"
                        + " class Use { Svc svc; @GetMapping(\"/x\") String get() { return"
                        + " svc.run(\"a\"); } @EventListener void on(String e) { get(); } }");
        Fixtures.write(
                root, "a/Top.java", "package a; class Top { String t(Use u) { return u.get(); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void usedByWalksUpByName(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("used_by Use.get");
        assertTrue(out.contains("a/Top.java:1  Top.t(Use)"), out);
        assertTrue(out.contains("a/Use.java:1  Use.on(String)"), out);
    }

    @Test
    void entryPointsListRoutesAndListeners(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("entry_points");
        assertTrue(out.contains("/x"), out);
        assertTrue(out.contains("EventListener -> Use.on(String)"), out);
    }

    @Test
    void callsOfAnInterfaceMethodListItsImplementations(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("calls Svc.run");
        assertTrue(out.contains("a/SvcImpl.java:1  SvcImpl.run(String)"), out);
    }

    @Test
    void usedByPagesAtTheEnginePageSize(@TempDir Path root) throws Exception {
        Fixtures.write(root, "shop/Target.java", "package shop; class Target { void hit() {} }");
        StringBuilder body = new StringBuilder("package shop; class Order {\n");
        for (int i = 0; i < 250; i++) {
            body.append("  void m")
                    .append(String.format("%03d", i))
                    .append("(Target t) { t.hit(); }\n");
        }
        Fixtures.write(root, "shop/Order.java", body.append("}\n").toString());
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        String first = ask.answer("used_by Target.hit page 1");
        assertTrue(first.contains("used_by (250)"), first);
        String second = ask.answer("used_by Target.hit page 2");
        String third = ask.answer("used_by Target.hit page 3");
        String past = ask.answer("used_by Target.hit page 4");
        List<String> one = callerRows(first);
        List<String> two = callerRows(second);
        List<String> three = callerRows(third);
        assertEquals(100, one.size(), first);
        assertEquals(100, two.size(), second);
        assertEquals(50, three.size(), third);
        assertTrue(one.get(0).contains("Order.m000"));
        assertTrue(one.get(one.size() - 1).contains("Order.m099"));
        assertTrue(two.get(0).contains("Order.m100"));
        assertTrue(two.get(two.size() - 1).contains("Order.m199"));
        assertTrue(three.get(0).contains("Order.m200"));
        assertTrue(three.get(three.size() - 1).contains("Order.m249"));
        assertTrue(one.stream().noneMatch(two::contains), "pages overlap");
        assertTrue(two.stream().noneMatch(three::contains), "pages overlap");
        List<String> all = new ArrayList<>(one);
        all.addAll(two);
        all.addAll(three);
        List<String> names = all.stream().map(l -> l.substring(l.indexOf("Order.m"))).toList();
        assertEquals(names.stream().sorted().toList(), names, "rows are not in order");
        assertTrue(first.contains("  +150 more (page 2)"), first);
        assertTrue(second.contains("  +50 more (page 3)"), second);
        assertFalse(third.contains("more (page"), third);
        assertTrue(past.contains("past the end"), past);
        assertEquals(0, callerRows(past).size(), past);
    }

    private String lookupDotStar(Path root) throws Exception {
        return fixture(root).answer("search Svc.*");
    }

    private static List<String> callerRows(String out) {
        return out.lines().filter(l -> l.contains("  Order.m")).toList();
    }

    @Test
    void anyRouteIsATargetForUsedByAndCalls(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Orders.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController\n"
                        + "public class Orders {\n"
                        + "  @RequestMapping(\"/orders\") void list() {}\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String used = g.answer("used_by ANY /orders");
        assertFalse(used.contains("Not found"), used);
        assertTrue(used.contains("Orders.list"), used);
        String calls = g.answer("calls ANY /orders");
        assertFalse(calls.contains("Not found"), calls);
        assertTrue(calls.contains("Orders.list"), calls);
    }

    @Test
    void searchListsDeclarationsAndMembers(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("search Svc");
        assertTrue(out.contains("declarations (2)"), out);
        assertTrue(out.contains("a/Svc.java:1  Svc (1 member)"), out);
        // the field named svc matches by its name; a matched type's methods stay behind its count
        assertTrue(out.contains("members (1)"), out);
        assertTrue(out.contains("Use.svc"), out);
        assertFalse(out.contains("Svc.run(String)"), out);
        assertTrue(lookupDotStar(root).contains("Svc.run(String)"));
        assertFalse(out.contains("uses"), out);
    }
}
