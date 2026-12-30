package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** {@code source <path>.html} outlines an Angular template's landmarks. */
class TemplateOutlineTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/src/app/orders.component.ts",
                """
                import { Component, Directive } from '@angular/core';

                @Component({
                  selector: 'app-orders',
                  templateUrl: './orders.component.html',
                })
                export class OrdersComponent {
                  orders: number[] = [];
                  view = 'a';
                }

                @Component({ selector: 'app-order-row', template: '' })
                export class OrderRowComponent {}

                @Directive({ selector: '[appMark]' })
                export class MarkDirective {}
                """);
        Fixtures.write(
                root, "web/src/app/orders.component.html", String.join("\n", template()) + "\n");
        Fixtures.write(
                root,
                "web/src/app/short.component.ts",
                """
                import { Component } from '@angular/core';
                @Component({ selector: 'app-short', templateUrl: './short.component.html' })
                export class ShortComponent {}
                """);
        Fixtures.write(
                root,
                "web/src/app/short.component.html",
                "<div class=\"short\">\n  <h1>Short</h1>\n</div>\n");
        Fixtures.write(
                root,
                "web/src/app/inline.component.ts",
                """
                import { Component } from '@angular/core';
                @Component({ selector: 'app-inline', template: `<h1>Inline</h1>` })
                export class InlineComponent {}
                """);
        broken(root);
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static void broken(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/src/app/broken.component.ts",
                """
                import { Component } from '@angular/core';
                @Component({ selector: 'app-broken', templateUrl: './broken.component.html' })
                export class BrokenComponent {}
                """);
        List<String> broken = new ArrayList<>();
        broken.add("<div>");
        broken.add("  @if (open {");
        broken.add("    <h1>Broken");
        broken.add("  <app-order-row");
        for (int i = 0; i < 40; i++) {
            broken.add("<p>line</p>");
        }
        Fixtures.write(root, "web/src/app/broken.component.html", String.join("\n", broken));
    }

    private static List<String> template() {
        List<String> lines = new ArrayList<>();
        lines.add("<div class=\"page\">");
        lines.add("  <h1>Orders</h1>");
        lines.add("  <form (ngSubmit)=\"submit()\">");
        lines.add("    @if (orders.length > 0) {");
        lines.add("      <h2>Recent orders</h2>");
        lines.add(
                "      <app-order-row *ngFor=\"let o of orders\" [order]=\"o\""
                        + " appMark></app-order-row>");
        lines.add("    } @else {");
        lines.add("      <p>None</p>");
        lines.add("    }");
        lines.add("    <ng-template #empty>");
        lines.add("      <h3>Nothing here</h3>");
        lines.add("    </ng-template>");
        lines.add("    <section>");
        lines.add("      <button appMark>Go</button>");
        lines.add("    </section>");
        lines.add("  </form>");
        lines.add("  @for (o of orders; track o) {");
        lines.add("    <span>{{ o }}</span>");
        lines.add("  }");
        lines.add("  @switch (view) {");
        lines.add("    @case ('a') {");
        lines.add("      <p>A</p>");
        lines.add("    }");
        lines.add("  }");
        lines.add("  @defer {");
        lines.add("    <app-order-row></app-order-row>");
        lines.add("  }");
        while (lines.size() < 205) {
            lines.add("  <p>filler " + lines.size() + "</p>");
        }
        lines.add("</div>");
        return lines;
    }

    @Test
    void templateGivesComponentThenLandmarksInOrderWithNesting(@TempDir Path root)
            throws Exception {
        String out = FlatRows.of(project(root).answer("source web/src/app/orders.component.html"));
        assertTrue(
                out.contains("OrdersComponent  <app-orders>  template: orders.component.html"),
                out);
        assertTrue(out.contains(":2  h1 Orders\n"), out);
        assertTrue(out.contains(":3-16  form"), out);
        assertTrue(out.contains(":4-7    @if (orders.length > 0)"), out);
        assertTrue(out.contains(":5      h2 Recent orders"), out);
        assertTrue(
                out.contains(
                        ":6      *ngFor (let o of orders)"
                                + "  app-order-row -> OrderRowComponent  [appMark]\n"),
                out);
        assertTrue(out.contains(":7-9    @else"), out);
        assertTrue(out.contains(":10-12    ng-template #empty"), out);
        assertTrue(out.contains(":11      h3 Nothing here"), out);
        assertTrue(out.contains(":14    button  [appMark]\n"), out);
        assertTrue(out.contains(":17-19  @for (o of orders; track o)"), out);
        assertTrue(out.contains(":20-24  @switch (view)"), out);
        assertTrue(out.contains(":21-23    @case ('a')"), out);
        assertTrue(out.contains(":25-27  @defer"), out);
        assertTrue(out.contains(":26    app-order-row -> OrderRowComponent"), out);
        assertFalse(out.contains("filler"), out);
    }

    @Test
    void shortTemplateGivesItsCode(@TempDir Path root) throws Exception {
        String out = FlatRows.of(project(root).answer("source web/src/app/short.component.html"));
        assertTrue(out.contains("web/src/app/short.component.ts:3  ShortComponent"), out);
        assertTrue(out.contains("web/src/app/short.component.html:1-3"), out);
        assertTrue(out.contains("1: <div class=\"short\">"), out);
        assertTrue(out.contains("2:   <h1>Short</h1>"), out);
        assertFalse(out.contains("h1 Short\n"), out);
    }

    @Test
    void inlineTemplateStaysAsItIs(@TempDir Path root) throws Exception {
        project(root);
        String path = "web/src/app/inline.component.ts";
        Fixtures.writeLong(root, path, Files.readString(root.resolve(path)));
        String out = FlatRows.of(new Grammar(SourceIndex.build(root, 1)).answer("source " + path));
        assertTrue(out.contains("InlineComponent  <app-inline>  template: inline"), out);
        assertFalse(out.contains("h1 Inline"), out);
    }

    @Test
    void brokenTemplateGivesWhatCanBeReadAndNeverThrows(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = assertDoesNotThrow(() -> g.answer("source web/src/app/broken.component.html"));
        assertTrue(out.contains("BrokenComponent"), out);
        assertTrue(out.contains("h1 Broken") || out.contains("h1"), out);
    }
}
