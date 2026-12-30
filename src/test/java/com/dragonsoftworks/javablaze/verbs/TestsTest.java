package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

class TestsTest {

    static SourceIndex project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Ship.java",
                "package p; public class Ship { public void ship() {} public void idle() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Front.java",
                "package p; public class Front { void go(Ship s) { s.ship(); } }");
        Fixtures.write(
                root,
                "src/test/java/p/BaseTest.java",
                "package p;\n"
                        + "abstract class BaseTest {\n"
                        + "  @org.junit.jupiter.api.BeforeEach\n"
                        + "  void setUp() { new Front().go(new Ship()); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/SubTest.java",
                "package p; import org.junit.jupiter.api.Test;\n"
                        + "class SubTest extends BaseTest {\n"
                        + "  @Test void a() {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/test/java/p/ShipTest.java",
                "package p; import org.junit.jupiter.api.Test;\n"
                        + "class ShipTest {\n"
                        + "  void send(Ship s) { s.ship(); }\n"
                        + "  @Test void one() { send(new Ship()); }\n"
                        + "  @Test void two() { new Ship().ship(); }\n"
                        + "  @Test void three() { send(new Ship()); }\n"
                        + "  @Test void four() { send(new Ship()); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/page.component.ts",
                "import { Component } from '@angular/core';\n"
                        + "@Component({ selector: 'app-page', template: '<a"
                        + " (click)=\"go()\"></a>' })\n"
                        + "export class PageComponent {\n"
                        + "  protected go(): void {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/page.testing.ts",
                "import { PageComponent } from './page.component';\n"
                        + "export function renderPage() { return new PageComponent(); }\n");
        Fixtures.write(
                root,
                "web/src/page.spec.ts",
                "import { renderPage } from './page.testing';\n"
                        + "it('opens', () => { renderPage(); });\n");
        return SourceIndex.build(root, 2);
    }

    private static String section(Lookup lookup, String target, String... shown) {
        Tests.Target asked =
                new Tests.Target(
                        List.of(),
                        lookup.findMethods(target),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        false,
                        lookup.webSymbols(target));
        StringBuilder out = new StringBuilder();
        new Tests(lookup).section(out, asked, Set.of(shown), 1);
        return out.toString();
    }

    @Test
    void directHelperSetUpAndMainCallersReachTheTarget(@TempDir Path root) throws Exception {
        String r = section(new Lookup(project(root)), "Ship.ship");
        assertEquals(
                "tests (2)\n"
                        + "  src/test/java/p/ShipTest.java:5  two, +3\n"
                        + "  src/test/java/p/SubTest.java:3  a  [through setUp]\n",
                r);
    }

    @Test
    void theNearestThreeAreNamedAndNoTestIsZero(@TempDir Path root) throws Exception {
        for (int i = 0; i < 6; i++) {
            Fixtures.write(
                    root,
                    "src/test/java/p/More" + i + "Test.java",
                    "package p; class More"
                            + i
                            + "Test {\n"
                            + "  @org.junit.jupiter.api.Test void m() { new Front().go(new Ship());"
                            + " }\n"
                            + "}\n");
        }
        Lookup lookup = new Lookup(project(root));
        String r = section(lookup, "Ship.ship");
        assertTrue(r.startsWith("tests (8)\n") && r.endsWith("\n  +5 more (page 2)\n"), r);
        String next = new Grammar(lookup.index).answer("used_by Ship.ship page 2");
        assertTrue(
                next.matches(
                        "(?s).*used_by \\(\\d+\\)\n"
                                + "tests \\(8\\)\n"
                                + "(  src/test/java/p/\\S+  .*?\n"
                                + ")+"),
                next);
        assertTrue(next.contains("More5Test") && !next.contains("ShipTest"), next);
        assertEquals("tests (0)\n", section(lookup, "Ship.idle"));
    }

    @Test
    void aClassTheReplyAlreadyHasIsOnlyCounted(@TempDir Path root) throws Exception {
        String r = section(new Lookup(project(root)), "Ship.ship", "src/test/java/p/ShipTest.java");
        assertEquals(
                "tests (2)\n  1 in the [test] rows\n"
                        + "  src/test/java/p/SubTest.java:3  a  [through setUp]\n",
                r);
    }

    @Test
    void protectedComponentMemberShowsTheSpecsOfItsClass(@TempDir Path root) throws Exception {
        String r = section(new Lookup(project(root)), "PageComponent.go");
        assertEquals("tests (1)\n  web/src/page.spec.ts:2  [through renderPage]\n", r);
    }

    @Test
    void aConstructorOnTheWayIsNamedAsItIsWritten(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Van.java",
                "package p; public class Van { Van() { new Ship().ship(); } }");
        Fixtures.write(
                root,
                "src/test/java/p/VanTest.java",
                "package p; class VanTest { @org.junit.jupiter.api.Test void t() { new Van(); } }");
        String r = new Grammar(project(root)).answer("used_by Ship.ship");
        assertTrue(r.contains("VanTest.java:1  t  [through new Van]"), r);
    }
}
