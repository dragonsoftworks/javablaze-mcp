package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The microsyntax of an Angular structural directive. */
class WebMicrosyntaxTest {

    @Test
    void microsyntaxKeysAndAliasesBindTheirExpressions(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { Component } from '@angular/core';
                import { AsyncPipe, NgFor } from '@angular/common';
                import { MatTableModule } from '@angular/material/table';
                import { Observable, of } from 'rxjs';
                export interface Order { id: number; status: string; }
                @Component({ selector: 'app-orders', imports: [MatTableModule, AsyncPipe, NgFor], template: `
                  <table mat-table [dataSource]="rows">
                    <tr mat-row *matRowDef="let row; columns: displayedColumns"></tr>
                  </table>
                  <li *ngFor="let o of orders$ | async as all; let i = index">{{ i }}/{{ all.length }} {{ o.status }}</li>
                ` })
                export class OrdersPage {
                  rows: Order[] = [];
                  columns = [{ key: 'id', title: 'Id' }];
                  displayedColumns = this.columns.map(c => c.key);
                  orders$: Observable<Order[]> = of([]);
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(8), lines(g, "OrdersPage.displayedColumns"));
        assertEquals(Set.of(15), lines(g, "OrdersPage.columns"));
        assertEquals(Set.of(10), lines(g, "Order.status"));
    }

    @Test
    void letsKeysAliasesAndSeparatorsKeepTheirExpressions(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { Component, Directive, Input, Pipe } from '@angular/core';
                import { AsyncPipe } from '@angular/common';
                import { Observable, of } from 'rxjs';
                export interface Item { id: number; label: string; }
                @Pipe({ name: 'pick' })
                export class PickPipe {
                  transform<T>(value: T[], at: number): T[] { return value; }
                }
                @Directive({ selector: '[appRows]' })
                export class Rows {
                  @Input() appRows: Item[] = [];
                  static ngTemplateContextGuard(d: Rows, c: unknown): c is { $implicit: Item } { return true; }
                }
                @Component({ selector: 'app-page', imports: [Rows, PickPipe, AsyncPipe], templateUrl: './a.html' })
                export class Page {
                  items: Item[] = [];
                  other: Item[] = [];
                  items$: Observable<Item[]> = of([]);
                  rows$: Observable<Item[]> = of([]);
                }
                """);
        Fixtures.write(
                root,
                "web/src/a.html",
                """
                <p *appRows="items; let row">{{ row.id }}</p>
                <p *appRows="items, let row">{{ row.label }}</p>
                <p *appRows="let row of items">{{ row.id }}</p>
                <p *appRows="let row of items | pick:1 as shown">{{ shown[0].label }}</p>
                <p *ngFor="let row of items; index as i; let first = first">{{ i }} {{ row.id }}</p>
                <p *ngIf="items as list">{{ list[0].id }}</p>
                <p *appRows="rows$ | async as rows; let row">{{ row.id }}</p>
                <p *appRows="items columns: other"></p>
                """
                        .stripLeading());
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(1, 3, 5, 6, 7), lines(g, "Item.id", "web/src/a.html"));
        assertEquals(Set.of(2, 4), lines(g, "Item.label", "web/src/a.html"));
        assertEquals(Set.of(8), lines(g, "Page.other", "web/src/a.html"));
    }

    @Test
    @Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aValueStillBeingTypedEnds(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { Component } from '@angular/core';
                @Component({ selector: 'app-a', template: `
                  <p *ngIf="shown())"></p>
                  <p *ngFor="let x of rows]; let }"></p>
                  <p *ngIf="open; else ) other"></p>
                ` })
                export class A { shown() { return true; } rows = []; open = true; }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(Set.of(3), lines(g, "A.shown"));
        assertEquals(Set.of(4), lines(g, "A.rows"));
        assertEquals(Set.of(5), lines(g, "A.open"));
    }

    @Test
    void anExpressionIsReadToItsEnd(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { Component } from '@angular/core';
                export interface Box { size: number; tag: string; tags: string[]; }
                @Component({ selector: 'app-a', templateUrl: './a.html' })
                export class A {
                  box?: Box; open = true; $other = false; _wide = false; kinds: Record<string, Box> = {};
                  pick(b: Box | undefined, test?: (b: Box) => boolean): Box { return b!; }
                }
                """);
        Fixtures.write(
                root,
                "web/src/a.html",
                """
                <p *ngIf="box?.size === 2 && $other as big; else: none">{{ big }}</p>
                <p *ngIf="!open || _wide; then some else none"></p>
                <p *ngIf="typeof box!.size !== 'number' && open"></p>
                <p *ngIf="'size' in box && open, else none"></p>
                <p *ngIf="open ? box!.size > 1_0.5 : pick(box, b => b.tag === ';').size as wide">{{ wide }}</p>
                <p *ngIf="kinds['as; let'].tag as tag">{{ tag }}</p>
                <p *ngFor="let t of box!.tags; trackBy: pick; let-x; let last = last; count as n">{{ t }}{{ n }}</p>
                <p *ngFor="let t of: box!.tags as all">{{ all.length }}</p>
                <p *ngIf="pick(box) as some; let extra">{{ some.tag }}</p>
                <p *ngIf="(box || {size: 1, tags: ['}']}).size as inner">{{ inner }}</p>
                <p *ngIf="let nothing"></p>
                <p *ngIf=""></p>
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String html = "web/src/a.html";
        assertEquals(Set.of(1, 3, 5, 10), lines(g, "Box.size", html));
        assertEquals(Set.of(5, 6, 9), lines(g, "Box.tag", html));
        assertEquals(Set.of(7, 8), lines(g, "Box.tags", html));
        assertEquals(Set.of(2, 3, 4, 5), lines(g, "A.open", html));
        assertEquals(Set.of(1), lines(g, "A.$other", html));
        assertEquals(Set.of(2), lines(g, "A._wide", html));
        assertEquals(Set.of(5, 7, 9), lines(g, "A.pick", html));
        assertEquals(Set.of(6), lines(g, "A.kinds", html));
    }

    private static Set<Integer> lines(Grammar g, String member) {
        return lines(g, member, "web/src/a.ts");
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
