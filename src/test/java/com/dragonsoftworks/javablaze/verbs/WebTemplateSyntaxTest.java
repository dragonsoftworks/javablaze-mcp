package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** What the syntax of an Angular template says: one component for each template, one a line. */
class WebTemplateSyntaxTest {

    private static final String USES =
            """
            <!-- <b> {{ one.id }} -->{{ one.total }}
            @let sum = one.total; {{ sum }}
            @let quoted = show('a;b', one); {{ quoted.total }}
            1 < 2 {{ one.total }}
            <p title="a {{ one.id }} b {{ one.total }}"></p>
            <p id=plain [hidden]=one.total></p>
            <p id=plain [hidden]=one.id>{{ one.total }}</p>
            {{ show('it\\'s }}', one.total) }}
            {{ show('it\\'s | a', (lines | slice: 0:1)[0].total) }}
            <br> <img [alt]="one.total"/>
            {lines.length, plural, =0 {none} =1 {{{ one.total }} item} other {many}}
            {one.total, select, 1 {one} other {{{ one.id }}}}
            {on, select, true {a} other {b}} @if (on) { {{ one.total }} }
            <style>p { color: red } @media print { a { b: c } } </style>{{ one.total }}
            me@example.com @unknown {{ one.total }}
            @if (show('it\\'s; as x', one); as l) { {{ l.total }} }
            @if (on) { } @else if (one; as l) { {{ l.total }} }
            @if (on) { } @else { {{ one.total }} }
            @for (l of lines; track l.total) { }
            @for (l of lines; track l.id; let i = $index, last = $last) { {{ i }} {{ last }} {{ l.total }} }
            @for (l of lines; track $index) { } @empty { {{ one.total }} }
            @switch (one.total) { @case (1) { a } }
            @switch (one.id) { @case (one.total) { a } }
            @switch (one.id) { @case (1) { a } @default { {{ one.total }} } }
            @defer (on viewport; when one.total) { a }
            @defer (on idle; prefetch when one.total) { a }
            @defer (hydrate when one.total > 1) { a }
            @defer { a } @placeholder (minimum 1s) { {{ one.total }} }
            @defer { a } @loading (after 1s; minimum 1s) { b } @error { {{ one.total }} }
            <div *ngFor="let l of lines; let n = index; trackBy: show"><div>{{ n }}</div>{{ l.total }}</div>
            <p *ngIf="one as l; else none">{{ l.total }}</p>
            <div *ngIf="on"><p *ngFor="let l of lines"><b>{{ l.total }}</div>
            <ng-template #none let-l><b>{{ one.total }}</b></ng-template>
            <img *ngFor="let l of lines" [alt]="l.total"> <input *ngIf="on; else none">
            <p bind-title="one.total" (click)=""></p>
            <p [class.big]="one.total > 1" [style.width.px]="one.id"></p>
            <p (click)="on = !on; show(one.total)"></p>
            """;

    private static final String NOT =
            """
            <!-- {{ one.total }} --> {{ one.id }}
            <script>if (a < b) { "{{ one.total }}" }</script>
            <p title="one.total">one.total { one.total }</p>
            <p *ngFor="let one of others">{{ one.total }}</p>
            @for (one of others; track one.total) { {{ one.total }} }
            @if (others[0]; as one) { {{ one.total }} }
            @let one = others[0]; {{ one.total }}
            """;

    @Test
    void aTemplateUsesWhatItsExpressionsName(@TempDir Path root) throws Exception {
        Grammar g = pages(root, USES);
        assertEquals(USES, using(g, USES, "Line.total"));
        assertEquals("", using(g, USES, "Other.total"));
    }

    @Test
    void whatIsNoExpressionOrHiddenIsNoUse(@TempDir Path root) throws Exception {
        Grammar g = pages(root, NOT);
        assertEquals("", using(g, NOT, "Line.total"));
        assertEquals(
                String.join("\n", NOT.lines().skip(3).toList()) + "\n",
                using(g, NOT, "Other.total"));
    }

    /** A project with one component for each template: {@code Page0}, {@code Page1} and so on. */
    private static Grammar pages(Path root, String templates) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/line.ts",
                """
                export interface Line { id: number; total: number }
                export interface Other { id: number; total: number }
                """);
        List<String> all = templates.lines().toList();
        for (int i = 0; i < all.size(); i++) {
            Fixtures.write(root, "web/src/page%d.html".formatted(i), all.get(i));
            Fixtures.write(
                    root,
                    "web/src/page%d.ts".formatted(i),
                    """
                    import { Component } from '@angular/core';
                    import { Line, Other } from './line';
                    @Component({ selector: 'app-page%1$d', templateUrl: './page%1$d.html' })
                    export class Page%1$d {
                      one!: Line; lines: Line[] = []; others: Other[] = []; on = true;
                      show(...values: any[]) { return this.one; }
                    }
                    """
                            .formatted(i));
        }
        return new Grammar(SourceIndex.build(root, 2));
    }

    /** The templates that {@code used_by} lists for a member. */
    private static String using(Grammar g, String templates, String member) {
        String rows = FlatRows.of(g.answer("used_by " + member));
        List<String> all = templates.lines().toList();
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < all.size(); i++) {
            if (rows.contains("page" + i + ".html:")) {
                out.append(all.get(i)).append('\n');
            }
        }
        return out.toString();
    }
}
