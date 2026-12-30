package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Types narrowed by {@code instanceof}, from a union or from a base type. */
class WebNarrowingTest {

    private static final String MODEL =
            """
            export interface Order { total: number }
            export class Box<T> { item!: T; }
            export class Wrapped<T> extends Box<T> {}
            export class Shape { id = 0; }
            export class Circle extends Shape { radius = 0; }
            export class Other { id = 0; radius = 0; }
            export interface Named { name: string }
            export class Tagged implements Named { name = ''; }
            """;

    @Test
    void anEventNarrowsToItsSubtypeWithTheControlsType(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/model.ts", "export interface Order { total: number }\n");
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { FormControl, ValueChangeEvent } from '@angular/forms';
                import { Order } from './model';
                export class Watch {
                  control = new FormControl<Order | null>(null);
                  a() { this.control.events.subscribe(e => { if (e instanceof ValueChangeEvent) e.value?.total; }); }
                  b() { this.control.events.subscribe(e => { if (!(e instanceof ValueChangeEvent)) return; e.value?.total; }); }
                  c() { this.control.events.subscribe(e => { e instanceof ValueChangeEvent && e.value?.total; }); }
                  d() { this.control.events.subscribe(e => { e instanceof ValueChangeEvent ? e.value?.total : 0; }); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(5, 6, 7, 8), lines(g, "Order.total", "code.ts"));
    }

    @Test
    void instanceofNarrowsAClassOrInterfaceToItsSubtype(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/model.ts", MODEL);
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { Box, Circle, Named, Order, Other, Shape, Tagged, Wrapped } from './model';
                export class Use {
                  read(shape: Shape) { if (shape instanceof Circle) shape.radius; }
                  guard(shape: Shape) { if (!(shape instanceof Circle)) return; shape.radius; }
                  and(shape: Shape) { return shape instanceof Circle && shape.radius; }
                  ternary(shape: Shape) { return shape instanceof Circle ? shape.radius : 0; }
                  wrong(shape: Shape) { if (shape instanceof Other) shape.id; }
                  box(box: Box<Order>) { if (box instanceof Wrapped) box.item.total; }
                  named(n: Named) { if (n instanceof Tagged) n.name; }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(3, 4, 5, 6), lines(g, "Circle.radius", "code.ts"));
        assertEquals(Set.of(8), lines(g, "Order.total", "code.ts"));
        assertEquals(Set.of(9), lines(g, "Tagged.name", "code.ts"));
        assertEquals(Set.of(7), lines(g, "Shape.id", "code.ts"));
        assertFalse(FlatRows.of(g.answer("used_by Other.id")).contains("code.ts:7"));
        assertTrue(FlatRows.of(g.answer("used_by Box.item")).contains("code.ts:8"));
    }

    private static Set<Integer> lines(Grammar g, String member, String file) {
        Set<Integer> out = new TreeSet<>();
        for (String row : FlatRows.of(g.answer("used_by " + member)).split("\n")) {
            if (row.contains(file + ":")) {
                Matcher line = Pattern.compile(":(\\d+)").matcher(row);
                while (line.find()) {
                    out.add(Integer.parseInt(line.group(1)));
                }
            }
        }
        return out;
    }
}
