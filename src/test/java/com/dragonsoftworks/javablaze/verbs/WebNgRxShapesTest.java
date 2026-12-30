package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** The edge shapes of NgRx action groups, features and their state types. */
class WebNgRxShapesTest {

    private static final String CODE =
            """
            import { createActionGroup, createFeature, createReducer, emptyProps, on, props, Store } from '@ngrx/store';
            import { Actions, createEffect, ofType } from '@ngrx/effects';
            import { map } from 'rxjs';
            export interface Wallet { currency: string; }
            declare const eventsVar: any;
            declare const configVar: any;
            declare const shared: any;
            declare const notCall: any;
            declare function other(): any;
            export const Valid = createActionGroup({
              source: 'v',
              events: {
                '  Loaded  ': props<{ wallet: Wallet }>(),
                Empty: emptyProps(),
                Plain: props(),
                BadFn: notCall,
                BadCall: other(),
                ...shared,
              },
            });
            export const MissingEvents = createActionGroup({ source: 'x' });
            export const EmptyEvents = createActionGroup({ source: 'x', events: eventsVar });
            export const EmptyPair = createActionGroup({ source: 'x', events: {} });
            export const NoArgs = createActionGroup();
            export const NotObject = createActionGroup(configVar);
            const initial = { wallets: [] as Wallet[] };
            export const Good = createFeature({
              name: 'good',
              reducer: createReducer(
                initial,
                on(Valid.loaded, (state, { wallet }) => ({ ...state, wallets: [wallet] })),
              ),
              extraSelectors: ({ selectWallets }) => {
                const local = selectWallets;
                return { selectOne: local, ['selectComputed']: local, selectEmpty: undefined };
              },
            });
            const plain = createReducer({ wallets: [] as Wallet[] });
            export const NoExtra = createFeature({ name: 'plain', reducer: plain });
            export const NoName = createFeature({ reducer: plain });
            export const EmptyName = createFeature({ name: '', reducer: plain });
            export const VariableName = createFeature({ name: configVar, reducer: plain });
            export const NoReducer = createFeature({ name: 'none' });
            export const NonFnReducer = createFeature({ name: 'nonfn', reducer: 5 });
            export const NoArgsFeature = createFeature();
            export const NotObjectFeature = createFeature(configVar);
            export class Reader {
              constructor(private store: Store) {}
              read() { return this.store.selectSignal(Good.selectWallets)()[0].currency; }
            }
            export class Effects {
              constructor(private actions$: Actions) {}
              load$ = createEffect(() => this.actions$.pipe(
                ofType(Valid.loaded),
                map(({ wallet }) => wallet.currency),
              ));
            }
            """;

    private static final String CODE_1 =
            """
            import { createFeature, createReducer, Store } from '@ngrx/store';
            export interface Wallet { currency: string; }
            export interface S { wallets: Wallet[]; }
            interface Paged { page: Wallet; }
            let unionState: S | null = null;
            let initial: S = { wallets: [] };
            const sat = { wallets: [] as Wallet[] } satisfies S;
            export const UnionFeature = createFeature({ name: 'union', reducer: createReducer(unionState) });
            export const SatFeature = createFeature({ name: 'sat', reducer: createReducer(sat) });
            export const ReturnFeature = createFeature({
              name: 'ret',
              reducer: () => initial,
            });
            export const StateFeature = createFeature({
              name: 'state',
              reducer: createReducer(initial),
            });
            interface D0 { d0: Wallet; }
            interface D1 extends D0 { d1: Wallet; }
            interface D2 extends D1 { d2: Wallet; }
            interface D3 extends D2 { d3: Wallet; }
            interface D4 extends D3 { d4: Wallet; }
            interface D5 extends D4 { d5: Wallet; }
            interface D6 extends D5 { d6: Wallet; }
            interface D7 extends D6 { d7: Wallet; }
            interface D8 extends D7 { d8: Wallet; }
            interface D9 extends D8 { d9: Wallet; }
            interface D10 extends D9 { d10: Wallet; }
            interface D11 extends D10 { d11: Wallet; }
            declare const deep: D11;
            export const DeepFeature = createFeature({ name: 'deep', reducer: createReducer(deep) });
            interface WithMethod { wallet: Wallet; run(): void; }
            declare const withMethod: WithMethod;
            export const MethodFeature = createFeature({
              name: 'method',
              reducer: createReducer(withMethod),
            });
            export class Reader {
              constructor(private store: Store) {}
              union() { return this.store.selectSignal(UnionFeature.selectWallets)()[0].currency; }
              sat() { return this.store.selectSignal(SatFeature.selectWallets)()[0].currency; }
              ret() { return this.store.selectSignal(ReturnFeature.selectWallets)()[0].currency; }
              state() { return this.store.selectSignal(StateFeature.selectStateState)().wallets[0].currency; }
              deep() { return this.store.selectSignal(DeepFeature.selectD0)()?.currency; }
              method() { return this.store.selectSignal(MethodFeature.selectWallet)()?.currency; }
            }
            """;

    @Test
    void actionGroupsReadOnlyTheirPropsAndEmptyPropsCreators(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/code.ts", CODE);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String used = FlatRows.of(g.answer("used_by Wallet.currency"));
        assertTrue(used.contains("Reader.read"), used);
        assertTrue(used.contains("Effects.load$"), used);
    }

    @Test
    void featureStatesFromUnionsSatisfiesAndDeepBasesStillGiveSelectors(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/code.ts", CODE_1);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String used = FlatRows.of(g.answer("used_by Wallet.currency"));
        for (String reader :
                List.of(
                        "Reader.union",
                        "Reader.sat",
                        "Reader.ret",
                        "Reader.state",
                        "Reader.deep",
                        "Reader.method")) {
            assertTrue(used.contains(reader), reader + "\n" + used);
        }
    }
}
