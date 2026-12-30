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

    @Test
    void patchStateTakesAPartOfTheState(@TempDir Path root) throws Exception {
        Grammar g =
                of(
                        root,
                        """
                        import { inject } from '@angular/core';
                        import { getState, patchState, signalState, signalStore, withMethods, withState } from '@ngrx/signals';
                        interface OrdersState { loading: boolean; query: string; }
                        const initialState: OrdersState = { loading: false, query: '' };
                        export const OrdersStore = signalStore(
                          withState(initialState),
                          withMethods(store => ({
                            load() { patchState(store, { loading: true }); },
                            search(query: string) { patchState(store, () => ({ query })); },
                            both(query: string) { patchState(store, { query }, s => ({ loading: !s.loading })); },
                            read() { return getState(store).query; },
                          })),
                        );
                        export class Page {
                          store = inject(OrdersStore);
                          own = signalState(initialState);
                          busy() { return this.store.loading(); }
                          stop() { patchState(this.own, { loading: false }); return this.own.query().trim(); }
                          other(x: { loading: boolean }) { patchState(unknown(), { loading: true }); return x.loading; }
                        }
                        """);
        assertEquals(List.of(4, 8, 10, 17, 18), lines(g, "OrdersState.loading"));
        assertEquals(List.of(4, 9, 10, 11, 18), lines(g, "OrdersState.query"));
        assertEquals(List.of(4, 8, 10, 17, 18), lines(g, "OrdersStore.loading"));
        assertEquals(List.of(4, 9, 10, 11, 18), lines(g, "OrdersStore.query"));
    }

    @Test
    void entityUpdatersTakeTheEntityOfTheStore(@TempDir Path root) throws Exception {
        Grammar g =
                of(
                        root,
                        """
                        import { patchState, signalStore, type, withMethods } from '@ngrx/signals';
                        import { addEntity, setAllEntities, updateAllEntities, updateEntity, withEntities } from '@ngrx/signals/entities';
                        export interface A { id: number; b: string; }
                        export interface C { id: number; b: string; }
                        export const Store = signalStore(
                          withEntities<A>(),
                          withEntities({ entity: type<C>(), collection: 'c' }),
                          withMethods(store => ({
                            one(id: number) { patchState(store, updateEntity({ id, changes: { b: 'x' } })); },
                            fn(id: number) { patchState(store, updateEntity({ id, changes: a => ({ b: a.b }) })); },
                            add() { patchState(store, addEntity({ id: 1, b: 'x' })); },
                            all(l: number[]) { patchState(store, setAllEntities(l.map(id => ({ id, b: 'x' })))); },
                            every() { patchState(store, updateAllEntities({ b: 'x' })); },
                            named(id: number) { patchState(store, updateEntity({ id, changes: { b: 'x' } }, { collection: 'c' })); },
                          })),
                        );
                        """);
        assertEquals(List.of(9, 10, 11, 12, 13), lines(g, "A.b"));
        assertEquals(List.of(), lines(g, "C.b"));
    }

    @Test
    void ngrxTypesWhatSeveralCreatorsAndSelectorsGive(@TempDir Path root) throws Exception {
        Grammar g =
                of(
                        root,
                        """
                        import { inject } from '@angular/core';
                        import { Actions, ofType } from '@ngrx/effects';
                        import { mapResponse, tapResponse } from '@ngrx/operators';
                        import { ActionReducerMap, createAction, createSelector, props } from '@ngrx/store';
                        import { map, Observable } from 'rxjs';
                        export interface Order { id: number; status: string; }
                        export interface AppState { orders: Order[]; sel: Order | null; }
                        export const added = createAction('[Order] Added', props<{ order: Order }>());
                        export const saved = createAction('[Order] Saved', props<{ order: Order; at: number }>());
                        export const selOrders = (s: AppState) => s.orders;
                        export const selOne = (s: AppState) => s.sel;
                        export const selSame = createSelector([selOrders, selOne], (all, one) =>
                          all.filter(o => o.status
                            === one?.status));
                        export const reducers: ActionReducerMap<AppState> = {
                          orders: (s = []) => s.filter(o => o.status), sel: (s = null) => s };
                        export const none = createSelector([selOrders], (all) => all.status);
                        export class Fx {
                          private actions$ = inject(Actions);
                          both$ = this.actions$.pipe(ofType(added, saved), map(a => a.order.status));
                          load(o$: Observable<Order>) { return o$.pipe(tapResponse({ next: o => console.log(o.status), error: console.error })); }
                          old(o$: Observable<Order>) { return o$.pipe(tapResponse(o => console.log(o.status), e => e.status)); }
                          to(o$: Observable<Order>) { return o$.pipe(mapResponse({ next: o => [o], error: () => 1 })).subscribe(l => l[0].status); }
                          one(s: AppState) { return selSame(s).map(o => o.status); }
                          made(): ReturnType<typeof added | typeof saved> { return null!; }
                          use() { return this.made().order.status; }
                        }
                        """);
        assertEquals(List.of(13, 14, 16, 20, 21, 22, 23, 24, 26), lines(g, "Order.status"));
        assertEquals(List.of(10, 16), lines(g, "AppState.orders"));
    }

    @Test
    void materialDialogsAndTablesHoldWhatTheyAreMadeFor(@TempDir Path root) throws Exception {
        Grammar g =
                of(
                        root,
                        """
                        import { Component, Inject, inject } from '@angular/core';
                        import { MAT_DIALOG_DATA, MatDialog, MatDialogRef } from '@angular/material/dialog';
                        import { MatTableDataSource, MatTableModule } from '@angular/material/table';
                        import { SelectionModel } from '@angular/cdk/collections';
                        export interface Order { id: number; status: string; }
                        @Component({ selector: 'app-edit', template: `` })
                        export class EditDialog {
                          ref = inject<MatDialogRef<EditDialog, Order>>(MatDialogRef);
                          data = inject<Order>(MAT_DIALOG_DATA);
                          any = inject(MAT_DIALOG_DATA);
                          constructor(@Inject(MAT_DIALOG_DATA) private old: Order) {}
                          show() { return this.data.status
                            + this.old.status; }
                          none() { return this.any.status; }
                          done() { this.ref.close({ id: 1, status: 'x' }); }
                        }
                        @Component({ selector: 'app-orders', imports: [MatTableModule], template: `` })
                        export class OrdersPage {
                          private dialog = inject(MatDialog);
                          rows = new MatTableDataSource<Order>([]);
                          of = new MatTableDataSource([] as Order[]);
                          picked = new SelectionModel<Order>(true, []);
                          constructor() { this.rows.filterPredicate = (o, text) => o.status.includes(text); }
                          open() { return this.rows.data.filter(o => o.status === 'OPEN'); }
                          edit() { this.dialog.open<EditDialog, void, Order>(EditDialog).afterClosed().subscribe(o => console.log(o?.status)); }
                          inst() { return this.dialog.open(EditDialog).componentInstance.data.status; }
                          fill() { this.rows.data = [{ id: 1, status: 'x' }]; return this.of.data[0]; }
                          all() { return this.of.filteredData.map(o => o.status); }
                          sel() { return this.picked.selected.map(o => o.status); }
                          result() { this.dialog.open(EditDialog).afterClosed().subscribe(o => o.status); }
                        }
                        """);
        assertEquals(List.of(12, 13, 15, 23, 24, 25, 26, 27, 28, 29), lines(g, "Order.status"));
    }

    @Test
    void aRowOfATableHasTheTypeOfItsSource(@TempDir Path root) throws Exception {
        Grammar g =
                of(
                        root,
                        """
                        import { Component } from '@angular/core';
                        import { AsyncPipe } from '@angular/common';
                        import { DataSource } from '@angular/cdk/collections';
                        import { MatTableDataSource, MatTableModule } from '@angular/material/table';
                        import { Observable } from 'rxjs';
                        export interface Order { id: number; status: string; lines: Line[]; }
                        export interface Line { id: number; status: string; }
                        class Orders extends DataSource<Order> { }
                        @Component({ selector: 'app-orders', imports: [AsyncPipe, MatTableModule], template: `
                          <table mat-table [dataSource]="rows">
                            <ng-container matColumnDef="status">
                              <th mat-header-cell *matHeaderCellDef="let row">{{ row.status }}</th>
                              <td mat-cell *matCellDef="let row; let i = index">{{ row.status }}
                                <table mat-table [dataSource]="row.lines">
                                  <td mat-cell *matCellDef="let line">{{ line.status }}</td>
                                </table>
                              </td>
                              <td *matCellDef="let after">{{ after.status }}</td>
                            </ng-container>
                            <tr mat-row *matRowDef="let row; columns: cols" (click)="open(row.status)"></tr>
                          </table>
                          <mat-table [dataSource]="plain"><mat-cell *matCellDef="let row">{{ row.status }}</mat-cell></mat-table>
                          <cdk-table [dataSource]="rows$"><ng-template cdkCellDef let-row>{{ row.status }}</ng-template></cdk-table>
                          <mat-table [dataSource]="own"><mat-cell *matCellDef="let row">{{ row.status }}</mat-cell></mat-table>
                          <mat-table [dataSource]="(rows$ | async) ?? []"><mat-cell *matCellDef="let row">{{ row.id }}</mat-cell></mat-table>
                          <mat-table [dataSource]="what"><mat-cell *matCellDef="let row">{{ row.status }}</mat-cell></mat-table>
                          <mat-cell *matCellDef="let row">{{ row.status }}</mat-cell>
                        ` })
                        export class OrdersPage {
                          rows = new MatTableDataSource<Order>([]);
                          plain: Order[] = [];
                          rows$!: Observable<Order[]>;
                          own = new Orders();
                          what: any;
                          cols = ['status'];
                          open(s: string) {}
                        }
                        """);
        assertEquals(List.of(13, 18, 20, 22, 23, 24), lines(g, "Order.status"));
        assertEquals(List.of(25), lines(g, "Order.id"));
        assertEquals(List.of(15), lines(g, "Line.status"));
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
