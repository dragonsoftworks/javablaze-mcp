package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

/** Types that flow through the functions and classes of web libraries. */
class WebLibraryTypesTest {

    private static final String HEAD =
            """
            import { Observable, BehaviorSubject, of, from, zip, forkJoin, combineLatest, map,
            filter, tap, switchMap, shareReplay, withLatestFrom, scan, toArray, catchError,
            startWith, distinctUntilChanged, debounceTime, takeUntil, first } from 'rxjs';
            import { signal, computed, WritableSignal } from '@angular/core';
            import { toSignal } from '@angular/core/rxjs-interop';
            import { useMemo, useRef, useState, useCallback, useReducer } from 'react';
            import { useQuery, useMutation, useInfiniteQuery, useSuspenseQuery, QueryClient } from
            '@tanstack/react-query';
            import { createSelector, Store } from '@ngrx/store';
            import axios from 'axios';
            export interface Line { id: number; t: number }
            export interface Noise { id: number; t: number }
            declare const ls: Line[];
            declare const one: Line;
            declare const rec: Record<string, Line>;
            declare const mp: Map<string, Line>;
            declare const p: Promise<Line>;
            declare const pn: Promise<Noise>;
            declare const o$: Observable<Line>;
            declare const n$: Observable<Noise>;
            declare const qc: QueryClient;
            declare const store: Store<Noise>;
            declare const sg: WritableSignal<Line>;
            export const sel = (s: Noise): Line => one;
            function Optional<T>(x: T): T | null { return x; }
            """;

    /** Each reads {@code Line.t} once at least, and never {@code Noise.t}. */
    private static final String CASES =
            """
            ls.filter(l => l.t).map(l => l.t);
            ls.reduce((a, l) => a + l.t, 0);
            ls.reduce((a, l) => l, one).t;
            ls.slice().sort((a, b) => a.t - b.t);
            [...ls].sort((a, b) => b.t - a.t);
            [...ls, one][0].t;
            ls.concat(ls)[0].t;
            ls.find(l => l.id === 1)?.t;
            ls.at(-1)!.t;
            ls[0].t;
            ls.flatMap(l => [l]).forEach(l => l.t);
            ls.map((l, i) => ({ l, i })).forEach(x => x.l.t);
            ls.map(l => [l.id, l] as const).forEach(([, l]) => l.t);
            for (const l of ls) l.t;
            for (const [i, l] of ls.entries()) l.t;
            Object.values(rec).forEach(l => l.t);
            Object.entries(rec).forEach(([k, l]) => l.t);
            Object.entries(rec).map(([, l]) => l).filter(l => l.t);
            Object.keys(rec).map(k => rec[k].t);
            Object.fromEntries(ls.map(l => [l.id, l]))['a'].t;
            Object.assign({}, one).t;
            ({ ...one }).t;
            structuredClone(one).t;
            Array.from(new Set(ls)).forEach(l => l.t);
            Array.from(mp.values()).forEach(l => l.t);
            Array.from({ length: 3 }, () => one).forEach(l => l.t);
            [...mp.values()].map(l => l.t);
            [...mp.entries()].map(([k, l]) => l.t);
            for (const [k, l] of mp) l.t;
            mp.forEach(l => l.t);
            mp.get('a')!.t;
            new Map(ls.map(l => [l.id, l])).get(1)!.t;
            new Set(ls).forEach(l => l.t);
            new Map<string, Line>().get('a')?.t;
            Object.groupBy(ls, l => l.id)[1]!.map(l => l.t);
            p.then(l => l.t);
            (await p).t;
            Promise.all([p, pn]).then(([l, n]) => l.t);
            const [l, n] = await Promise.all([p, pn]); l.t;
            (await Promise.all(ls.map(async l => l)))[0].t;
            Promise.all(ls.map(l => Promise.resolve(l))).then(xs => xs.map(x => x.t));
            Promise.race([p]).then(l => l.t);
            Promise.resolve(one).then(l => l.t);
            Promise.allSettled([p]).then(rs => rs.forEach(r => r.status === 'fulfilled' && r.value.t));
            new Promise<Line>(r => r(one)).then(l => l.t);
            p.catch(() => one).then(l => l.t);
            (JSON.parse('') as Line).t;
            o$.pipe(map(l => l.t)).subscribe();
            o$.pipe(filter(l => !!l), tap(l => l.t)).subscribe();
            o$.pipe(switchMap(l => of(l))).subscribe(l => l.t);
            o$.pipe(map(l => ({ l })), shareReplay(1)).subscribe(x => x.l.t);
            combineLatest([o$, n$]).subscribe(([l, n]) => l.t);
            combineLatest({ l: o$ }).subscribe(x => x.l.t);
            forkJoin({ l: o$ }).subscribe(({ l }) => l.t);
            forkJoin([o$]).pipe(map(([l]) => l.t)).subscribe();
            o$.pipe(withLatestFrom(n$)).subscribe(([l, n]) => l.t);
            n$.pipe(withLatestFrom(o$), map(([n, l]) => l.t)).subscribe();
            o$.pipe(scan((a, l) => a + l.t, 0)).subscribe();
            o$.pipe(toArray()).subscribe(ls => ls[0].t);
            o$.pipe(catchError(() => of(one)), startWith(one)).subscribe(l => l.t);
            o$.subscribe({ next: l => l.t });
            zip(o$, n$).subscribe(([l]) => l.t);
            o$.pipe(distinctUntilChanged((a, b) => a.t === b.t)).subscribe();
            o$.pipe(debounceTime(1), takeUntil(n$), first()).subscribe(l => l.t);
            from(ls).subscribe(l => l.t);
            from(p).subscribe(l => l.t);
            new BehaviorSubject(one).value.t;
            new BehaviorSubject<Line>(one).getValue().t;
            useMemo(() => ls.filter(Boolean), [])[0].t;
            useRef<Line>(one).current.t;
            useState<Line>(one)[0].t;
            useCallback((l: Line) => l, [])(one).t;
            useReducer((s: Line, a: string) => s, one)[0].t;
            useQuery({ queryKey: ['a'], queryFn: () => p }).data?.t;
            useQuery({ queryKey: ['a'], queryFn: () => p, select: l => l.t });
            useMutation({ mutationFn: (x: number) => p, onSuccess: l => l.t });
            useInfiniteQuery({ queryKey: ['a'], queryFn: () => p }).data?.pages.map(l => l.t);
            qc.setQueryData<Line>(['a'], old => { old!.t; return old; });
            qc.getQueryData<Line>(['a'])!.t;
            qc.fetchQuery({ queryKey: ['a'], queryFn: () => p }).then(l => l.t);
            useSuspenseQuery({ queryKey: ['a'], queryFn: () => p }).data.t;
            axios.get<Line>('/a').then(r => r.data.t);
            (await axios.get<Line>('/a')).data.t;
            createSelector(sel, l => l.t);
            store.select(sel).subscribe(l => l.t);
            signal(one)().t;
            computed(() => one)().t;
            sg.update(l => { l.t; return l; });
            toSignal(o$)()!.t;
            Optional(one)!.t;
            """;

    @Test
    void entityAdapterReadsItsEntityType(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/code.ts",
                "import { createEntityAdapter, EntityState } from '@ngrx/entity';\n"
                    + "import { createFeatureSelector } from '@ngrx/store';\n"
                    + "export interface Crate { crateNum: number; weight: number }\n"
                    + "export interface CrateState extends EntityState<Crate> { selected: number"
                    + " }\n"
                    + "export const adapter = createEntityAdapter<Crate>({ selectId: (c) =>"
                    + " c.crateNum });\n"
                    + "export const initial = adapter.getInitialState({ selected: 0 });\n"
                    + "export const added = adapter.addOne({ crateNum: 1, weight: 2 }, initial);\n"
                    + "export const updated = adapter.updateOne({ id: 1, changes: { weight: 3 } },"
                    + " initial);\n"
                    + "export const all ="
                    + " adapter.getSelectors(createFeatureSelector<CrateState>('crates')).selectAll;\n"
                    + "export const fromState = adapter.getSelectors().selectAll(initial);\n"
                    + "export function read() { return all(initial)[0].weight +"
                    + " fromState[0].weight; }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String id = FlatRows.of(g.answer("used_by Crate.crateNum"));
        assertTrue(id.contains("code.ts:5"), id);
        String weight = FlatRows.of(g.answer("used_by Crate.weight"));
        assertTrue(weight.contains("code.ts:11"), weight);
    }

    @Test
    void classicNgrxActionsAndFeaturesCarryTheirTypes(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { createActionGroup, createFeature, createReducer, emptyProps, on, props, Store } from '@ngrx/store';
                import { Actions, createEffect, ofType } from '@ngrx/effects';
                import { map } from 'rxjs';
                export interface Wallet { currency: string; }
                export interface WalletState { wallets: Wallet[]; loading: boolean; }
                export const WalletActions = createActionGroup({
                  source: 'Wallets',
                  events: {
                    Loaded: props<{ wallets: Wallet[] }>(),
                    Cleared: emptyProps(),
                  },
                });
                const initialState: WalletState = { wallets: [], loading: false };
                export const walletsReducer = createReducer(
                  initialState,
                  on(WalletActions.loaded, (state, { wallets }) => ({ ...state, wallets })),
                );
                export const walletsFeature = createFeature({ name: 'wallets', reducer: walletsReducer });
                export class WalletReader {
                  constructor(private store: Store) {}
                  currencies() { return this.store.selectSignal(walletsFeature.selectWallets)()[0]?.currency; }
                }
                export class Effects {
                  constructor(private actions$: Actions) {}
                  load$ = createEffect(() => this.actions$.pipe(
                    ofType(WalletActions.loaded),
                    map(({ wallets }) => wallets[0].currency),
                  ));
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String currency = FlatRows.of(g.answer("used_by Wallet.currency"));
        assertTrue(currency.contains("code.ts:21"), currency);
        assertTrue(currency.contains("code.ts:27"), currency);
    }

    @Test
    void aFeatureReadsTheStateItsInitialValueOrItsBasesGive(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { createFeature, createReducer, on, Store } from '@ngrx/store';
                export interface Wallet { currency: string; }
                export interface Paged { page: Wallet; }
                export interface WalletState extends Paged { loading: boolean; }
                export const written = createFeature({
                  name: 'written',
                  reducer: createReducer({ wallets: [] as Wallet[], best: null as Wallet | null }),
                });
                const initial: WalletState = { page: { currency: 'EUR' }, loading: false };
                export const based = createFeature({ name: 'based', reducer: createReducer(initial) });
                export class Reader {
                  constructor(private store: Store) {}
                  one() { return this.store.selectSignal(written.selectWallets)()[0].currency; }
                  two() { return this.store.selectSignal(written.selectBest)()?.currency; }
                  three() { return this.store.selectSignal(based.selectPage)().currency; }
                  four() { return this.store.selectSignal(based.selectBasedState)().page.currency; }
                }
                """);
        String used =
                FlatRows.of(
                        new Grammar(SourceIndex.build(root, 2)).answer("used_by Wallet.currency"));
        for (int line : List.of(13, 14, 15, 16)) {
            assertTrue(used.contains("code.ts:" + line), line + "\n" + used);
        }
    }

    @Test
    void aFeatureReadsEveryArmOfAnIntersectionOrUnionState(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { createFeature, createReducer, Store } from '@ngrx/store';
                export interface Wallet { currency: string; }
                export interface Paged { page: Wallet; }
                export type WalletState = { loading: boolean } & { wallets: Wallet[] };
                export type MixedState = Paged & { best: Wallet };
                export type EitherState = { kind: 'a'; one: Wallet } | { kind: 'b'; two: Wallet };
                const a: WalletState = { loading: false, wallets: [] };
                export const inter = createFeature({ name: 'inter', reducer: createReducer(a) });
                const b = {} as MixedState;
                export const mixed = createFeature({ name: 'mixed', reducer: createReducer(b) });
                const c = {} as EitherState;
                export const either = createFeature({ name: 'either', reducer: createReducer(c) });
                export class Reader {
                  constructor(private store: Store) {}
                  one() { return this.store.selectSignal(inter.selectWallets)()[0].currency; }
                  two() { return this.store.selectSignal(inter.selectInterState)().wallets[0].currency; }
                  three() { return this.store.selectSignal(mixed.selectPage)().currency; }
                  four() { return this.store.selectSignal(mixed.selectBest)().currency; }
                  five() { return this.store.selectSignal(mixed.selectMixedState)().page.currency; }
                  six() { return this.store.selectSignal(either.selectTwo)().currency; }
                  seven() { return this.store.selectSignal(either.selectEitherState)().kind; }
                }
                """);
        String used =
                FlatRows.of(
                        new Grammar(SourceIndex.build(root, 2)).answer("used_by Wallet.currency"));
        for (int line : List.of(15, 16, 17, 18, 19, 20)) {
            assertTrue(used.contains("code.ts:" + line), line + "\n" + used);
        }
    }

    @Test
    void theExtraSelectorsOfAFeatureCarryTheirTypes(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { createFeature, createReducer, createSelector, Store } from '@ngrx/store';
                export interface Wallet { currency: string; }
                export interface S { wallets: Wallet[]; }
                const a: S = { wallets: [] };
                export const f = createFeature({
                  name: 'w',
                  reducer: createReducer(a),
                  extraSelectors: ({ selectWallets }) => {
                    const selectSecond = createSelector(selectWallets, w => w[1]);
                    return { selectFirst: createSelector(selectWallets, w => w[0]), selectSecond };
                  },
                });
                export const g = createFeature({
                  name: 'g',
                  reducer: createReducer(a),
                  extraSelectors: (base) => ({ selectLast: createSelector(base.selectWallets, w => w[2]) }),
                });
                export class R {
                  constructor(private store: Store) {}
                  one(s: any) { return f.selectFirst(s).currency; }
                  two() { return this.store.select(f.selectFirst).subscribe(x => x.currency); }
                  three() { return this.store.selectSignal(f.selectSecond)().currency; }
                  four(s: any) { return g.selectLast(s).currency; }
                  five(s: any) { return f.selectWallets(s)[0].currency; }
                }
                """);
        String used =
                FlatRows.of(
                        new Grammar(SourceIndex.build(root, 2)).answer("used_by Wallet.currency"));
        for (int line : List.of(20, 21, 22, 23, 24)) {
            assertTrue(used.contains("code.ts:" + line), line + "\n" + used);
        }
    }

    @Test
    void everyCaseUsesTheMemberOfTheTypeThatFlows(@TempDir Path root) throws Exception {
        Grammar g = cases(root, HEAD, CASES);
        assertEquals("", missed(g, CASES, "Line.t"));
        assertEquals(CASES, missed(g, CASES, "Noise.t"));
    }

    /** A project with one function for each line, {@code c0}, {@code c1} and so on. */
    private static Grammar cases(Path root, String head, String cases) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        List<String> lines = cases.lines().toList();
        StringBuilder text = new StringBuilder(head);
        for (int i = 0; i < lines.size(); i++) {
            text.append("export async function c%d() { %s }\n".formatted(i, lines.get(i)));
        }
        Fixtures.write(root, "web/src/u.ts", text.toString());
        return new Grammar(SourceIndex.build(root, 2));
    }

    /** The cases that {@code used_by} does not list for a member. */
    private static String missed(Grammar g, String cases, String member) {
        String rows = FlatRows.of(g.answer("used_by " + member)) + "\n";
        List<String> lines = cases.lines().toList();
        StringBuilder out = new StringBuilder();
        IntStream.range(0, lines.size())
                .filter(i -> !rows.matches("(?s).*\\bc" + i + "\\b.*"))
                .forEach(i -> out.append(lines.get(i)).append('\n'));
        return out.toString();
    }

    @Test
    void anIndexSignatureOnAnInterfaceOrItsBaseGivesTheElementType(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/api.ts",
                """
                export interface Order { total: number }
                export interface Price { amount: number }
                export interface PriceMap { [sku: string]: Price }
                export interface MorePrices extends PriceMap { extra: string }
                export class Shelf { [id: string]: Price }
                """);
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { createEntityAdapter, EntityState } from '@ngrx/entity';
                import { createFeatureSelector, createSelector } from '@ngrx/store';
                import { MorePrices, Order, PriceMap, Shelf } from './api';
                export interface OrderState extends EntityState<Order> { selected: number }
                export const adapter = createEntityAdapter<Order>({ selectId: o => o.total });
                export const { selectEntities } = adapter.getSelectors(createFeatureSelector<OrderState>('orders'));
                export const pickTotal = createSelector(selectEntities, entities => entities['a']?.total);
                export function price(map: PriceMap) { return map['sku'].amount; }
                export function more(map: MorePrices) { return map['sku'].amount; }
                export function shelf(s: Shelf) { return s['sku'].amount; }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(FlatRows.of(g.answer("used_by Order.total")).contains("code.ts:7"));
        String amounts = FlatRows.of(g.answer("used_by Price.amount"));
        for (int at : List.of(8, 9, 10)) {
            assertTrue(amounts.contains("code.ts:" + at), at + "\n" + amounts);
        }
    }

    @Test
    void aQueryListGivesAngularsMembersAndArrayMethods(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { Component, ContentChildren, QueryList, ViewChildren } from '@angular/core';
                export interface Line { id: number; total: number }
                export interface Other { total: number }
                @Component({ selector: 'app-row', template: '' })
                export class RowComponent { entry!: Line; }
                @Component({ selector: 'app-page', template: `
                  @for (row of rows; track row) { {{ row.entry.total }} }
                  <p *ngFor="let row of content">{{ row.entry.total }}</p>
                ` })
                export class Page {
                  @ViewChildren(RowComponent) rows!: QueryList<RowComponent>;
                  @ContentChildren(RowComponent) content!: QueryList<RowComponent>;
                  @ViewChildren(RowComponent) others!: QueryList<Other>;
                  a() { this.rows.first?.entry.total; }
                  b() { this.rows.toArray().map(r => r.entry.total); }
                  c() { this.rows.changes.subscribe(l => l.first?.entry.total); }
                  d() { this.rows.get(0)?.entry.total; }
                  e() { this.rows.map(r => r.entry.total).filter(Boolean); }
                  f() { return this.rows.length; }
                  g() { this.content.last?.entry.total; }
                  h() { this.rows[0]?.entry.total; }
                  bad() { this.others.first?.total; }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String line = FlatRows.of(g.answer("used_by Line.total"));
        for (int at : List.of(7, 14, 15, 16, 17, 18, 20, 21)) {
            assertTrue(line.contains("code.ts:" + at), at + "\n" + line);
        }
        assertTrue(line.contains("[template; also :8]"), line);
        assertTrue(!line.contains("code.ts:22"), line);
        assertTrue(FlatRows.of(g.answer("used_by Other.total")).contains("code.ts:22"));
    }

    @Test
    void aSignalStoreResolvesFeatureArgumentsInEveryForm(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/items.ts",
                """
                export interface InventoryItem { id: number; qty: number }
                export interface Order { id: number; total: number }
                """);
        Fixtures.write(
                root,
                "web/src/feature.ts",
                """
                import { signalStoreFeature, withState } from '@ngrx/signals';
                import { Order } from './items';
                export const withOrders = signalStoreFeature(
                  withState<{ orders: Order[] }>({ orders: [] }),
                );
                """);
        Fixtures.write(
                root,
                "web/src/code.ts",
                """
                import { Component, inject } from '@angular/core';
                import { signalStore, signalStoreFeature, withMethods, withState } from '@ngrx/signals';
                import { InventoryItem } from './items';
                import { withOrders } from './feature';
                const withInventory = signalStoreFeature(
                  withState<{ inventory: InventoryItem[] }>({ inventory: [] }),
                  withMethods(() => ({ clear() {} })),
                );
                export const LocalStore = signalStore(withInventory);
                export const InlineStore = signalStore(signalStoreFeature(withState<{ inventory: InventoryItem[] }>({ inventory: [] })));
                export const RemoteStore = signalStore(withOrders);
                @Component({ selector: 'x', template: `
                  {{ local.inventory()[0]?.qty }}
                  {{ inline.inventory()[0]?.qty }}
                  {{ remote.orders()[0]?.total }}
                ` })
                export class Page {
                  local = inject(LocalStore); inline = inject(InlineStore); remote = inject(RemoteStore);
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String qty = FlatRows.of(g.answer("used_by InventoryItem.qty"));
        assertTrue(qty.contains("code.ts:13"), qty);
        assertTrue(qty.contains("also :14"), qty);
        assertTrue(
                FlatRows.of(g.answer("used_by Order.total")).contains("code.ts:15"),
                FlatRows.of(g.answer("used_by Order.total")));
    }
}
