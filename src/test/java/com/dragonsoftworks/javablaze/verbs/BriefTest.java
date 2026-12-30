package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class BriefTest {

    private static final String SRC = "src/main/java/p/";

    private static Grammar project(Path root) throws Exception {
        StringBuilder big = new StringBuilder("package p;\n\npublic class Big {\n");
        big.append("    private int count;\n\n");
        big.append("    void one() {\n        count++;\n        two();\n    }\n\n");
        big.append("    void two() {}\n");
        for (int i = 0; i < 60; i++) {
            big.append("    void filler").append(i).append("() {}\n");
        }
        big.append("}\n");
        Fixtures.write(root, SRC + "Big.java", big.toString());
        Fixtures.write(
                root,
                SRC + "Small.java",
                "package p;\n\npublic class Small {\n    void go() {}\n}\n");
        Fixtures.write(root, "src/main/java/a/Twin.java", "package a; public class Twin {}");
        Fixtures.write(root, "src/main/java/b/Twin.java", "package b; public class Twin {}");
        Fixtures.write(
                root,
                "src/main/java/a/Pair.java",
                "package a; public class Pair { void run() {} }");
        Fixtures.write(
                root,
                "src/main/java/b/Pair.java",
                "package b; public class Pair { void run() {} }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static int count(String text, String part) {
        return (text.length() - text.replace(part, "").length()) / part.length();
    }

    @Test
    void theFirstLineSaysTargetsAndCodeLines(@TempDir Path root) throws Exception {
        String r = project(root).answer("brief Big.{one,two}");
        assertTrue(r.startsWith("brief: 2 targets, 5 code lines\n## code\n"), r);
    }

    @Test
    void codeIsShownOnce(@TempDir Path root) throws Exception {
        String r = project(root).answer("brief Small.go, Small, src/main/java/p/Small.java:4");
        assertEquals(1, count(r, "void go() {}"), r);
    }

    @Test
    void aLongTypeAndAFileAreOutlines(@TempDir Path root) throws Exception {
        String r = project(root).answer("brief Big, Big.one, " + SRC + "Small.java");
        assertTrue(r.contains("two()") && !r.contains("void two()"), r);
        assertEquals(0, count(r, "one(): void"), r);
        assertEquals(1, count(r, "void one()"), r);
        assertTrue(r.contains("go(): void"), r);
    }

    @Test
    void problemsAreAllThatIsSaid(@TempDir Path root) throws Exception {
        Grammar.Briefed r =
                project(root).brief("brief Big.one, Twin, Pair.run, Nothing").orElseThrow();
        assertTrue(r.failed(), r.text());
        assertTrue(r.text().contains("2 types are named Twin"), r.text());
        assertTrue(r.text().contains("Pair.run names several types or files"), r.text());
        assertTrue(r.text().contains("Not found: Nothing"), r.text());
        assertFalse(r.text().contains("## code"), r.text());
    }

    @Test
    void aLongTypeAroundAMemberIsOutlinedOnce(@TempDir Path root) throws Exception {
        String r = project(root).answer("brief Big.{one,two}, Small.go");
        String around = r.substring(r.indexOf("## around"));
        assertEquals(1, count(r, "## around"), r);
        assertTrue(around.contains("filler0(): void"), r);
        assertFalse(around.contains("one(): void") || around.contains("two(): void"), r);
        assertFalse(around.contains("count: int") || around.contains("Small"), r);
    }

    @Test
    void aLongWebClassAroundAMemberIsOutlined(@TempDir Path root) throws Exception {
        StringBuilder page = new StringBuilder("export class Page {\n  go() {}\n");
        for (int i = 0; i < 60; i++) {
            page.append("  filler").append(i).append("() {}\n");
        }
        Fixtures.write(root, "web/src/page.ts", page.append("}\n").toString());
        String r = project(root).answer("brief Page.go");
        assertTrue(r.contains("## around") && r.contains("filler59"), r);
    }

    @Test
    void whatNoLongerFitsIsNamed(@TempDir Path root) throws Exception {
        String body = "        int a = 0;\n".repeat(1600);
        Fixtures.write(
                root,
                SRC + "Huge.java",
                "package p;\npublic class Huge {\n    void run() {\n" + body + "    }\n}\n");
        String r = project(root).answer("brief Huge.run");
        assertTrue(r.contains("[not shown: 1602 lines]"), r);
    }

    private static Grammar used(Path root) throws Exception {
        Fixtures.write(
                root,
                SRC + "Shop.java",
                "package p;\n\npublic class Shop {\n    void ship() {}\n\n    void get() {}\n}\n");
        Fixtures.write(
                root,
                SRC + "Desk.java",
                "package p;\n\n"
                        + "class Desk {\n"
                        + "    void both(Shop s) {\n"
                        + "        s.ship();\n"
                        + "        s.get();\n"
                        + "    }\n\n"
                        + "    void one(Shop s) {\n"
                        + "        s.get();\n"
                        + "    }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/ShopTest.java",
                "package p; class ShopTest {\n"
                        + "  @org.junit.jupiter.api.Test void ships() { new Shop().ship(); }\n"
                        + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aUserOfSeveralTargetsIsNamedOnce(@TempDir Path root) throws Exception {
        String r = used(root).answer("brief Shop.{ship,get}");
        assertEquals(1, count(r, "Desk.both"), r);
        assertTrue(r.contains("[uses Shop.ship, Shop.get]"), r);
        assertTrue(r.contains("Desk.one"), r);
        assertFalse(
                r.substring(r.indexOf("## used by"), r.indexOf("## tests")).contains("Test"), r);
    }

    @Test
    void aUserShownAsCodeIsNoRow(@TempDir Path root) throws Exception {
        String r = used(root).answer("brief Shop.get, Desk.one");
        assertEquals(1, count(r, "Desk.one"), r);
    }

    @Test
    void theTestsOfAllTargetsFollow(@TempDir Path root) throws Exception {
        String r = used(root).answer("brief Shop.{ship,get}");
        assertTrue(r.contains("## tests\n  src/test/java/p/ShopTest.java:2  ships\n"), r);
    }

    @Test
    void testsThatOnlyReachATargetFillUpAShortList(@TempDir Path root) throws Exception {
        used(root);
        for (int i = 0; i < 7; i++) {
            Fixtures.write(
                    root,
                    "src/test/java/p/Desk" + i + "Test.java",
                    "package p; class Desk"
                            + i
                            + "Test {\n"
                            + "  @org.junit.jupiter.api.Test void one() { new Desk().one(null); }\n"
                            + "}\n");
        }
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String reached = g.answer("brief Shop.get");
        assertEquals(5, count(reached, "[through Desk.one"), reached);
        assertTrue(reached.contains("  +2 more\n"), reached);
        String used = g.answer("brief Desk.one");
        assertEquals(7, count(used, "Test.java:2"), used);
    }

    @Test
    void theLinesOfAMethodStandForIt(@TempDir Path root) throws Exception {
        String r = used(root).answer("brief " + SRC + "Shop.java:4");
        assertTrue(r.contains("Desk.both") && r.contains("## tests"), r);
    }

    @Test
    void aTemplateGivesItsLandmarksAndItsLinesTheOneAroundThem(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/src/page.component.ts",
                "import { Component } from '@angular/core';\n"
                        + "@Component({ selector: 'app-page',"
                        + " templateUrl: './page.component.html' })\n"
                        + "export class PageComponent {}\n");
        Fixtures.write(
                root,
                "web/src/page.component.html",
                "<form>\n  <p>in</p>\n</form>\n" + "<p>filler</p>\n".repeat(40));
        Grammar g = project(root);
        String page = g.answer("brief page.component.html");
        assertTrue(page.contains(":1-3  form") && !page.contains("filler"), page);
        String part = g.answer("brief page.component.html:2");
        assertTrue(part.contains("3 code lines") && part.contains("3: </form>"), part);
    }

    @Test
    void theOtherQuestionsAreNoBrief(@TempDir Path root) throws Exception {
        assertTrue(project(root).brief("source Small").isEmpty());
    }
}
