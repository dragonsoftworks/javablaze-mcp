package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the libraries around Angular give: the router, NgRx and Material. */
class WebAngularLibrariesTest {

    private static final Pattern LINES = Pattern.compile("a\\.ts:(\\d+)|also ((?::\\d+(?:, )?)+)");

    @Test
    void aStreamThatStartsAtTheRouteGivesWhatItsOperatorsGive(@TempDir Path root) throws Exception {
        Grammar g =
                of(
                        root,
                        """
                        import { Component, inject } from '@angular/core';
                        import { AsyncPipe } from '@angular/common';
                        import { HttpClient } from '@angular/common/http';
                        import { ActivatedRoute } from '@angular/router';
                        import { Observable, switchMap } from 'rxjs';
                        export interface Order { id: number; status: string; }
                        export class OrderService {
                          private http = inject(HttpClient);
                          get(id: string): Observable<Order> { return this.http.get<Order>(`/api/orders/${id}`); }
                        }
                        @Component({ selector: 'app-order', imports: [AsyncPipe], template: `
                          @if (order$ | async; as order) { <h1>{{ order.status }}</h1> }
                        ` })
                        export class OrderPage {
                          private route = inject(ActivatedRoute);
                          private orders = inject(OrderService);
                          order$ = this.route.paramMap.pipe(switchMap(p => this.orders.get(p.get('id')!)));
                          constructor() { this.order$.subscribe(o => console.log(o.status)); }
                        }
                        """);
        assertEquals(List.of(12, 18), lines(g, "Order.status"));
    }

    @Test
    void operatorsTypeAStreamOfAnUnknownLibrary(@TempDir Path root) throws Exception {
        Grammar g =
                of(
                        root,
                        """
                        import { inject } from '@angular/core';
                        import { ActivatedRoute, NavigationEnd, Router } from '@angular/router';
                        import { BreakpointObserver } from '@angular/cdk/layout';
                        import { filter, map, Observable, switchMap } from 'rxjs';
                        import * as rx from 'rxjs';
                        import { z } from 'zod';
                        export interface Order { id: number; status: string; }
                        declare function get(id: string): Observable<Order>;
                        export class Page {
                          route = inject(ActivatedRoute);
                          wide = inject(BreakpointObserver);
                          constructor(private router: Router) {}
                          a() { this.route.params.pipe(switchMap(p => get(p['id']))).subscribe(o => o.status); }
                          b() { this.route.parent!.queryParams.pipe(switchMap(p => get(p['id']))).subscribe(o => o.status); }
                          c() { this.route.data.pipe(map(d => d['order'] as Order)).subscribe(o => o.status); }
                          d() { this.router.events.pipe(filter(e => e instanceof NavigationEnd), switchMap(e => get(e.url))).subscribe(o => o.status); }
                          e() { get(this.route.snapshot.paramMap.get('id')!).subscribe(o => o.status); }
                          f() { this.wide.observe('x').pipe(switchMap(() => get('1'))).subscribe(o => o.status); }
                          g() { this.wide.observe('x').pipe(rx.switchMap(() => get('1'))).subscribe(o => o.status); }
                          h() { return z.string().pipe(z.transform(() => get('1'))).subscribe((o) => o.status); }
                          i() { this.wide.observe('x').pipe(filter(o => o.status)); }
                          j() { const at = map(() => null as unknown as Order); this.wide.observe('x').pipe(at).subscribe(o => o.status); }
                        }
                        """);
        assertEquals(List.of(13, 14, 15, 16, 17, 18, 19), lines(g, "Order.status"));
    }

    /** A project of one file. */
    private static Grammar of(Path root, String code) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/a.ts", code);
        return new Grammar(SourceIndex.build(root, 2));
    }

    /** The lines of the file that use a member. */
    private static List<Integer> lines(Grammar g, String member) {
        String rows = FlatRows.of(g.answer("used_by " + member));
        rows = rows.substring(rows.indexOf("used_by"));
        TreeSet<Integer> out = new TreeSet<>();
        Matcher m = LINES.matcher(rows);
        while (m.find()) {
            String all = m.group(1) != null ? m.group(1) : m.group(2);
            for (String n : all.replace(":", "").split(", ")) {
                out.add(Integer.parseInt(n));
            }
        }
        return List.copyOf(out);
    }
}
