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

/** An object that a callback returns has the type the place of the call wants. */
class WebCallbackTypesTest {

    private static final String HEAD =
            """
            import { computed, input, linkedSignal, model, signal, untracked, WritableSignal } from '@angular/core';
            import { useState } from 'react';
            export interface Item { sku: string; qty: number }
            export interface Row { label: string; count: number }
            export interface Noise { label: string; count: number }
            declare const items: Item[];
            declare const rows: Row[];
            declare const on: boolean;
            declare const sg: WritableSignal<Row[]>;
            declare const one: WritableSignal<Row>;
            declare const p: Promise<Item>;
            declare const mp: Map<string, Row>;
            declare function save(rows: Row[]): void;
            declare function load(sku: string): Promise<Item>;
            """;

    /** Each writes {@code Row.label} once at least, and never {@code Noise.label}. */
    private static final String CASES =
            """
            const f = (): Row[] => items.map(i => ({ label: i.sku, count: 1 }));
            const f = (): Row[] => items.map(i => { if (on) { return { label: '', count: 0 }; } return rows[0]; });
            const f = (): Row[] => items.map(function (i) { return { label: i.sku, count: 1 }; });
            const x: Row[] = items.map(i => ({ label: i.sku, count: 1 }));
            const x = items.map<Row>(i => ({ label: i.sku, count: 1 }));
            const x: Row[] = items.filter(i => i.qty).map(i => ({ label: i.sku, count: 1 }));
            const x: Row[] = items.flatMap(i => [{ label: i.sku, count: 1 }]);
            const x: Row[] = items.flatMap(i => ({ label: i.sku, count: 1 }));
            const x: Row[] = [...rows, ...items.map(i => ({ label: i.sku, count: 1 }))];
            const x: Row[] = Array.from({ length: 2 }, (_, n) => ({ label: '' + n, count: n }));
            const x: { all: Row[] } = { all: items.map(i => ({ label: i.sku, count: 1 })) };
            save(items.map(i => ({ label: i.sku, count: 1 })));
            save(rows.map(r => ({ ...r, label: '' })));
            save(rows.map(r => on ? { ...r, label: '' } : r));
            save(rows.map(r => on && r || { label: '', count: 1 }));
            items.reduce((all, i) => ({ label: all.sku, count: 1 }), rows[0]);
            items.reduce<Row>((all, i) => ({ label: i.sku, count: 1 }), null!);
            items.reduce((all, i) => [...all, { label: i.sku, count: 1 }], [] as Row[]);
            const x: Row = items.reduce((all, i) => ({ label: i.sku, count: 1 }), { label: '', count: 0 });
            items.reduceRight((all, i) => ({ label: i.sku, count: 1 }), rows[0]);
            rows.push({ label: '', count: 1 });
            rows.push(rows[0], { label: '', count: 1 });
            rows.splice(0, 1, { label: '', count: 1 });
            rows.with(0, { label: '', count: 1 });
            rows.concat({ label: '', count: 1 });
            rows.concat([{ label: '', count: 1 }]);
            rows.fill({ label: '', count: 1 });
            mp.set('a', { label: '', count: 1 }).set('b', rows[0]);
            sg.set(items.map(i => ({ label: i.sku, count: 1 })));
            sg.set([...sg(), { label: '', count: 1 }]);
            sg.update(l => l.map(r => ({ ...r, label: '' })));
            sg.update(l => [...l, { label: '', count: 1 }]);
            one.update(r => ({ ...r, label: '' }));
            one.update(r => { return { ...r, label: '' }; });
            signal<Row>({ label: '', count: 1 });
            const x: WritableSignal<Row> = signal({ label: '', count: 1 });
            computed<Row>(() => ({ label: '', count: 1 }));
            computed<Row[]>(() => items.map(i => ({ label: i.sku, count: 1 })));
            linkedSignal<Row>(() => ({ label: '', count: 1 }));
            input<Row>({ label: '', count: 1 });
            model<Row>({ label: '', count: 1 }).update(r => ({ ...r, label: '' }));
            useState<Row>(rows[0])[1](r => ({ ...r, label: '' }));
            const f = (): Row => untracked(() => ({ label: '', count: 1 }));
            const f = (): Promise<Row> => p.then(i => ({ label: i.sku, count: 1 }));
            const f = async (): Promise<Row> => p.then(i => ({ label: i.sku, count: 1 }));
            const f = (): Promise<Row> => p.then(async i => ({ label: i.sku, count: 1 }));
            const f = (): Promise<Row[]> => Promise.all(items.map(async i => ({ label: i.sku, count: 1 })));
            const f = async (): Promise<Row[]> => Promise.all(items.map(async i => ({ label: i.sku, count: 1 })));
            const x: Row[] = await Promise.all(items.map(async i => { const l = await load(i.sku); return { label: l.sku, count: 1 }; }));
            const f = (): Promise<Row> => load('a').then(i => i as unknown as Row).catch(() => ({ label: '', count: 1 }));
            """;

    /** None says that its object is a {@code Row}. */
    private static final String UNTYPED =
            """
            items.map(i => ({ label: i.sku, count: 1 }));
            const x = items.map(i => ({ label: i.sku, count: 1 }));
            const x: string[] = items.map(i => ({ label: i.sku, count: 1 })).map(o => 'a');
            rows.map(r => ({ label: 1 }));
            const x: Row[] = items.filter(i => i.qty).map(i => ({ label: i.sku, count: 1 })).slice(1);
            rows.forEach(r => ({ label: 1 }));
            rows.filter(r => ({ label: 1 }));
            rows.sort((a, b) => 0).some(r => ({ label: 1 }));
            signal({ label: '', count: 1 });
            computed(() => ({ label: '', count: 1 }));
            p.then(i => ({ label: i.sku, count: 1 }));
            """;

    @Test
    void anObjectACallbackReturnsHasTheTypeItsPlaceWants(@TempDir Path root) throws Exception {
        Grammar g = cases(root, CASES);
        assertEquals("", missed(g, CASES, "Row.label"));
        assertEquals(CASES, missed(g, CASES, "Noise.label"));
    }

    @Test
    void anObjectNoPlaceAsksForHasNoDeclaredType(@TempDir Path root) throws Exception {
        assertEquals(UNTYPED, missed(cases(root, UNTYPED), UNTYPED, "Row.label"));
    }

    @Test
    void mappersAndSignalUpdatesUseTheFieldsTheySet(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                """
                import { computed, signal } from '@angular/core';
                export interface Item { sku: string; qty: number; }
                export interface Row { label: string; count: number; }
                export function toRows(items: Item[]): Row[] {
                  return items.map(i => ({ label: i.sku, count: i.qty }));
                }
                export class Cart {
                  item = signal<Item>({ sku: 'a', qty: 1 });
                  items = signal<Item[]>([]);
                  first = computed<Row>(() => ({ label: 'x', count: 1 }));
                  more() { this.item.update(i => ({ ...i, qty: 2 })); }
                  set(sku: string) { this.items.update(l => l.map(i => i.sku === sku ? { ...i, qty: 2 } : i)); }
                }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String label = FlatRows.of(g.answer("used_by Row.label"));
        String qty = FlatRows.of(g.answer("used_by Item.qty"));
        for (int at : List.of(5, 10)) {
            assertTrue(label.contains("a.ts:" + at), at + "\n" + label);
        }
        for (int at : List.of(5, 8, 11, 12)) {
            assertTrue(qty.contains("a.ts:" + at), at + "\n" + qty);
        }
    }

    /** A project with one function for each line, {@code c0}, {@code c1} and so on. */
    private static Grammar cases(Path root, String cases) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        List<String> lines = cases.lines().toList();
        StringBuilder text = new StringBuilder(HEAD);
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
}
