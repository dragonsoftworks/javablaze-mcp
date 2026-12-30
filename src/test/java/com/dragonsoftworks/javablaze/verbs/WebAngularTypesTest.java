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

    /** The lines of the page's template that use a member. */
    private static Set<Integer> lines(Grammar g, String member) {
        Set<Integer> out = new TreeSet<>();
        for (String row : FlatRows.of(g.answer("used_by " + member)).split("\n")) {
            if (row.contains("page.html:")) {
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
