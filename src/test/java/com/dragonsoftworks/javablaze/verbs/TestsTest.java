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

    private static String section(Lookup lookup, String target) {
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
        new Tests(lookup)
                .list(out, List.of(asked), List.of(), 1, new TestRun(Path.of(lookup.index.root)));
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
        String r = new Grammar(project(root)).answer("tests Ship.ship");
        assertTrue(r.contains("VanTest.java:1  t  [through new Van]"), r);
    }

    @Test
    void aFunctionUsedByAComponentFieldShowsTheSpecsOfTheComponent(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "web/src/cart.component.ts",
                "import { Component, computed } from '@angular/core';\n"
                        + "import { formatPrice } from './helper';\n"
                        + "@Component({ selector: 'app-cart', template: '{{ label() }}' })\n"
                        + "export class CartComponent {\n"
                        + "  readonly label = computed(() => formatPrice(1));\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/helper.ts",
                "export function formatPrice(n: number) { return '$' + n; }\n");
        Fixtures.write(
                root,
                "web/src/cart.component.spec.ts",
                "import { CartComponent } from './cart.component';\n"
                        + "it('creates', () => { expect(CartComponent).toBeTruthy(); });\n");
        String r = section(new Lookup(SourceIndex.build(root, 2)), "formatPrice");
        assertEquals(
                "tests (1)\n" + "  web/src/cart.component.spec.ts:2  [through CartComponent]\n", r);
    }

    @Test
    void aPublicMemberWithItsOwnSpecsDoesNotBringTheWholeComponent(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "web/src/cart.component.ts",
                "import { Component } from '@angular/core';\n"
                        + "@Component({ selector: 'app-cart', template: '<p></p>' })\n"
                        + "export class CartComponent {\n"
                        + "  go(): void {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/cart.component.spec.ts",
                "import { CartComponent } from './cart.component';\n"
                        + "it('creates', () => { expect(CartComponent).toBeTruthy(); });\n");
        Fixtures.write(
                root,
                "web/src/cart.go.spec.ts",
                "import { CartComponent } from './cart.component';\n"
                        + "it('goes', () => { new CartComponent().go(); });\n");
        String r = section(new Lookup(SourceIndex.build(root, 2)), "CartComponent.go");
        assertEquals("tests (1)\n  web/src/cart.go.spec.ts:2\n", r);
    }

    @Test
    void whatOnlyTemplatesUseShowsTheSpecsOfTheComponentThatRendersIt(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "web/src/item.ts",
                "import { Directive, input } from '@angular/core';\n"
                        + "@Directive({ selector: '[appItem]' })\n"
                        + "export class ItemDirective { readonly rank = input(0); }\n");
        Fixtures.write(
                root,
                "web/src/bar.ts",
                "import { Component } from '@angular/core';\n"
                        + "import { ItemDirective } from './item';\n"
                        + "@Component({ selector: 'app-bar', imports: [ItemDirective],"
                        + " template: '<b appItem [rank]=\"1\"></b>' })\n"
                        + "export class BarComponent {}\n");
        Fixtures.write(
                root,
                "web/src/page.ts",
                "import { Component } from '@angular/core';\n"
                        + "import { BarComponent } from './bar';\n"
                        + "@Component({ selector: 'app-page', imports: [BarComponent],"
                        + " template: '<app-bar />' })\n"
                        + "export class PageComponent {}\n");
        Fixtures.write(
                root,
                "web/src/page.spec.ts",
                "import { PageComponent } from './page';\n"
                        + "it('creates', () => { expect(PageComponent).toBeTruthy(); });\n");
        String far = "tests (1)\n  web/src/page.spec.ts:2  [through PageComponent]\n";
        Lookup lookup = new Lookup(SourceIndex.build(root, 2));
        assertEquals(far, section(lookup, "ItemDirective.rank"));
        assertEquals(far, section(lookup, "ItemDirective"));
        Fixtures.write(
                root,
                "web/src/bar.spec.ts",
                "import { BarComponent } from './bar';\n"
                        + "it('creates', () => { expect(BarComponent).toBeTruthy(); });\n");
        lookup = new Lookup(SourceIndex.build(root, 2));
        String near = "tests (1)\n  web/src/bar.spec.ts:2  [through BarComponent]\n";
        assertEquals(near, section(lookup, "ItemDirective.rank"));
        // its own specs are enough
        assertEquals("tests (1)\n  web/src/bar.spec.ts:2\n", section(lookup, "BarComponent"));
    }
}
