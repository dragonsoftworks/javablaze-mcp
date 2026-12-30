package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** {@code source <path>.html:lines} gives the smallest template landmark around them. */
class TemplateLinesTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{\"name\":\"w\"}");
        Fixtures.write(
                root,
                "web/src/app/card.component.ts",
                """
                import { Component } from '@angular/core';
                @Component({ selector: 'app-card', templateUrl: './card.component.html' })
                export class CardComponent {}

                @Component({ selector: 'app-order-row', template: '' })
                export class OrderRowComponent {}
                """);
        Fixtures.write(
                root,
                "web/src/app/card.component.html",
                """
                <div>
                  @if (ready) {
                    <p>one</p>
                    <app-order-row></app-order-row>
                  }
                  <p>outside</p>
                </div>
                """);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void linesInsideControlFlowGiveThatBlock(@TempDir Path root) throws Exception {
        String out = project(root).answer("source web/src/app/card.component.html:3");
        assertTrue(out.startsWith("web/src/app/card.component.html:2-5  @if (ready)\n"), out);
        assertTrue(out.contains("2:   @if (ready) {"), out);
        assertTrue(out.contains("5:   }"), out);
        String range = project(root).answer("source card.component.html:3-4");
        assertTrue(range.startsWith("web/src/app/card.component.html:2-5  @if (ready)\n"), range);
    }

    @Test
    void linesInsideAComponentGiveThatElement(@TempDir Path root) throws Exception {
        String out = project(root).answer("source card.component.html:4");
        assertTrue(
                out.startsWith(
                        "web/src/app/card.component.html:4-4  app-order-row ->"
                                + " OrderRowComponent\n4:"),
                out);
    }

    @Test
    void linesOutsideAnyLandmarkGiveTheLinesAsked(@TempDir Path root) throws Exception {
        String out = project(root).answer("source card.component.html:6");
        assertTrue("web/src/app/card.component.html:6-6\n6:   <p>outside</p>\n".equals(out), out);
    }
}
