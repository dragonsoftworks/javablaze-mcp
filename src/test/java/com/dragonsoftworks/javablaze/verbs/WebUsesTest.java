package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** Where TypeScript names a member or a declaration: patterns, object literals, enums, renames. */
class WebUsesTest {

    private static final String API =
            """
            export interface Line { id: number; t: number }
            export interface Noise { id: number; t: number }
            export interface Shop { line: Line; noise: Noise; list: Line[]; pair: [Noise, Line] }
            export interface Maker { make(): Line; later?: () => Promise<Line>; other(): Noise }
            export class Holder { constructor(public held: Line) {} }
            export class Cell<T> { constructor(public held: T) {} }
            export enum Status { Open = 'open', Closed = 'closed' }
            export enum Door { Open, Closed }
            export const Level = { Open: 'low', Closed: 'high' } as const;
            export function load(): Line { return null!; }
            """;

    private static final String HEAD =
            """
            import * as api from './api';
            import { Cell, Door, Holder, Level, Line, Maker, Noise, Shop, Status } from './api';
            declare const one: Line;
            declare const noise: Noise;
            declare const ls: Line[];
            declare const shop: Shop;
            declare const none: Line | undefined;
            declare const opt: Partial<Shop> & { get?: () => Line };
            declare const held: Record<string, Line>;
            declare const on: boolean;
            declare function save(l: Line): void;
            declare function hear(f: (l: Line, n: Noise) => void): void;
            """;

    @Test
    void aPatternReadsTheMembersItNames(@TempDir Path root) throws Exception {
        String uses =
                """
                const { t } = one;
                const { t: other } = one;
                const { t = 1 } = one;
                const { t: other = 1 } = one;
                const { 't': other } = one;
                const { id, ...rest } = one; rest.t;
                const { line: { t } } = shop;
                const { line: { t } = one } = opt;
                const { line: renamed = one } = opt; renamed.t;
                const { line = one } = opt; line.t;
                const { list: [{ t }] } = shop;
                const { pair: [, { t }] } = shop;
                const [{ t }] = ls;
                const [, { t }] = ls;
                const [first, ...more] = ls; more[0].t;
                const [first = one] = ls; first.t;
                const [n, l] = shop.pair; l.t;
                const [n, ...l] = shop.pair; l[0].t;
                function f({ t }: Line) {}
                function f({ line: { t } }: Shop) {}
                function f({ t } = one) {}
                function f([l]: Line[]) { l.t; }
                function f(l = one) { l.t; }
                function f(l?: Line) { l?.t; }
                function f(...all: Line[]) { all[0].t; }
                ls.map(({ t }) => t);
                ls.forEach(function ({ t }) {});
                hear(({ t }) => t);
                hear(function (l) { l.t; });
                for (const { t } of ls) t;
                for (const [i, { t }] of ls.entries()) t;
                for (const k in held) held[k].t;
                for (let i = 0; i < 2; i++) ls[i].t;
                let t; ({ t } = one);
                let x; ({ t: x } = one);
                let x; ({ line: { t: x } } = shop);
                """;
        String others =
                """
                const { t } = noise;
                const { id: t } = one; t;
                const { noise: { t } } = shop;
                const { pair: [{ t }] } = shop;
                const [n, l] = shop.pair; n.t;
                function f(t: number) { return t; }
                hear((l, { t }) => t);
                hear((l, n) => n.t);
                let t; ({ id: t } = one); t;
                let t; ({ t } = noise);
                for (const t of [1, 2]) t;
                """;
        assertUses(root, "Line.t", uses, others);
    }

    @Test
    void anAccessReadsTheMemberHoweverItIsWritten(@TempDir Path root) throws Exception {
        String uses =
                """
                one['t'];
                one["t"] = 2;
                opt.line?.t;
                opt.line!.t;
                opt?.line?.['t'];
                opt.list?.[0]?.t;
                opt.get?.().t;
                held['a'].t;
                held.a?.t;
                one.t++;
                one.t += 1;
                `${one.t}`;
                delete (one as Partial<Line>).t;
                const n: typeof one.t = 1;
                const n: Line['t'] = 1;
                (on ? one : noise).t;
                """;
        String others =
                """
                noise['t'];
                const o = { t: 1 }; o['t'];
                const o = { line: one, t: 1 }; o.t;
                const n: Noise['t'] = 1;
                const t = 't'; t;
                held['t'];
                t: for (;;) break t;
                """;
        assertUses(root, "Line.t", uses, others);
    }

    @Test
    void anObjectWrittenForATypeNamesItsMembers(@TempDir Path root) throws Exception {
        String uses =
                """
                const l: Line = { id: 1, t: 2 };
                const l: Line = { id: 1, 't': 2 };
                const t = 1; const l: Line = { id: 1, t };
                const l: Line = { ...one, t: 2 };
                const l: Line = { id: 1, get t() { return 1; } };
                const l: Line[] = [{ id: 1, t: 2 }];
                const l: Partial<Shop> = { line: { id: 1, t: 2 } };
                const l: Shop['pair'] = [noise, { id: 1, t: 2 }];
                const l: Record<string, Line> = { a: { id: 1, t: 2 } };
                const l: Partial<Line> = { t: 2 };
                const l = { id: 1, t: 2 } satisfies Line;
                const l = { id: 1, t: 2 } as Line;
                const l = <Line>{ id: 1, t: 2 };
                const l: Line = on ? { id: 1, t: 2 } : one;
                const l: Line = none ?? { id: 1, t: 2 };
                const l: Line = none || { id: 1, t: 2 };
                const l: Line = ({ id: 1, t: 2 });
                let l: Line; l = { id: 1, t: 2 };
                shop.line = { id: 1, t: 2 };
                save({ id: 1, t: 2 });
                save(on ? one : { id: 1, t: 2 });
                ls.push({ id: 1, t: 2 });
                new Holder({ id: 1, t: 2 });
                new Cell<Line>({ id: 1, t: 2 });
                function f(): Line { return { id: 1, t: 2 }; }
                async function f(): Promise<Line> { return { id: 1, t: 2 }; }
                function f(l: Line = { id: 1, t: 2 }) {}
                const f = (): Line => ({ id: 1, t: 2 });
                const f: () => Line = () => ({ id: 1, t: 2 });
                const f: () => Line = () => { return { id: 1, t: 2 }; };
                const f: () => Promise<Line> = async () => ({ id: 1, t: 2 });
                const f: () => Line = function () { return { id: 1, t: 2 }; };
                const m: Maker = { make: () => ({ id: 1, t: 2 }), other: () => noise };
                const m: Maker = { make() { return { id: 1, t: 2 }; }, other: () => noise };
                const m: Partial<Maker> = { later: async () => ({ id: 1, t: 2 }) };
                class A implements Maker { make(): Line { return { id: 1, t: 2 }; } other() { return noise; } }
                class A { line: Line = { id: 1, t: 2 }; }
                class A { line?: Line; set() { this.line = { id: 1, t: 2 }; } }
                class A { get line(): Line { return { id: 1, t: 2 }; } }
                """;
        String others =
                """
                const l: Noise = { id: 1, t: 2 };
                const l = { id: 1, t: 2 };
                const o: { line: Line; t: number } = { line: one, t: 1 };
                const l: Shop['pair'] = [{ id: 1, t: 2 }, one];
                const f = (): Noise => ({ id: 1, t: 2 });
                const m: Partial<Maker> = { other: () => ({ id: 1, t: 2 }) };
                const m: Partial<Maker> = { other() { return { id: 1, t: 2 }; } };
                function f(): Line { const inner = () => { return { id: 1, t: 2 }; }; inner(); return one; }
                const n: number = ({ t: 1 }).t;
                const t = 1; const l: Partial<Line> = { id: t };
                const l: Record<string, unknown> & Partial<Line> = { id: 1, name: 't' };
                """;
        assertUses(root, "Line.t", uses, others);
    }

    @Test
    void anEnumMemberIsUsedByItsNameOnItsOwnEnum(@TempDir Path root) throws Exception {
        String uses =
                """
                Status.Open;
                Status['Open'];
                api.Status.Open;
                switch ('open' as Status) { case Status.Open: break; }
                const s: Status.Open = null!;
                const s: api.Status.Open = null!;
                const m = { [Status.Open]: 1 };
                const { Open } = Status;
                """;
        String others =
                """
                Door.Open;
                Door['Open'];
                Level.Open;
                Status.Closed;
                const d: Door.Open = null!;
                const { Open } = Door;
                """;
        assertUses(root, "Status.Open", uses, others);
        assertUses(
                root,
                "Level.Open",
                "Level.Open;\nLevel['Open'];\napi.Level.Open;\n",
                "Door.Open;\nStatus.Open;\n");
    }

    @Test
    void aDeclarationIsUsedUnderEveryNameItIsGiven(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/api.ts", API);
        Fixtures.write(root, "web/src/other.ts", "export interface Line { t: number }\n");
        Fixtures.write(
                root,
                "web/src/barrel.ts",
                "export { Line as Entry } from './api';\n"
                        + "export * as shapes from './api';\n"
                        + "export { Line } from './other';\n");
        Fixtures.write(
                root,
                "web/src/u.ts",
                """
                import * as api from './api';
                import type { Line as Row } from './api';
                import { Entry, shapes, Line } from './barrel';
                import * as barrel from './barrel';
                export function whole(l: api.Line) { }
                export function row(l: Row) { }
                export function entry(l: Entry[]) { }
                export function shape(l: shapes.Line) { }
                export function deep(l: barrel.Entry) { }
                export function other(l: Line) { }
                export function otherDeep(l: barrel.Line) { }
                export function own<Row>(l: Row) { }
                export function inner() { type Entry = string; let e: Entry; }
                """);
        assertEquals(
                """
                used_by (16)
                  web/src/api.ts:1  Line  [type]
                  web/src/api.ts:3  Shop.line  [of web/src/api.ts:1]
                  web/src/api.ts:3  Shop.list  [of web/src/api.ts:1]
                  web/src/api.ts:3  Shop.pair  [of web/src/api.ts:1]
                  web/src/api.ts:4  Maker.later  [of web/src/api.ts:1]
                  web/src/api.ts:4  Maker.make  [of web/src/api.ts:1]
                  web/src/api.ts:5  Holder  [of web/src/api.ts:1]
                  web/src/api.ts:10  load  [of web/src/api.ts:1]
                  web/src/other.ts:1  Line  [type]
                  web/src/u.ts:5  whole  [of web/src/api.ts:1]
                  web/src/u.ts:6  row  [of web/src/api.ts:1]
                  web/src/u.ts:7  entry  [of web/src/api.ts:1]
                  web/src/u.ts:8  shape  [of web/src/api.ts:1]
                  web/src/u.ts:9  deep  [of web/src/api.ts:1]
                  web/src/u.ts:10  other  [of web/src/other.ts:1]
                  web/src/u.ts:11  otherDeep  [of web/src/other.ts:1]
                tests (0)
                """,
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Line")));
    }

    /** The first cases use the target, the others do not. */
    private static void assertUses(Path root, String target, String uses, String others)
            throws Exception {
        List<String> lines = (uses + others).lines().toList();
        StringBuilder text = new StringBuilder(HEAD);
        for (int i = 0; i < lines.size(); i++) {
            text.append("export async function c%d() { %s }\n".formatted(i, lines.get(i)));
        }
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/api.ts", API);
        Fixtures.write(root, "web/src/u.ts", text.toString());
        String rows =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by " + target))
                        + "\n";
        StringBuilder got = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (rows.matches("(?s).*\\bc" + i + "\\b.*")) {
                got.append(lines.get(i)).append('\n');
            }
        }
        assertEquals(uses, got.toString());
    }
}
