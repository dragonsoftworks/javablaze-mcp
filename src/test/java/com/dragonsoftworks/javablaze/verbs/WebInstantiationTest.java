package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An instantiation expression is the class with its type arguments. */
class WebInstantiationTest {

    @Test
    void injectGivesTheGenericInstanceFromBothForms(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { inject } from '@angular/core';
                import { Store } from '@ngrx/store';
                export interface AppState { user: { name: string }; dark: boolean; }
                export class A { private store = inject(Store<AppState>); dark$ = this.store.select(s => s.dark); }
                export class B { private store = inject<Store<AppState>>(Store); dark$ = this.store.select(s => s.dark); }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(4, 5), lines(g, "AppState.dark", "web/src/a.ts"));
    }

    @Test
    void aQueryTakesTheClassWithItsTypeArguments(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { Component, viewChild } from '@angular/core';
                export interface Order { id: number; total: number; }
                @Component({ selector: 'app-table', template: '' })
                export class Table<T> { rows: T[] = []; }
                export class Page {
                  table = viewChild(Table<Order>);
                  read() { return this.table()?.rows[0].total; }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(7), lines(g, "Order.total", "web/src/a.ts"));
    }

    private static Set<Integer> lines(Grammar g, String member, String file) {
        Set<Integer> out = new TreeSet<>();
        for (String row : FlatRows.of(g.answer("used_by " + member)).split("\n")) {
            if (row.strip().startsWith("target")) {
                continue;
            }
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
