package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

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

    private static String section(Lookup lookup, String target, int classes) {
        Tests.Target asked =
                new Tests.Target(
                        lookup.findMethods(target),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        false,
                        lookup.webSymbols(target));
        StringBuilder out = new StringBuilder();
        new Tests(lookup).section(out, asked, classes);
        return out.toString();
    }

    @Test
    void directHelperSetUpAndMainCallersReachTheTarget(@TempDir Path root) throws Exception {
        String r = section(new Lookup(project(root)), "Ship.ship", 20);
        assertEquals(
                "tests (2)\n"
                        + "  src/test/java/p/ShipTest.java:5  ShipTest  two, one, three, +1\n"
                        + "  src/test/java/p/SubTest.java:3  SubTest  a  [through setUp]\n",
                r);
    }

    @Test
    void classesPastTheLimitAreCountedAndNoTestIsZero(@TempDir Path root) throws Exception {
        Lookup lookup = new Lookup(project(root));
        assertTrue(section(lookup, "Ship.ship", 1).endsWith("\n  +1 more\n"));
        assertEquals("tests (0)\n", section(lookup, "Ship.idle", 5));
    }

    @Test
    void protectedComponentMemberShowsTheSpecsOfItsClass(@TempDir Path root) throws Exception {
        String r = section(new Lookup(project(root)), "PageComponent.go", 5);
        assertEquals("tests (1)\n  web/src/page.spec.ts:2  [through renderPage]\n", r);
    }
}
