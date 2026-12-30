package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/** Types that go through an Angular template: pipes, events and two-way bindings. */
class WebAngularTypesTest {

    private static final String LINE =
            "export interface Line { id: number; total: number }\n"
                    + "export interface Other { total: number }\n";

    @Test
    void aPipeInATemplateCallsItsTransform(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Pipe } from '@angular/core';
                        import { Line, Other } from './line';
                        @Pipe({ name: 'first' })
                        export class FirstPipe {
                          transform(lines: Line[], at: number): Line { return lines[at]; }
                        }
                        @Pipe({ name: 'same' })
                        export class SamePipe {
                          transform<T>(value: T): T { return value; }
                        }
                        @Pipe({ name: 'other' })
                        export class OtherPipe {
                          transform(line: Line): Other { return { total: 1 }; }
                        }
                        """,
                        "FirstPipe, SamePipe, OtherPipe",
                        """
                        {{ (lines | first: 1).total }}
                        {{ (lines
                          | same
                          | first: (on ? 1 : 2)).total }}
                        {{ (lines | first: 1 | other).total }}
                        {{ show({ a: on ? 1 : 2, b: lines | first: on ? 1 : 2 }) }}
                        {{ show((lines | same)[0].total) }}
                        @if (lines | first: 1; as one) { {{ one.total }} }
                        """);
        assertEquals(Set.of(1, 4, 5, 6, 8), lines(g, "FirstPipe.transform"));
        assertEquals(Set.of(1, 4, 7, 8), lines(g, "Line.total"));
        assertEquals(Set.of(5), lines(g, "Other.total"));
    }

    @Test
    void theBuiltInKeyValuePipeGivesEntryTypes(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { Component, signal } from '@angular/core';
                        import { Observable } from 'rxjs';
                        export interface Theta { tCode: string }
                        @Component({ selector: 'x', template: `
                          @for (entry of rec() | keyvalue; track entry.key) { {{ entry.value.tCode }} }
                          @for (entry of obj | keyvalue; track entry.key) { {{ entry.value.tCode }} }
                          @for (entry of mp | keyvalue; track entry.key) { {{ entry.value.tCode }} }
                          @for (entry of rec$ | async | keyvalue; track entry.key) { {{ entry.value.tCode }} }
                        ` })
                        export class Page {
                          rec = signal<Record<string, Theta>>({}); obj: { [key: string]: Theta } = {};
                          mp = new Map<string, Theta>(); rec$!: Observable<Record<string, Theta>>;
                        }
                        """);
        assertEquals(Set.of(5, 6, 7, 8), lines(g, "Theta.tCode", "code.ts"));
    }

    @Test
    void theEventOfAnOutputHasItsType(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Component, EventEmitter, Output, model, output } from '@angular/core';
                        import { Line } from './line';
                        export class Base { @Output() dropped = new EventEmitter<Line>(); }
                        @Component({ selector: 'app-list', template: '' })
                        export class List extends Base {
                          picked = output<Line>();
                          @Output('gone') removed = new EventEmitter<Line>();
                          chosen = model<Line>();
                        }
                        """,
                        "List",
                        """
                        <app-list (picked)="last = $event.total" />
                        <app-list (gone)="show($event.total)" />
                        <app-list (chosenChange)="show($event?.total)" />
                        <app-list (dropped)="show($event.total)" />
                        <p (picked)="show($event.total)"></p>
                        <app-list (removed)="show($event.total)" />
                        """);
        assertEquals(Set.of(1, 2, 3, 4), lines(g, "Line.total"));
    }

    @Test
    void aTwoWayBindingUsesTheInputAndTheOutput(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Component, EventEmitter, Input, Output, input, output } from '@angular/core';
                        @Component({ selector: 'app-old', template: '' })
                        export class Old {
                          @Input() value = '';
                          @Output() valueChange = new EventEmitter<string>();
                          @Input('text') inner = '';
                          @Output('textChange') changed = new EventEmitter<string>();
                        }
                        @Component({ selector: 'app-new', template: '' })
                        export class New {
                          value = input('');
                          valueChange = output<string>();
                          own = input('', { alias: 'text' });
                          moved = output<string>({ alias: 'textChange' });
                        }
                        """,
                        "Old, New",
                        """
                        <app-old [(value)]="last" />
                        <app-old [(text)]="last" />
                        <app-new [(value)]="last" />
                        <app-new [(text)]="last" />
                        <app-old [value]="last" [text]="last" />
                        """);
        for (String member : List.of("Old.valueChange", "Old.value", "Old.inner", "Old.changed")) {
            assertTrue(lines(g, member).contains(member.contains("value") ? 1 : 2), member);
        }
        assertEquals(Set.of(1), lines(g, "Old.valueChange"));
        assertEquals(Set.of(3), lines(g, "New.valueChange"));
        assertEquals(Set.of(3), lines(g, "New.value"));
        assertEquals(Set.of(4), lines(g, "New.own"));
        assertEquals(Set.of(4), lines(g, "New.moved"));
    }

    @Test
    void aLazyRouteThatNamesTheDefaultExportUsesIt(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/lazy.component.ts",
                "export default class LazyComponent {}\nexport class Other {}\n");
        Fixtures.write(
                root,
                "web/src/app.routes.ts",
                """
                export const routes = [
                  { loadComponent: () => import('./lazy.component').then(m => m.default) },
                  { loadComponent: () => import('./lazy.component').then(({ default: d }) => d) },
                  { loadComponent: async () => (await import('./lazy.component')).default },
                  { loadComponent: () => import('./lazy.component') },
                  { loadComponent: () => import('./lazy.component').then(m => m.Other) },
                ];
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String got = FlatRows.of(g.answer("used_by LazyComponent"));
        assertTrue(got.contains("app.routes.ts:2  routes x4  [also :3, :4, :5]"), got);
    }

    @Test
    void theValuesOfTypedFormsHaveTheirTypes(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { inject } from '@angular/core';
                        import { FormArray, FormBuilder, FormControl, FormGroup, NonNullableFormBuilder, Validators, ValueChangeEvent } from '@angular/forms';
                        import { Line, Other } from './line';
                        interface Shape { line: FormControl<Line>; many: FormArray<FormControl<Line>>; }
                        export class Page {
                          one = new FormControl<Line | null>(null);
                          form = new FormGroup({ line: new FormControl<Line | null>(null), in: new FormGroup({ line: this.one }) });
                          shaped!: FormGroup<Shape>;
                          many = new FormArray([new FormControl({ value: {} as Line, disabled: true })]);
                          strict = inject(NonNullableFormBuilder);
                          constructor(private fb: FormBuilder) {}
                          built = this.fb.group({
                            line: [null as Line | null, [Validators.required]], bare: {} as Line, other: {} as Other,
                            made: this.fb.control<Line | null>(null), off: { value: {} as Line, disabled: true },
                            list: this.fb.array([this.fb.group({ line: {} as Line })]),
                          });
                          kept = this.strict.group<Shape>({} as Shape);
                          m1() { this.one.valueChanges.subscribe(l => l?.total); }
                          m2() { this.one.value?.total; }
                          m3() { this.form.controls.line.valueChanges.subscribe(l => l?.total); }
                          m4() { this.form.valueChanges.subscribe(v => v.line?.total); }
                          m5() { this.form.value.in?.line?.total; }
                          m6() { this.form.getRawValue().line?.total; }
                          m7() { this.form.get('line')?.value?.total; }
                          m8() { this.shaped.value.line?.total; }
                          m9() { this.shaped.value.many?.[0].total; }
                          m10() { this.shaped.controls.many.at(0).value.total; }
                          m11() { this.many.controls[0].value.total; }
                          m12() { this.many.value.map(l => l.total); }
                          m13() { this.built.value.line?.total; }
                          m14() { this.built.value.bare?.total; }
                          m15() { this.built.value.made?.total; }
                          m16() { this.built.value.off?.total; }
                          m17() { this.built.value.list?.[0].line?.total; }
                          m18() { this.kept.getRawValue().line.total; }
                          m19() { this.fb.nonNullable.control({} as Line).value.total; }
                          m20() { this.built.value.other?.total; }
                          m21() { this.form.setValue({ line: { id: 1, total: 2 } }); }
                          m22() { this.form.controls.line.events.subscribe(e => e.source.value?.total); }
                          m23() { this.form.controls.line.events.subscribe(e => (e as ValueChangeEvent<Line | null>).value?.total); }
                        }
                        """);
        assertEquals(
                new TreeSet<>(
                        IntStream.concat(IntStream.range(18, 37), IntStream.of(38, 39, 40))
                                .boxed()
                                .toList()),
                lines(g, "Line.total", "code.ts"));
        assertEquals(Set.of(37), lines(g, "Other.total", "code.ts"));
        assertEquals(Set.of(25, 35), lines(g, "Shape.line", "code.ts"));
    }

    @Test
    void theEntitiesOfASignalStoreHaveTheirType(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { Component, computed, inject } from '@angular/core';
                        import { signalStore, signalStoreFeature, type, withComputed } from '@ngrx/signals';
                        import { entityConfig, withEntities } from '@ngrx/signals/entities';
                        import { Line } from './line';
                        const config = entityConfig({ entity: type<Line>(), collection: 'old' });
                        const withLines = () => signalStoreFeature(withEntities<Line>());
                        export const Plain = signalStore(
                          withEntities<Line>(),
                          withComputed(({ entities }) => ({
                            totals: computed(() => entities().map(l => l.total)) })),
                        );
                        export const Named = signalStore(withEntities({ entity: type<Line>(), collection: 'line' }), withEntities(config));
                        export const Shared = signalStore(withLines());
                        @Component({ selector: 'app-page', template: `
                          @for (l of plain.entities(); track l.id) { {{ l.total }} }
                          {{ named.lineEntities()[0].total }}
                          {{ named.oldEntities()[0].total }}
                          {{ named.lineEntityMap()['1'].total }}
                          {{ shared.entities()[0].total }}
                          {{ plain.ids().length }}
                        ` })
                        export class Page {
                          plain = inject(Plain); named = inject(Named); shared = inject(Shared);
                        }
                        """);
        assertEquals(Set.of(10, 15, 16, 17, 18, 19), lines(g, "Line.total", "code.ts"));
        assertEquals(Set.of(9, 15), lines(g, "Plain.entities", "code.ts"));
        assertEquals(Set.of(16), lines(g, "Named.lineEntities", "code.ts"));
        assertEquals(Set.of(17), lines(g, "Named.oldEntities", "code.ts"));
        assertEquals(Set.of(20), lines(g, "Plain.ids", "code.ts"));
        assertTrue(FlatRows.of(g.answer("search Plain.entities")).contains("code.ts:8"));
        assertTrue(FlatRows.of(g.answer("source Plain.entities")).contains("withEntities<Line>()"));
    }

    @Test
    void aRequestThatObservesTheResponseGivesItsBody(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { HttpClient, HttpResponse } from '@angular/common/http';
                        import { Line } from './line';
                        const whole = { observe: 'response' as const };
                        export class Page {
                          constructor(private http: HttpClient) {}
                          a() { this.http.get<Line[]>('/a', { observe: 'response' }).subscribe(r => r.body?.[0].total); }
                          b() { this.http.post<Line>('/a', {}, { observe: 'response' }).subscribe(r => r.body?.total); }
                          c() { this.http.put<Line>('/a', {}, whole).subscribe(r => r.body?.total); }
                          d() { this.http.patch<Line>('/a', {}, { ...whole }).subscribe(r => r.body?.total); }
                          e() { this.http.delete<Line>('/a', { observe: 'response' }).subscribe(r => r.body?.total); }
                          f() { this.http.request<Line>('GET', '/a', { observe: 'response' }).subscribe(r => r.body?.total); }
                          g() { this.http.head<Line>('/a', { observe: 'response' }).subscribe(r => r.body?.total); }
                          h() { this.http.options<Line>('/a', { observe: 'response' }).subscribe(r => r.body?.total); }
                          i(r: HttpResponse<Line>) { return r.body?.total; }
                          j() { this.http.get<Line>('/a', { observe: 'body' }).subscribe(l => l.total); }
                          k(options: any) { this.http.get<Line>('/a', options).subscribe(l => l.total); }
                          l() { this.http.get<Line>('/a', { params: {} }).subscribe(l => l.total); }
                          m() { this.http.get<Line>('/a', { observe: 'events' }).subscribe(e => { if (e instanceof HttpResponse) { e.body?.total; } }); }
                          n() { this.http.get<Line>('/a').subscribe(l => l.total); }
                        }
                        """);
        assertEquals(
                new TreeSet<>(IntStream.range(6, 20).boxed().toList()),
                lines(g, "Line.total", "code.ts"));
    }

    @Test
    void aComponentMadeFromItsClassIsAnInstance(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { Component, Type, ViewContainerRef, createComponent, inject } from '@angular/core';
                        @Component({ selector: 'app-card', template: '' })
                        export class Card { refresh() {} }
                        export class Page {
                          host = inject(ViewContainerRef);
                          constructor(private other: ViewContainerRef) {}
                          a() { const ref = this.host.createComponent(Card); ref.instance.refresh(); }
                          b() { this.other.createComponent(Card, { index: 0 }).instance.refresh(); }
                          c() { createComponent(Card, { environmentInjector: null }).instance.refresh(); }
                          d() { this.make(Card).refresh(); }
                          make<T>(type: Type<T>): T { return this.host.createComponent(type).instance; }
                          e() { this.host.createComponent<Card>(Card).instance.refresh(); }
                        }
                        """);
        assertEquals(Set.of(7, 8, 9, 10, 12), lines(g, "Card.refresh", "code.ts"));
    }

    @Test
    void aGetterAndItsSetterAreOneProperty(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { Component, Input } from '@angular/core';
                        import { Line, Other } from './line';
                        @Component({ selector: 'app-page', template: `
                          {{ line?.total }}
                          {{ only.total }}
                          {{ read.total }}
                        ` })
                        export class Page {
                          private held?: Line;
                          @Input() set line(value: Line) { this.held = value; }
                          get line(): Line | undefined { return this.held; }
                          set only(value: Line) {}
                          get read() { return this.held; }
                          set read(value: Other) {}
                          a() { return this.line?.total; }
                          b() { this.line = { id: 1, total: 2 }; }
                        }
                        """);
        assertEquals(Set.of(4, 5, 6, 15, 16), lines(g, "Line.total", "code.ts"));
        assertTrue(!lines(g, "Other.total", "code.ts").contains(6));
    }

    @Test
    void aStructuralDirectiveGivesItsVariablesTheirTypes(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Directive, Input } from '@angular/core';
                        import { Line, Other } from './line';
                        interface Context { $implicit: Line; other: Other; }
                        export class Guarded {
                          static ngTemplateContextGuard(dir: Guarded, ctx: unknown): ctx is Context { return true; }
                        }
                        @Directive({ selector: '[appCtx]' })
                        export class Ctx extends Guarded { @Input() appCtx: any; }
                        @Directive({ selector: 'ng-template[appInline]' })
                        export class Inline {
                          @Input() appInline: any;
                          static ngTemplateContextGuard(dir: Inline, ctx: unknown): ctx is { $implicit: Other } { return true; }
                        }
                        @Directive({ selector: '[appPlain]' })
                        export class Plain { @Input() appPlain: any; }
                        """,
                        "Ctx, Inline, Plain",
                        """
                        <p *appCtx="last; let o">{{ o.total }}</p>
                        <p *appCtx="let o; let e = other">{{ o.total }}
                          {{ e.total }}</p>
                        <p *appInline="last; let o">{{ o.total }}</p>
                        <p *appPlain="last; let o">{{ o.total }}</p>
                        <ng-template [appCtx]="last" let-o let-e="other">{{ o.total }}
                          {{ e.total }}</ng-template>
                        <p *ngFor="let l of lines; let other = index">{{ l.total }} {{ other.total }}</p>
                        """);
        assertEquals(Set.of(1, 2, 6, 8), lines(g, "Line.total"));
        assertEquals(Set.of(3, 4, 7), lines(g, "Other.total"));
    }

    @Test
    void aGenericContextGuardTakesTheDirectiveInputs(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Directive, Input, input } from '@angular/core';
                        import { Line } from './line';
                        @Directive({ selector: '[appEachItem]' }) export class EachItemDirective<T> { @Input() appEachItem!: T[];
                          static ngTemplateContextGuard<T>(_d: EachItemDirective<T>, ctx: unknown): ctx is { $implicit: T } { return true; } }
                        @Directive({ selector: '[appRows]' }) export class AliasDirective<T> { @Input('appRows') rows!: T[];
                          static ngTemplateContextGuard<T>(_d: AliasDirective<T>, ctx: unknown): ctx is { $implicit: T } { return true; } }
                        @Directive({ selector: '[appSignals]' }) export class SignalDirective<T> { appSignals = input.required<T[]>();
                          static ngTemplateContextGuard<T>(_d: SignalDirective<T>, ctx: unknown): ctx is { $implicit: T } { return true; } }
                        @Directive({ selector: '[appEach]' }) export class OfDirective<T> { @Input() appEachOf!: T[];
                          static ngTemplateContextGuard<T>(_d: OfDirective<T>, ctx: unknown): ctx is { $implicit: T; next: T } { return true; } }
                        """,
                        "EachItemDirective, AliasDirective, SignalDirective, OfDirective",
                        """
                        <p *appEachItem="lines; let g">{{ g.total }}</p>
                        <p *appRows="lines; let a">{{ a.total }}</p>
                        <p *appSignals="lines; let s">{{ s.total }}</p>
                        <p *appEach="let o of lines; let n = next">{{ n.total }}</p>
                        """);
        assertEquals(Set.of(1, 2, 3, 4), lines(g, "Line.total"));
    }

    @Test
    void aHostBindingIsReadAsATemplate(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { Component } from '@angular/core';
                        import { Line } from './line';
                        @Component({ selector: 'app-page', template: '', host: {
                          'class': 'line.total',
                          '[class.big]': 'line.total > 1',
                          '(click)': 'pick(line.total)',
                          '[title]': 'line.id',
                        } })
                        export class Page { line!: Line; pick(n: number) {} }
                        """);
        assertEquals(Set.of(5, 6), lines(g, "Line.total", "code.ts"));
        assertEquals(Set.of(6), lines(g, "Page.pick", "code.ts"));
        assertEquals(Set.of(7), lines(g, "Line.id", "code.ts"));
    }

    @Test
    void theInputsOfAGenericClassTypeItsOutputs(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Component, Directive, EventEmitter, Input, Output, input, output } from '@angular/core';
                        import { Line } from './line';
                        export class Rows<R> { @Input() rows: R[] = []; @Output() opened = new EventEmitter<R>(); }
                        @Component({ selector: 'app-table', template: '' })
                        export class Table<T> extends Rows<T> {
                          items = input.required<T[]>();
                          picked = output<T>();
                        }
                        @Directive({ selector: '[appPick]' })
                        export class Pick<T> {
                          kept?: T;
                          @Input('appPick') set value(v: T) { this.kept = v; }
                          @Output() picked = new EventEmitter<{ was: T }>();
                        }
                        """,
                        "Table, Pick",
                        """
                        <app-table [items]="lines" (picked)="show($event.total)" />
                        @for (l of lines; track l.id) {
                          <p [appPick]="l" (picked)="show($event.was.total)"></p>
                        }
                        <app-table (picked)="show($event.total)" />
                        <app-table [rows]="lines" (opened)="show($event.total)" />
                        <app-table [items]="lines" (opened)="show($event.total)" />
                        <app-table [items]="last" (picked)="show($event.total)" />
                        """);
        assertEquals(Set.of(1, 3, 6, 7), lines(g, "Line.total"));
        assertEquals(Set.of(1, 7, 8), lines(g, "Table.items"));
    }

    @Test
    void anOutletGivesTheVariablesOfItsTemplateTheirTypes(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Directive, Input } from '@angular/core';
                        import { Other } from './line';
                        @Directive({ selector: 'ng-template[appSays]' })
                        export class Says {
                          @Input() appSays: any;
                          static ngTemplateContextGuard(dir: Says, ctx: unknown): ctx is { $implicit: Other } { return true; }
                        }
                        """,
                        "Says",
                        """
                        <ng-template #row let-item><b>{{ item.total }}</b></ng-template>
                        <ng-container *ngTemplateOutlet="row; context: { $implicit: lines[0] }" />
                        <ng-template #named let-l="line" let-n>{{ l.total }} {{ n.total }}</ng-template>
                        @for (l of lines; track l.id) {
                          <ng-container [ngTemplateOutlet]="named" [ngTemplateOutletContext]="{ line: l }"></ng-container>
                        }
                        <ng-template #tree let-node>
                          {{ node.total }}
                          <ng-container *ngTemplateOutlet="tree, context: { $implicit: node }" />
                        </ng-template>
                        <p *ngTemplateOutlet="on ? tree : other; context: { $implicit: lines[1] }"></p>
                        <ng-template #said appSays let-o>{{ o.total }}</ng-template>
                        <p *ngTemplateOutlet="said; context: { $implicit: lines[1] }"></p>
                        <ng-template #alone let-o>{{ o.total }}</ng-template>
                        <p *ngTemplateOutlet="alone"></p>
                        <p *ngTemplateOutlet="alone; context: { $implicit: lines[0].total }"></p>
                        """);
        assertEquals(Set.of(1, 3, 8, 16), lines(g, "Line.total"));
        assertEquals(Set.of(12), lines(g, "Other.total"));
        assertEquals(Set.of(2, 4, 11, 13, 16), lines(g, "Page.lines"));
    }

    @Test
    void whatAHostDirectiveExposesIsBoundOnItsHost(@TempDir Path root) throws Exception {
        Grammar g =
                page(
                        root,
                        """
                        import { Component, Directive, input, model, output } from '@angular/core';
                        import { Line } from './line';
                        @Directive({})
                        export class Inner { left = output<Line>(); }
                        @Directive({ selector: '[appBadge]', hostDirectives: [{ directive: Inner, outputs: ['left'] }] })
                        export class Badge {
                          badge = input<Line>();
                          hovered = output<Line>();
                          kept = input<Line>();
                          open = model<Line>();
                        }
                        @Directive({})
                        export class Pick<T> { from = input<T[]>(); picked = output<T>(); }
                        @Component({ selector: 'app-host', template: '', hostDirectives: [
                          { directive: Badge, inputs: ['badge', 'open: shown'], outputs: ['hovered: over', 'openChange: shownChange'] },
                          { directive: Pick, inputs: ['from'], outputs: ['picked'] },
                        ] })
                        export class Host {}
                        @Component({ selector: 'app-bare', template: '', hostDirectives: [Badge] })
                        export class Bare {}
                        """,
                        "Host, Bare",
                        """
                        <app-host [badge]="last" (over)="show($event.total)" />
                        <app-host (hovered)="show($event.total)" [kept]="last" />
                        <app-host (left)="show($event.total)" />
                        <app-host [from]="lines" (picked)="show($event.total)" />
                        <app-host [(shown)]="last" (shownChange)="show($event.total)" />
                        <app-bare (hovered)="show($event.total)" [badge]="last" />
                        """);
        assertEquals(Set.of(1, 3, 4, 5), lines(g, "Line.total"));
        assertEquals(Set.of(1), lines(g, "Badge.badge"));
        assertEquals(Set.of(1), lines(g, "Badge.hovered"));
        assertEquals(Set.of(5), lines(g, "Badge.open"));
        assertEquals(Set.of(), lines(g, "Badge.kept"));
        assertEquals(Set.of(3), lines(g, "Inner.left"));
        assertEquals(Set.of(4), lines(g, "Pick.picked"));
    }

    @Test
    void theHooksOfASignalStoreTakeTheStore(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { signalStore, withHooks, withMethods, withState } from '@ngrx/signals';
                        import { withEntities } from '@ngrx/signals/entities';
                        import { Line } from './line';
                        export const Hooked = signalStore(
                          withEntities<Line>(),
                          withHooks({
                            onInit(store) { store.entities()[0].total; },
                            onDestroy: ({ entities }) => entities()[0].total,
                          }),
                          withState({ late: {} as Line }),
                          withHooks((store) => ({ onInit() { store.late().total; } })),
                          withHooks({ onInit: (store) => store.late().total }),
                        );
                        """);
        assertEquals(Set.of(7, 8, 11, 12), lines(g, "Line.total", "code.ts"));
        assertEquals(Set.of(7, 8), lines(g, "Hooked.entities", "code.ts"));
        assertEquals(Set.of(11, 12), lines(g, "Hooked.late", "code.ts"));
    }

    @Test
    void theMethodOfAStreamTakesItsType(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { signalStore, withMethods } from '@ngrx/signals';
                        import { rxMethod } from '@ngrx/signals/rxjs-interop';
                        import { map, of, pipe, switchMap, tap } from 'rxjs';
                        import { Line } from './line';
                        export const Store = signalStore(
                          withMethods(() => ({
                            log: rxMethod<Line>(pipe(tap(l => console.log(l.total)))),
                            load: rxMethod<Line[]>(pipe(
                              switchMap(all => of(all[0])),
                              tap({ next: l => l.total }),
                              map(l => l.total))),
                            one: rxMethod<Line>(lines$ => lines$.pipe(tap(l => l.total))),
                          })),
                          withMethods((store) => ({ again() { store.log({ id: 1, total: 2 }); store.log.destroy(); } })),
                        );
                        """);
        assertEquals(Set.of(7, 10, 11, 12, 14), lines(g, "Line.total", "code.ts"));
        assertEquals(Set.of(14), lines(g, "Store.log", "code.ts"));
    }

    @Test
    void theIdOfAnEntityConfigIsReadFromTheEntity(@TempDir Path root) throws Exception {
        Grammar g =
                code(
                        root,
                        """
                        import { signalStore, type, withMethods } from '@ngrx/signals';
                        import { entityConfig, withEntities } from '@ngrx/signals/entities';
                        import { Line } from './line';
                        const config = entityConfig({
                          entity: type<Line>(),
                          collection: 'line',
                          selectId: (l) => l.id,
                        });
                        const early = entityConfig({ selectId: l => l.id, entity: type<Line>() });
                        export const Store = signalStore(
                          withEntities(config),
                          withEntities(early),
                          withMethods((store) => ({
                            a() { store.lineEntities()[0].id; },
                            b() { store.entities()[0].id; },
                          })),
                        );
                        """);
        assertEquals(Set.of(7, 9, 14, 15), lines(g, "Line.id", "code.ts"));
        assertEquals(Set.of(14), lines(g, "Store.lineEntities", "code.ts"));
    }

    /** A project of one file beside the lines. */
    private static Grammar code(Path root, String text) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/line.ts", LINE);
        Fixtures.write(root, "web/src/code.ts", text);
        return new Grammar(SourceIndex.build(root, 2));
    }

    /** The lines of the page's template that use a member. */
    private static Set<Integer> lines(Grammar g, String member) {
        return lines(g, member, "page.html");
    }

    /** The lines of a file that use a member. */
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

    /** A page that imports what a file declares and has the given template. */
    private static Grammar page(Path root, String declared, String imports, String template)
            throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        Fixtures.write(root, "web/src/line.ts", LINE);
        Fixtures.write(root, "web/src/parts.ts", declared);
        Fixtures.write(root, "web/src/page.html", template);
        Fixtures.write(
                root,
                "web/src/page.ts",
                "import { Component } from '@angular/core';\n"
                        + "import { "
                        + imports
                        + " } from './parts';\n"
                        + "import { Line } from './line';\n"
                        + "@Component({ selector: 'app-page', imports: ["
                        + imports
                        + "],"
                        + " templateUrl: './page.html' })\n"
                        + "export class Page {\n"
                        + "  lines: Line[] = []; on = true; last: any;\n"
                        + "  show(value: any) { return value; }\n"
                        + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }
}
