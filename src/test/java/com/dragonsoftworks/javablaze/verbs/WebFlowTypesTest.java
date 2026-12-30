package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** Types that flow through Angular's injectors, signals and queries, lists and generic calls. */
class WebFlowTypesTest {

    private static final String HEAD =
            """
            import { computed, contentChildren, inject, input, model, runInInjectionContext, signal, untracked,
            viewChild, viewChildren, ElementRef, InjectionToken, Injector, EnvironmentInjector, Signal } from '@angular/core';
            import { ComponentFixture, TestBed } from '@angular/core/testing';
            import * as api from './api';
            import { Line, Noise, Card, Special } from './api';
            declare const ls: Line[];
            declare const one: Line;
            declare const noise: Noise;
            declare const on: boolean;
            declare const injector: Injector;
            declare const env: EnvironmentInjector;
            declare const mp: Map<string, Line>;
            declare const st: Set<Line>;
            declare const sg: Signal<Line>;
            const LINE = new InjectionToken<Line>('line');
            """;

    private static final String API =
            """
            export interface Line { id: number; t: number }
            export interface Noise { id: number; t: number }
            export class Card { line!: Line; other!: Noise; show(): Line { return this.line; } }
            export class Special extends Card { show() { return super.show(); } }
            export class Cell<T> { constructor(public held: T) {} }
            export function load(): Line { return null!; }
            export const lines: Line[] = [];
            """;

    private static final String GENERIC_HEAD =
            """
            declare function id<T>(x: T): T;
            declare function run<T>(make: () => T): T;
            declare function each<T, R>(xs: readonly T[], f: (x: T, at: number) => R): R[];
            declare function handle<T>(f: (x: T) => void): T;
            declare function pair<A, B>(p: [A, B]): { a: A; b: B };
            declare function second<A, B>(p: readonly [first: A, second: B]): B;
            declare function heads<T>(p: [T, ...T[]]): T;
            declare function some<T>(x: T | null | undefined): T;
            declare function oneOrMany<T>(x: T | T[]): T;
            declare function dict<T>(o: { [key: string]: T }): T;
            declare function record<T>(o: Record<string, T>): T[];
            interface Dict<T> { [key: string]: T }
            declare function named<T>(o: Dict<T>): T;
            declare function tagged<T>(o: T & { tag: string }): T;
            declare function partly<T>(o: Partial<T>): T;
            declare function boxed<T>(o: { value: T }): T;
            declare function getter<T>(o: { get(): T }): T;
            declare function options<T, R>(o: { load: () => T; pick: (x: T) => R }): R;
            declare function pluck<T, K extends keyof T>(o: T, k: K): T[K];
            declare function made<T>(type: new (...args: any[]) => T): T;
            type Constructor<T> = abstract new (...args: any[]) => T;
            declare function mixin<T>(type: Constructor<T>): T;
            declare function built<T>(type: { new (): T }): T;
            declare function rest<T>(...xs: T[]): T;
            declare function lift<T>(p: Promise<T> | T): T;
            declare function unsignal<T>(s: () => T): T;
            type Maybe<T> = T | null;
            type Loader<T> = () => Promise<T>;
            declare function sure<T>(x: Maybe<T>): T;
            declare function loaded<T>(l: Loader<T>): T;
            interface Box<T> { inner: T }
            declare function open<T>(b: Box<T>): T;
            declare function iterate<T>(xs: Iterable<T>): T;
            declare function pipe<A, B>(first: A, ...steps: ((x: A) => B)[]): B;
            declare function all<T>(first: T, ...more: T[]): T[];
            interface Store<T> { find(): T; name: string }
            class Shelf { name = ''; find() { return one; } }
            declare function stored<T>(from: Store<T>): T;
            declare function keyed<T>(xs: T[], by: keyof T | ((x: T) => unknown)): { [key: string]: T };
            declare function zipped<A, B>(a: A[], b: B[]): [A, B][];
            const mixed = { a: one, b: one };
            declare const held: { [key: string]: Line };
            declare const boxes: Box<Line> | Box<Line>[];
            """;

    private static final String WRITTEN_HEAD =
            """
            interface Shop { line: Line; noise: Noise; all: Line[]; byId: Record<string, Line>; pair: [Noise, Line] }
            type Boxed<T> = { [K in keyof T]: { held: T[K] } };
            type Getters<T> = { [K in keyof T]: () => T[K] };
            type Mutable<T> = { -readonly [K in keyof T]-?: T[K] };
            type Flags = { [K in 'a' | 'b']: Line };
            type Item<T> = T extends (infer U)[] ? U : T;
            type Result<F> = F extends (...args: any[]) => infer R ? R : never;
            type Inner<P> = P extends Promise<infer V> ? V : P;
            declare const shop: Shop;
            declare const K: { new (): Card };
            declare function made<T>(type: new (...args: any[]) => T): T;
            declare const Made: new (id: number) => Card;
            interface CardType { new (id: number): Card; empty: Noise }
            declare const Typed: CardType;
            declare function last<T>(cell: api.Cell<T>): T;
            declare function over(id: number): Line;
            declare function over(name: string): Noise;
            interface Finder { (id: number): Line; (name: string): Noise; again(id: number): Line; again(name: string): Noise }
            declare const finder: Finder;
            """;

    private static final String GENERIC_CASES =
            """
            id(one).t;
            run(() => one).t;
            run(() => { return ls[0]; }).t;
            each(ls, l => l.t);
            each(ls, l => ({ l }))[0].l.t;
            each(each(ls, l => [l]), ([l]) => l.t);
            handle((l: Line) => {}).t;
            pair([noise, one]).b.t;
            pair([one, noise]).a.t;
            second([noise, one]).t;
            heads([one, one]).t;
            some(on ? one : null).t;
            oneOrMany(ls).t;
            oneOrMany(one).t;
            dict({ a: one }).t;
            dict(held).t;
            dict(mixed).t;
            dict({ ...held }).t;
            record({ a: one })[0].t;
            record(held)[0].t;
            record({ ...mixed })[0].t;
            record({ one })[0].t;
            named({ a: one }).t;
            named(held).t;
            tagged({ ...one, tag: 'x' }).t;
            tagged(null as Line & { tag: string }).t;
            partly(one).t;
            boxed({ value: one }).t;
            boxed({ ...{ value: one } }).t;
            const value = one; boxed({ value }).t;
            getter({ get() { return one; } }).t;
            getter({ get: () => one }).t;
            options({ load: () => one, pick: l => l.t });
            options({ load() { return one; }, pick(l) { return l.t; } });
            options({ load: () => noise, pick: n => one }).t;
            pluck({ a: one, b: noise }, 'a').t;
            pluck(new Card(), 'line').t;
            made(Card).line.t;
            built(Card).line.t;
            mixin(Card).line.t;
            rest(one, one).t;
            lift(Promise.resolve(one)).t;
            lift(one).t;
            unsignal(sg).t;
            sure(on ? one : null).t;
            loaded(async () => one).t;
            loaded(() => Promise.resolve(one)).t;
            open({ inner: one }).t;
            iterate(st).t;
            iterate(ls).t;
            iterate(mp)[1].t;
            new api.Cell(one).held.t;
            options({ pick(l) { return l.t; }, load() { return one; } });
            options({ pick: l => l.t, load: () => one });
            pipe(one, l => [l])[0].t;
            pipe(ls, xs => xs[0]).t;
            all(one, one)[0].t;
            all(() => one)[0]().t;
            stored({ find: () => one, name: 'a' }).t;
            stored({ find() { return one; }, name: 'a' }).t;
            stored(new Shelf()).t;
            keyed(ls, l => l.t);
            keyed(ls, 't')['a'].t;
            zipped([one, one], [1, 2])[0][0].t;
            iterate(new Map([['a', one]]).values()).t;
            """;

    @Test
    void whatTheLibraryHoldsHasItsType(@TempDir Path root) throws Exception {
        String cases =
                """
                injector.get(LINE).t;
                injector.get(Card).line.t;
                env.get(Card, null, { optional: true })?.line.t;
                injector.get<Line>(LINE).t;
                runInInjectionContext(injector, () => inject(Card)).line.t;
                env.runInInjectionContext(() => inject(LINE)).t;
                TestBed.inject(Card).line.t;
                TestBed.configureTestingModule({}).inject(LINE).t;
                TestBed.runInInjectionContext(() => inject(Card)).line.t;
                TestBed.createComponent(Card).componentInstance.line.t;
                TestBed.createComponent(Card).componentRef.instance.line.t;
                let f: ComponentFixture<Card>; f = TestBed.createComponent(Card); f.componentInstance.line.t;
                (null as ElementRef<Line>).nativeElement.t;
                viewChild<ElementRef<Line>>('a')()!.nativeElement.t;
                viewChild.required<ElementRef<Line>>('a')().nativeElement.t;
                viewChild('a', { read: Card })()!.line.t;
                viewChildren(Card)().map(c => c.line.t);
                contentChildren(Card)()[0].line.t;
                viewChildren<Card>('a')().forEach(c => c.line.t);
                viewChildren('a', { read: Card })()[0].line.t;
                input.required<Line>()().t;
                input<Line>()()!.t;
                model<Line>()()!.t;
                model(one).update(l => { l.t; return l; });
                model.required<Line>().subscribe(l => l.t);
                signal<Line | null>(null).update(l => { l?.t; return l; });
                signal(one).asReadonly()().t;
                computed<Line>(() => JSON.parse(''))().t;
                untracked(sg).t;
                untracked(() => sg()).t;
                new Special().show().t;
                """;
        assertCases(root, cases);
    }

    @Test
    void whatListsMapsAndSetsHoldHasItsType(@TempDir Path root) throws Exception {
        String cases =
                """
                st.forEach(l => l.t);
                [...st.values()][0].t;
                for (const l of st.values()) l.t;
                for (const l of st) l.t;
                for (const [a, l] of st.entries()) l.t;
                Array.from(st.keys())[0].t;
                st.add({ id: 1, t: 1 });
                mp.set('a', { id: 1, t: 1 });
                mp.forEach((l, k) => l.t);
                for (const l of mp.values()) l.t;
                for (const [k, l] of mp.entries()) l.t;
                [...new Map([[one, 1]]).keys()][0].t;
                [[one]].flat()[0].t;
                [ls, ls].flat().map(l => l.t);
                [one, ls].flat()[0].t;
                [...ls.values()][0].t;
                ls.push({ id: 1, t: 1 });
                ls.flatMap(l => l)[0].t;
                ls.map(l => l.id).concat(ls.map(l => l.t));
                ls.reduce<Line | null>((best, l) => best && best.t ? best : l, null);
                ls.reduce<Line[]>((all, l) => [...all, l], []).map(l => l.t);
                ls.reduceRight((a, l) => a + l.t, 0);
                ls.findLast(l => l.id)!.t;
                (on ? ls : st).forEach(l => l.t);
                (on ? ls : [one]).map(l => l.t);
                (null as Line[] | Line[][]).filter(l => (l as Line).t);
                (null as Map<string, Line> | Map<number, Line>).get(1)!.t;
                (null as Line | undefined)?.t;
                """;
        assertCases(root, cases);
    }

    @Test
    void anExpressionHasTheTypeTheLanguageGivesIt(@TempDir Path root) throws Exception {
        String cases =
                """
                api.load().t;
                api.lines[0].t;
                new api.Card().line.t;
                (await import('./api')).load().t;
                import('./api').then(m => m.load().t);
                import('./api').then(({ lines }) => lines[0].t);
                (on ? one : null)!.t;
                (on && one).t;
                (noise && one).t;
                (noise, one).t;
                (noise.id, on, one).t;
                (one satisfies Line).t;
                let l; (l = one).t;
                const { l } = { l: one }; l.t;
                const C = class { line = one; }; new C().line.t;
                (on ? api.load : () => one)().t;
                const o = { line: one, get() { return this.line; } }; o.line.t;
                (null as typeof one).t;
                """;
        assertCases(root, cases);
    }

    @Test
    void aGenericCallInfersItsTypeArguments(@TempDir Path root) throws Exception {
        assertCases(root, GENERIC_HEAD, GENERIC_CASES);
    }

    @Test
    void aWrittenTypeStandsForWhatItIsMadeFrom(@TempDir Path root) throws Exception {
        String cases =
                """
                (null as Shop['line']).t;
                (null as Shop['all'][number]).t;
                (null as Shop['byId'][string]).t;
                (null as Shop['pair'][1]).t;
                (null as Boxed<Shop>).line.held.t;
                (null as Boxed<Shop>)['line'].held.t;
                (null as Getters<Shop>).line().t;
                (null as Mutable<Shop>).line.t;
                (null as Flags).a.t;
                (null as Item<Line[]>).t;
                (null as Item<Line>).t;
                (null as Result<typeof api.load>).t;
                (null as Inner<Promise<Line>>).t;
                (null as Awaited<Promise<Line>>).t;
                (null as ReturnType<typeof api.load>).t;
                (null as InstanceType<typeof Card>).line.t;
                (null as Parameters<(l: Line, n: Noise) => void>[0]).t;
                (null as NonNullable<Line | null>).t;
                (null as Pick<Shop, 'line'>).line.t;
                (null as Omit<Shop, 'noise'>).line.t;
                (null as Readonly<Partial<Shop>>).line!.t;
                (null as Required<Shop>).line.t;
                (null as readonly Line[])[0].t;
                (null as Record<'a' | 'b', Line>).a.t;
                (null as (typeof api.lines)[number]).t;
                (null as api.Cell<Line>).held.t;
                new K().line.t;
                new Made(1).line.t;
                new Typed(1).line.t;
                last(new api.Cell(one)).t;
                over(1).t;
                finder(1).t;
                finder.again(1).t;
                const type: typeof Card = Card; new type().line.t;
                made(Made).line.t;
                function make(type: new () => Card) { return new type(); } make(Card).line.t;
                """;
        assertCases(root, WRITTEN_HEAD, cases);
    }

    @Test
    void aClassGivesItsMembersToThoseThatExtendIt(@TempDir Path root) throws Exception {
        String head =
                """
                abstract class Repo<T> {
                  protected items: T[] = [];
                  #kept!: T;
                  static readonly sample: Line = one;
                  constructor(protected readonly start?: T) {}
                  abstract make(): T;
                  get first(): T { return this.items[0]; }
                  get guessed() { return this.items[0]; }
                  set chosen(value: T) { this.#kept = value; }
                  kept() { return this.#kept; }
                  self(): this { return this; }
                  chain() { return this; }
                  map<R>(f: (x: T) => R): R[] { return this.items.map(f); }
                  static of() { return new LineRepo(); }
                }
                class MidRepo<X, N = Noise> extends Repo<X> { other!: N; make(): X { return this.first; } }
                class LineRepo extends MidRepo<Line> { line = one; }
                interface Readable<T> { read(): T; readonly value: T }
                interface Named<T> extends Readable<T> { name: string }
                declare const named: Named<Line>;
                declare const repo: LineRepo;
                """;
        String cases =
                """
                repo.first.t;
                repo.guessed.t;
                repo.kept().t;
                repo.make().t;
                repo.self().line.t;
                repo.self().self().first.t;
                repo.chain().line.t;
                repo.map(l => l.t);
                repo.map(l => l)[0].t;
                Repo.sample.t;
                Repo.of().first.t;
                LineRepo.sample.t;
                named.read().t;
                named.value.t;
                class A extends LineRepo { go() { return this.first.t; } }
                class A extends LineRepo { go() { return super.make().t; } }
                class A extends LineRepo { go() { return this.items.map(l => l.t); } }
                class A extends LineRepo { go() { return this.start?.t; } }
                class A extends LineRepo { override make() { return super.make(); } } new A().make().t;
                class A extends Repo<Line> { make() { return one; } go() { return this.make().t; } }
                class A implements Named<Line> { name = ''; value = one; read() { return one; } } new A().read().t;
                class A { #line = one; go() { return this.#line.t; } }
                class A { constructor(private readonly line: Line) {} go() { return this.line.t; } }
                class A { constructor(readonly line: Line) { line.t; } }
                class A { static line = one; static go() { return this.line.t; } }
                class A { line = one; static of() { return new this(); } } A.of().line.t;
                class A extends LineRepo { go() { return this.chain().self().line.t; } }
                class A { line = one; go = () => this.line.t; }
                class A { line; constructor() { this.line = one; } go() { return this.line.t; } }
                class A { go() { const self = this; return self.line.t; } line = one; }
                """;
        assertCases(root, head, cases);
    }

    @Test
    void aPlainFunctionGivesWhatItsOwnReturnsGive(@TempDir Path root) throws Exception {
        String head =
                """
                import * as rx from 'rxjs';
                export interface Shade { t: Line }
                export const Shade = { make(): Line { return one; } };
                declare const none: Line | undefined;
                """;
        String cases =
                """
                function f() { if (!on) { return; } return one; } f()!.t;
                function f() { const g = () => { return noise; }; g(); return one; } f().t;
                function f() { class G { h() { return noise; } } return one; } f().t;
                function f() { try { return one; } finally { on; } } f().t;
                (none || one).t;
                (none ?? one).t;
                [one, ...ls][0].t;
                [...ls, null][0]!.t;
                Shade.make().t;
                rx.of(one).subscribe(l => l.t);
                try { on; } catch (e) { if (e instanceof Card) { e.line.t; } }
                const f = (c: Card | string) => c instanceof Card ? c.line.t : 0;
                const f = (c: Card | string) => { if (typeof c === 'string') { return 0; } return c.line.t; };
                (() => one)().t;
                (function () { return one; })().t;
                (async () => one)().then(l => l.t);
                function* g() { yield one; } for (const l of g()) l.t;
                function* g() { yield* ls; const h = function* () { yield noise; }; } for (const l of g()) l.t;
                class G { *[Symbol.iterator]() { yield noise; } *all() { yield one; } } for (const l of new G().all()) l.t;
                async function* g() { yield one; } for await (const l of g()) l.t;
                function f(g: Generator<Line>) { for (const l of g) l.t; }
                function f(g: IterableIterator<Line>) { for (const l of g) l.t; }
                function f(source: rx.Observable<Line>) { source.subscribe(l => l.t); }
                """;
        assertCases(root, head, cases);
    }

    private static void assertCases(Path root, String cases) throws Exception {
        assertCases(root, "", cases);
    }

    /** Each case uses {@code Line.t}, and none {@code Noise.t}. */
    private static void assertCases(Path root, String head, String cases) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/api.ts", API);
        List<String> lines = cases.lines().toList();
        StringBuilder text = new StringBuilder(HEAD).append(head);
        for (int i = 0; i < lines.size(); i++) {
            text.append("export async function c%d() { %s }\n".formatted(i, lines.get(i)));
        }
        Fixtures.write(root, "web/src/u.ts", text.toString());
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals("", listed(g, lines, "Line.t", false));
        assertEquals("", listed(g, lines, "Noise.t", true));
    }

    /** The cases that {@code used_by} lists for a member, or those it does not. */
    private static String listed(Grammar g, List<String> lines, String member, boolean wanted) {
        String rows = FlatRows.of(g.answer("used_by " + member)) + "\n";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (rows.matches("(?s).*\\bc" + i + "\\b.*") == wanted) {
                out.append(lines.get(i)).append('\n');
            }
        }
        return out.toString();
    }
}
