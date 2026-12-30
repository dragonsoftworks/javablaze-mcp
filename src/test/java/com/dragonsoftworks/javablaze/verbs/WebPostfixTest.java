package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

/** Postfix {@code !} after a binary or unary operator keeps its operand. */
class WebPostfixTest {

    private static final String PAGE =
            """
            import { inject, signal } from '@angular/core';
            import { HttpClient } from '@angular/common/http';
            export interface Order { id: number; status: string; total: number; }
            export class OrderPage {
              private http = inject(HttpClient);
              order?: Order;
              selected = signal<Order | null>(null);
              title() { return 'Order ' + this.order!.id; }
              isSelected(id: number) { return id === this.selected()!.id; }
              isFree() { return !this.order!.total; }
              reload() { return this.http.get<Order>('/api/orders/' + this.order!.id); }
            }
            """;

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "pom.xml",
                "<project><modelVersion>4.0.0</modelVersion><artifactId>shop</artifactId></project>");
        Fixtures.write(
                root,
                "src/main/java/shop/Shop.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                @RequestMapping("/api/orders")
                class OrderController {
                  @GetMapping("/{id}") public Object get(@PathVariable Long id) { return null; }
                }
                """);
        Fixtures.write(
                root,
                "src/app/package.json",
                "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(root, "src/app/a.ts", PAGE);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void postfixNonNullKeepsItsOperandAfterOperators(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertEquals(Set.of(8, 9, 11), lines(g, "Order.id"));
        assertEquals(Set.of(10), lines(g, "Order.total"));
        String route = FlatRows.of(g.answer("used_by GET /api/orders/{id}"));
        assertTrue(route.contains("src/app/a.ts:11"), route);
    }

    @Test
    void postfixNonNullInATemplateKeepsItsOperand(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { Component } from '@angular/core';
                export interface Order { id: number; total: number; }
                @Component({ selector: 'app-order', template: `
                  <p>{{ 'Order ' + order!.id }}</p>
                  <p [title]="!order!.total"></p>
                ` })
                export class OrderPage { order?: Order; }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(4), lines(g, "Order.id", "web/src/a.ts"));
        assertEquals(Set.of(5), lines(g, "Order.total", "web/src/a.ts"));
    }

    private static Set<Integer> lines(Grammar g, String member) {
        return lines(g, member, "src/app/a.ts");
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
