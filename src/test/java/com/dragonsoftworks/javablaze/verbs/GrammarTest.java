package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

class GrammarTest {

    @Test
    void callersNarrowByReceiverStaticImportAndArity(@TempDir Path root) throws Exception {
        write(
                root,
                "u/Util.java",
                "package u; public class Util { public static boolean isDeleted(Order o) { return true; } }");
        write(
                root,
                "u/Order.java",
                "package u; public class Order { boolean isDeleted() { return false; } }");
        write(
                root,
                "a/Q.java",
                "package a; import u.Util; import u.Order; class Q { boolean x(Order o) { return Util.isDeleted(o); } }");
        write(
                root,
                "a/S.java",
                "package a; import static u.Util.isDeleted; import u.Order; class S { boolean y(Order o) { return isDeleted(o); } }");
        write(
                root,
                "a/R.java",
                "package a; import u.Order; class R { boolean isDeleted(Order o) { return false; } boolean z(Order o) { return isDeleted(o) || o.isDeleted(); } }");
        write(
                root,
                "a/M.java",
                "package a; import u.Util; import java.util.List; class M { long w(List<u.Order> l) { return l.stream().filter(Util::isDeleted).count(); } }");
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        String out = ask.answer("callers Util.isDeleted(Order)");
        assertTrue(out.contains("a/Q.java:1 calls Q.x"), out);
        assertTrue(out.contains("a/S.java:1 calls S.y"), out);
        assertTrue(out.contains("a/M.java:1 calls M.w (method reference)"), out);
        assertFalse(out.contains("R.java"), out);
        assertFalse(out.contains("[by name"), out);
    }

    @Test
    void lombokGetterIsACalleeTarget(@TempDir Path root) throws Exception {
        write(
                root,
                "p/Props.java",
                "package p; @lombok.Data public class Props { private String workDir; }");
        write(
                root,
                "p/Use.java",
                "package p; class Use { Props props; String r() { return props.getWorkDir(); } }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("callers Props.getWorkDir");
        assertTrue(out.contains("p/Use.java:1 calls Use.r"), out);
    }

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @Test
    void callLineIsTheMethodNameLine(@TempDir Path root) throws Exception {
        write(
                root,
                "a/E.java",
                "package a; class E {\n void m(E e) {\n e\n .x(\n 1);\n }\n void x(int i) {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("callers E.x(int)");
        assertTrue(out.contains("a/E.java:4 calls E.m"), out);
    }

    @Test
    void aFileWithSyntaxErrorsLeavesTheNextFilesBodiesRead(@TempDir Path root) throws Exception {
        write(root, "a/A.java", "package a; class A { void m() { int x = ; } }");
        write(root, "a/B.java", "package a; class B { void m(B b) { b.x(); } void x() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("callers B.x");
        assertTrue(out.contains("a/B.java:1 calls B.m"), out);
    }

    private Grammar fixture(Path root) throws Exception {
        write(root, "a/Svc.java", "package a; public interface Svc { String run(String s); }");
        write(
                root,
                "a/SvcImpl.java",
                "package a; public class SvcImpl implements Svc { public String run(String s) { return s.trim(); } }");
        write(
                root,
                "a/Use.java",
                "package a; import org.springframework.web.bind.annotation.GetMapping; import org.springframework.context.event.EventListener; import org.springframework.web.bind.annotation.RestController;"
                        + " @RestController class Use { Svc svc; @GetMapping(\"/x\") String get() { return svc.run(\"a\"); }"
                        + " @EventListener void on(String e) { get(); } }");
        write(root, "a/Top.java", "package a; class Top { String t(Use u) { return u.get(); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void nodeListsDeclarationMembersAndCounts(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("node Svc");
        assertTrue(out.contains("a/Svc.java:1 interface a.Svc"), out);
        assertTrue(out.contains("method Svc.run(String) callers 1"), out);
        assertTrue(fixture(root).answer("node Use.get").contains("callers: 2"));
    }

    @Test
    void impactWalksUpByName(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("impact Use.get");
        assertTrue(out.contains("a/Top.java:1 affects Top.t(Use)  [depth 1"), out);
        assertTrue(out.contains("affects Use.on(String)  [depth 1"), out);
    }

    @Test
    void entryPointsListRoutesAndListeners(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("entry_points");
        assertTrue(out.contains("/x"), out);
        assertTrue(out.contains("EventListener -> Use.on(String)"), out);
    }

    @Test
    void overviewAndHelpAnswer(@TempDir Path root) throws Exception {
        Grammar ask = fixture(root);
        assertTrue(ask.answer("overview").startsWith("overview — 4 files"), ask.answer("overview"));
        assertTrue(ask.answer("help").startsWith("help"), ask.answer("help"));
    }

    @Test
    void aThrowingUnitIsUnknownNotACrash(@TempDir Path root) throws Exception {
        write(root, "b/B.java", "package b; class B { void m() {} }");
        SourceIndex index = SourceIndex.build(root, 2);
        index.files().get(0).types.get(0).file = null;
        String out = new Grammar(index).answer("node B");
        assertTrue(out.contains("unknown: B (analysis failed)"), out);
        assertTrue(out.contains("Unknown: 1 unit(s) failed"), out);
    }

    @Test
    void calleesOfAnInterfaceMethodListItsImplementations(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("callees Svc.run");
        assertTrue(out.contains("a/SvcImpl.java:1 SvcImpl.run(String)  [implementation]"), out);
    }

    @Test
    void callersArePagedNotSilentlyTruncated(@TempDir Path root) throws Exception {
        write(root, "a/T.java", "package a; class T { void go() {} }");
        StringBuilder body = new StringBuilder("package a; class C { void m(T t) {");
        for (int i = 0; i < 120; i++) {
            body.append("\n t.go();");
        }
        write(root, "a/C.java", body.append(" } }").toString());
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        String out = ask.answer("callers T.go");
        assertTrue(out.contains("Found 120 "), out);
        assertEquals(100, out.lines().filter(l -> l.contains(" calls C.m")).count());
        assertTrue(out.contains("  +20 more (offset 100)"), out);
        String rest = ask.answer("callers T.go page 2");
        assertEquals(20, rest.lines().filter(l -> l.contains(" calls C.m")).count());
    }

    @Test
    void callersPagesAtTheEnginePageSize(@TempDir Path root) throws Exception {
        write(root, "shop/Target.java", "package shop; class Target { void hit() {} }");
        StringBuilder body = new StringBuilder("package shop; class Order {\n");
        for (int i = 0; i < 250; i++) {
            body.append("  void m")
                    .append(String.format("%03d", i))
                    .append("(Target t) { t.hit(); }\n");
        }
        write(root, "shop/Order.java", body.append("}\n").toString());
        Grammar ask = new Grammar(SourceIndex.build(root, 2));
        String first = ask.answer("callers Target.hit page 1");
        String second = ask.answer("callers Target.hit page 2");
        String third = ask.answer("callers Target.hit page 3");
        String past = ask.answer("callers Target.hit page 4");
        List<String> one = callerRows(first);
        List<String> two = callerRows(second);
        List<String> three = callerRows(third);
        assertEquals(100, one.size(), first);
        assertEquals(100, two.size(), second);
        assertEquals(50, three.size(), third);
        assertTrue(one.get(0).contains(" calls Order.m000"));
        assertTrue(one.get(one.size() - 1).contains(" calls Order.m099"));
        assertTrue(two.get(0).contains(" calls Order.m100"));
        assertTrue(two.get(two.size() - 1).contains(" calls Order.m199"));
        assertTrue(three.get(0).contains(" calls Order.m200"));
        assertTrue(three.get(three.size() - 1).contains(" calls Order.m249"));
        assertTrue(one.stream().noneMatch(two::contains), "pages overlap");
        assertTrue(two.stream().noneMatch(three::contains), "pages overlap");
        List<String> all = new ArrayList<>(one);
        all.addAll(two);
        all.addAll(three);
        List<String> names = all.stream().map(l -> l.substring(l.indexOf("Order.m"))).toList();
        assertEquals(names.stream().sorted().toList(), names, "rows are not in order");
        assertTrue(first.contains("  +150 more (offset 100)"), first);
        assertTrue(second.contains("  +50 more (offset 200)"), second);
        assertFalse(third.contains("more (offset"), third);
        assertTrue(past.contains("past the end"), past);
        assertEquals(0, callerRows(past).size(), past);
    }

    private static List<String> callerRows(String out) {
        return out.lines().filter(l -> l.contains(" calls Order.m")).toList();
    }

    @Test
    void searchListsDeclarationMembersAndUsesLabelled(@TempDir Path root) throws Exception {
        String out = fixture(root).answer("search Svc");
        assertTrue(out.contains("declarations — 2"), out);
        assertTrue(out.contains("a/Svc.java:1 type a.Svc"), out);
        assertTrue(out.contains("a/SvcImpl.java:1 type a.SvcImpl"), out);
        assertTrue(out.contains("members — 1"), out);
        assertTrue(out.contains("Svc.run(String) [member]"), out);
        assertTrue(out.contains("uses (by name)"), out);
    }
}
