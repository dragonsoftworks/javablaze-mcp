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
