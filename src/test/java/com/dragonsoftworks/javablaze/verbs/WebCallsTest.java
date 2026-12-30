package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** {@code calls} and {@code source} on web declarations. */
class WebCallsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/Orders.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController @RequestMapping(\"/api/orders\") public class Orders {\n"
                        + "  @GetMapping public String all() { return \"\"; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/Cart.java",
                "package shop;\npublic class Cart {\n  int total() { return 1; }\n}\n");
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/cart.ts",
                "/** Rounds a price. */\n"
                        + "\n"
                        + "export function round(n: number) { return n; }\n"
                        + "export const load = async () => {\n"
                        + "  const res = await fetch('/api/orders');\n"
                        + "  return round(await res.json());\n"
                        + "};\n"
                        + "export class Cart {\n"
                        + "  /** The sum. */\n"
                        + "  total() { return round(this.tax()); }\n"
                        + "  private tax() { return round(2); }\n"
                        + "}\n"
                        + "export function show() { return load(); }\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void callsFollowsWebCodeIntoTheRouteItRequests(@TempDir Path root) throws Exception {
        String reply = FlatRows.of(project(root).answer("calls show"));
        assertTrue(reply.contains("web/src/cart.ts:13  load\n"), reply);
        assertTrue(
                reply.contains("web/src/cart.ts:5  GET /api/orders -> Orders.all  [depth 2]"),
                reply);
        assertTrue(reply.contains("web/src/cart.ts:6  round  [depth 2]"), reply);
    }

    @Test
    void sourceShowsAWebDeclarationWithItsComment(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String round = FlatRows.of(g.answer("source round"));
        assertTrue(round.contains("web/src/cart.ts:1-3  round\n1: /** Rounds a price. */"), round);
        assertTrue(FlatRows.of(g.answer("source load")).contains("web/src/cart.ts:4-7  load"));
    }

    @Test
    void aNameOfBothSidesAnswersForBoth(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String source = FlatRows.of(g.answer("source Cart.total"));
        assertTrue(source.contains("Cart.java:3-3"), source);
        assertTrue(source.contains("web/src/cart.ts:9-10  Cart.total"), source);
        String calls = FlatRows.of(g.answer("calls Cart.total"));
        assertTrue(calls.contains("web calls (3)"), calls);
        assertTrue(calls.contains("web/src/cart.ts:10  Cart.tax"), calls);
        assertTrue(calls.contains("web/src/cart.ts:11  round  [depth 2]"), calls);
        assertFalse(FlatRows.of(g.answer("calls Orders.all")).contains("web calls"));
    }

    @Test
    void anAwaitedCallWithTypeArgumentsUsesTheFunctionAndItsResult(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/order.ts",
                "export interface Order { total: number; }\n"
                        + "export async function load<T>(id: number): Promise<T> { return"
                        + " JSON.parse('1'); }\n"
                        + "export async function show() {\n"
                        + "  const o = await load<Order>(1);\n"
                        + "  return o.total;\n"
                        + "}\n"
                        + "export class Client { async send(): Promise<Order> { return o(); } }\n"
                        + "export function client<T>() { return new Client(); }\n"
                        + "export async function send() {\n"
                        + "  const sent = await client<Order>().send();\n"
                        + "  return sent.total;\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String load = FlatRows.of(g.answer("used_by load"));
        assertTrue(load.contains("web/src/order.ts:4  show"), load);
        String total = FlatRows.of(g.answer("used_by Order.total"));
        assertTrue(total.contains("web/src/order.ts:5  show"), total);
        // the await takes the whole chain, not only its first call
        assertTrue(total.contains("web/src/order.ts:11  send"), total);
    }

    @Test
    void callsListsAFunctionHandedOverByName(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "export function viaBase() { return 1; }\n"
                        + "export const viaArrow = () => 2;\n"
                        + "export const plain = 3;\n");
        Fixtures.write(
                root,
                "web/src/use.ts",
                "import { useQuery } from '@tanstack/react-query';\n"
                        + "import { viaBase, viaArrow, plain } from './api';\n"
                        + "export function useUsers() { return useQuery({ queryKey: ['u'], queryFn:"
                        + " viaBase }); }\n"
                        + "export function direct() { return run(viaBase, viaArrow, plain); }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String users = FlatRows.of(g.answer("calls useUsers"));
        assertTrue(users.contains("viaBase"), users);
        String direct = FlatRows.of(g.answer("calls direct"));
        assertTrue(direct.contains("viaBase"), direct);
        assertTrue(direct.contains("viaArrow"), direct);
        assertFalse(direct.contains("plain"), direct);
    }

    @Test
    void destructuredBindingsAreDeclaredByName(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "const feature = makeFeature();\n"
                        + "export const { selectOrders, selectLoading } = feature;\n"
                        + "export const { a: renamed } = feature;\n"
                        + "export const [first, second] = list();\n");
        Fixtures.write(
                root,
                "web/src/page.ts",
                "import { selectLoading, renamed, second } from './store';\n"
                        + "export function show() { return [selectLoading, renamed, second]; }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(
                FlatRows.of(g.answer("used_by selectLoading")).contains("web/src/page.ts:2  show"));
        String renamed = FlatRows.of(g.answer("used_by renamed"));
        assertTrue(renamed.contains("web/src/page.ts:2  show"), renamed);
        assertFalse(renamed.contains("web/src/store.ts"), renamed);
        String second = FlatRows.of(g.answer("used_by second"));
        assertTrue(second.contains("web/src/page.ts:2  show"), second);
        assertFalse(second.contains("web/src/store.ts"), second);
    }

    @Test
    void signalStoreFeaturesDeclareItsMembers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { computed } from '@angular/core';\n"
                        + "import { signalStore, withMethods, withState, withComputed } from"
                        + " '@ngrx/signals';\n"
                        + "export const TaskStore = signalStore(\n"
                        + "  withState({ filter: '' }),\n"
                        + "  withComputed(({ filter }) => ({ upper: computed(() =>"
                        + " filter().toUpperCase()) })),\n"
                        + "  withMethods(() => ({ load() { return 1; } }))\n"
                        + ");\n");
        Fixtures.write(
                root,
                "web/src/task.component.ts",
                "import { Component, inject } from '@angular/core';\n"
                        + "import { TaskStore } from './store';\n"
                        + "@Component({ selector: 'app-task', template: `{{ store.filter() }}{{"
                        + " store.upper() }}` })\n"
                        + "export class TaskComponent {\n"
                        + "  store = inject(TaskStore);\n"
                        + "  ngOnInit() { this.store.load(); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String load = FlatRows.of(g.answer("used_by TaskStore.load"));
        assertTrue(load.contains("web/src/task.component.ts:6  TaskComponent.ngOnInit"), load);
        String calls = FlatRows.of(g.answer("calls TaskComponent.ngOnInit"));
        assertTrue(calls.contains("TaskStore.load"), calls);
        String filter = FlatRows.of(g.answer("used_by TaskStore.filter"));
        assertTrue(
                filter.contains("web/src/task.component.ts:3  TaskComponent  [template]"), filter);
    }

    @Test
    void signalStateGivesItsMembersFromAConstantOrFactory(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\","
                        + " \"@ngrx/signals\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/state.ts",
                "export const initialState = { items: [] as string[], busy: false };\n");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { signalStore, withMethods, withState, withComputed, withProps } from"
                    + " '@ngrx/signals';\n"
                    + "import { computed } from '@angular/core';\n"
                    + "import { initialState } from './state';\n"
                    + "const localState = { count: 0 };\n"
                    + "export const BigStore = signalStore(\n"
                    + "  withState(initialState),\n"
                    + "  withComputed((store) => ({ total: computed(() => store.items().length)"
                    + " })),\n"
                    + "  withMethods(() => ({ add(x: string) { return x; } }))\n"
                    + ");\n"
                    + "export const FactoryStore = signalStore(withState(() => ({ path: '' })));\n"
                    + "export const PropsStore = signalStore(withProps(() => ({ title: '' })));\n"
                    + "export const LocalStore = signalStore(withState(localState));\n");
        Fixtures.write(
                root,
                "web/src/page.component.ts",
                "import { Component, inject } from '@angular/core';\n"
                        + "import { BigStore, FactoryStore, PropsStore, LocalStore } from"
                        + " './store';\n"
                        + "@Component({ selector: 'x', template: `{{ store.total() }}{{"
                        + " store.busy() }}{{ f.path() }}{{ p.title() }}{{ l.count() }}` })\n"
                        + "export class XComponent {\n"
                        + "  store = inject(BigStore);\n"
                        + "  f = inject(FactoryStore);\n"
                        + "  p = inject(PropsStore);\n"
                        + "  l = inject(LocalStore);\n"
                        + "  go() { this.store.add('q'); return this.store.items(); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String items = FlatRows.of(g.answer("used_by BigStore.items"));
        assertTrue(items.contains("web/src/page.component.ts:9  XComponent.go"), items);
        String busy = FlatRows.of(g.answer("used_by BigStore.busy"));
        assertTrue(busy.contains("web/src/page.component.ts:3  XComponent  [template]"), busy);
        String path = FlatRows.of(g.answer("used_by FactoryStore.path"));
        assertTrue(path.contains("web/src/page.component.ts:3  XComponent  [template]"), path);
        String title = FlatRows.of(g.answer("used_by PropsStore.title"));
        assertTrue(title.contains("web/src/page.component.ts:3  XComponent  [template]"), title);
        String count = FlatRows.of(g.answer("used_by LocalStore.count"));
        assertTrue(count.contains("web/src/page.component.ts:3  XComponent  [template]"), count);
    }

    @Test
    void searchListsSignalStoreMembersAndSourceShowsThem(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\","
                        + " \"@ngrx/signals\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { signalStore, withMethods, withState, withComputed, patchState } from"
                        + " '@ngrx/signals';\n"
                        + "import { computed } from '@angular/core';\n"
                        + "export function save(x: string) { return x; }\n"
                        + "export const BigStore = signalStore(\n"
                        + "  withState({ items: [] as string[], busy: false }),\n"
                        + "  withComputed((store) => ({ total: computed(() =>"
                        + " store.items().length) })),\n"
                        + "  withMethods((store) => ({ add(x: string) { patchState(store, { busy:"
                        + " true }); save(x); }, clear: () => 1 }))\n"
                        + ");\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String search = FlatRows.of(g.answer("search BigStore.*"));
        assertTrue(search.contains("web/src/store.ts:5  BigStore.items"), search);
        assertTrue(search.contains("web/src/store.ts:5  BigStore.busy"), search);
        assertTrue(search.contains("web/src/store.ts:6  BigStore.total"), search);
        assertTrue(search.contains("web/src/store.ts:7  BigStore.add"), search);
        assertTrue(search.contains("web/src/store.ts:7  BigStore.clear"), search);
        String source = FlatRows.of(g.answer("source BigStore.add"));
        assertTrue(source.contains("web/src/store.ts:7-7  BigStore.add"), source);
        assertTrue(source.contains("save(x)"), source);
    }

    @Test
    void aCallInsideAnObjectMethodIsHeldByTheStoreMember(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@ngrx/signals\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { signalStore, withMethods, withState } from '@ngrx/signals';\n"
                        + "export function save(x: string) { return x; }\n"
                        + "export const BigStore = signalStore(\n"
                        + "  withState({ items: [] }),\n"
                        + "  withMethods((store) => ({\n"
                        + "    add(x: string) {\n"
                        + "      save(x);\n"
                        + "    },\n"
                        + "  })),\n"
                        + ");\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String used = FlatRows.of(g.answer("used_by save"));
        assertTrue(used.contains("web/src/store.ts:7  BigStore.add"), used);
        String calls = FlatRows.of(g.answer("calls BigStore.add"));
        assertTrue(calls.contains("web/src/store.ts:7  save"), calls);
    }

    @Test
    void aProjectStoreFeatureGivesItsMembers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\","
                        + " \"@ngrx/signals\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { signalStore, signalStoreFeature, withMethods, withState } from"
                        + " '@ngrx/signals';\n"
                        + "export function withLog() {\n"
                        + "  return signalStoreFeature(withMethods(() => ({ log() {} })));\n"
                        + "}\n"
                        + "export const LoggedStore = signalStore(withState({ ready: false }),"
                        + " withLog());\n");
        Fixtures.write(
                root,
                "web/src/log.component.ts",
                "import { Component, inject } from '@angular/core';\n"
                        + "import { LoggedStore } from './store';\n"
                        + "@Component({ selector: 'x', template: '' })\n"
                        + "export class LogComponent {\n"
                        + "  store = inject(LoggedStore);\n"
                        + "  ngOnInit() { this.store.log(); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String used = FlatRows.of(g.answer("used_by LoggedStore.log"));
        assertTrue(used.contains("web/src/log.component.ts:6  LogComponent.ngOnInit"), used);
        String calls = FlatRows.of(g.answer("calls LogComponent.ngOnInit"));
        assertTrue(calls.contains("LoggedStore.log"), calls);
    }

    @Test
    void callsInUnlistedObjectMembersAreHeldByTheDeclarationAround(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@tanstack/react-query\": \"5.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/a.tsx",
                "import { useMutation } from '@tanstack/react-query';\n"
                    + "export function save(x: string) { return x; }\n"
                    + "export function useSave() { return useMutation({ mutationFn: (x: string) =>"
                    + " save(x), onSuccess() { done(); } }); }\n"
                    + "export function done() {}\n"
                    + "export function useForm() { const submit = () => save('s'); return { submit,"
                    + " reset() { done(); } }; }\n"
                    + "export function Page() { const m = useSave(); const f = useForm();"
                    + " f.reset(); return <button onClick={() => m.mutate('q')}>x</button>; }\n"
                    + "export const columns = [{ id: 'a', cell: () => save('c') }];\n"
                    + "export const handlers = { click: () => save('h') };\n"
                    + "export function App() { return <Page />; }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String done = FlatRows.of(g.answer("used_by done depth 3"));
        assertTrue(done.contains("web/src/a.tsx:3  useSave\n"), done);
        assertTrue(done.contains("web/src/a.tsx:5  useForm\n"), done);
        assertTrue(done.contains("web/src/a.tsx:6  Page  [depth 2]"), done);
        assertTrue(done.contains("web/src/a.tsx:9  App  [depth 3]"), done);
        assertFalse(done.contains("onSuccess"), done);
        assertFalse(done.contains("reset"), done);
        String save = FlatRows.of(g.answer("used_by save"));
        assertTrue(save.contains("web/src/a.tsx:3  useSave\n"), save);
        assertTrue(save.contains("web/src/a.tsx:7  columns\n"), save);
        assertTrue(save.contains("web/src/a.tsx:8  handlers.click"), save);
        assertFalse(save.contains("mutationFn"), save);
        assertFalse(save.contains("columns.cell"), save);
    }

    @Test
    void callsInAStoreOrObjectAreHeldBySearchableMembers(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\","
                        + " \"@ngrx/signals\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/state.ts",
                "export interface CartState { lines: string[]; busy: boolean }\n"
                        + "export const initialState: CartState = { lines: [], busy: false };\n");
        Fixtures.write(
                root,
                "web/src/feature.ts",
                "import { signalStoreFeature, withMethods, withState } from '@ngrx/signals';\n"
                        + "export function withLog() { return"
                        + " signalStoreFeature(withState({ logs: 0 }), withMethods(() => ({ log()"
                        + " { audit(); } }))); }\n"
                        + "export const withPager = () => signalStoreFeature(withState({ pageNo:"
                        + " 1 }));\n"
                        + "export function audit() {}\n");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { signalStore, withMethods, withState, withProps, withHooks } from"
                    + " '@ngrx/signals';\n"
                    + "import { inject } from '@angular/core';\n"
                    + "import { initialState } from './state';\n"
                    + "import { withLog, withPager } from './feature';\n"
                    + "export class Api { send() {} }\n"
                    + "export function save(x: string) { return x; }\n"
                    + "export const CartStore = signalStore(withState(initialState), withProps(()"
                    + " => ({ api: inject(Api) })), withLog(), withPager(),\n"
                    + "  withMethods(({ api, ...store }) => ({ add(x: string) { save(x);"
                    + " api.send(); }, clear: () => { save(''); } })),\n"
                    + "  withHooks({ onInit() { save('i'); } }));\n"
                    + "export const plain = { run() { save('p'); }, deep: { go() { save('d'); } }"
                    + " };\n"
                    + "export function outer() { const o = { inner() { save('o'); } }; return o;"
                    + " }\n"
                    + "export function opts() { const o = { onClick: save }; return o; }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String save = FlatRows.of(g.answer("used_by save"));
        assertTrue(save.contains("web/src/store.ts:8  CartStore.add"), save);
        assertTrue(save.contains("web/src/store.ts:8  CartStore.clear"), save);
        assertTrue(save.contains("web/src/store.ts:9  CartStore\n"), save);
        assertTrue(save.contains("web/src/store.ts:10  plain\n"), save);
        assertTrue(save.contains("web/src/store.ts:10  plain.run"), save);
        assertTrue(save.contains("web/src/store.ts:11  outer\n"), save);
        assertTrue(save.contains("web/src/store.ts:12  opts\n"), save);
        assertFalse(save.contains("onInit"), save);
        assertFalse(save.contains("plain.deep"), save);
        assertFalse(save.contains("outer.inner"), save);
        assertFalse(save.contains("opts.onClick"), save);
    }

    @Test
    void stateMembersComeFromTheWrittenType(@TempDir Path root) throws Exception {
        Grammar g = typedStateProject(root);
        String lines = FlatRows.of(g.answer("used_by CartStore.lines"));
        assertTrue(lines.contains("web/src/page.component.ts:3  XComponent  [template]"), lines);
        String busy = FlatRows.of(g.answer("used_by CartStore.busy"));
        assertTrue(busy.contains("web/src/page.component.ts:10  XComponent.go"), busy);
        String alias = FlatRows.of(g.answer("used_by AliasStore.total"));
        assertTrue(alias.contains("web/src/page.component.ts:3  XComponent  [template]"), alias);
        String asserted = FlatRows.of(g.answer("used_by AssertedStore.busy"));
        assertTrue(
                asserted.contains("web/src/page.component.ts:3  XComponent  [template]"), asserted);
    }

    @Test
    void stateMembersComeThroughPartialAndReadonly(@TempDir Path root) throws Exception {
        Grammar g = typedStateProject(root);
        String partial = FlatRows.of(g.answer("used_by PartialStore.lines"));
        assertTrue(
                partial.contains("web/src/page.component.ts:3  XComponent  [template]"), partial);
        String readonly = FlatRows.of(g.answer("used_by ReadonlyStore.busy"));
        assertTrue(
                readonly.contains("web/src/page.component.ts:3  XComponent  [template]"), readonly);
    }

    @Test
    void selectorsAndReducersCarryTheStateAndTheirResult(@TempDir Path root) throws Exception {
        Grammar g = ordersProject(root);
        String total = FlatRows.of(g.answer("used_by Order.total"));
        for (String user :
                List.of(
                        "orders.ts:9  reducer x2  [also :10]",
                        "Page.piped",
                        "Page.selected",
                        "Page.signalled",
                        "Page.one",
                        "Typed.mapped",
                        "Typed.keyed")) {
            assertTrue(total.contains(user), user + "\n" + total);
        }
        String orders = FlatRows.of(g.answer("used_by OrdersState.orders"));
        assertTrue(orders.contains("orders.ts:13  all"), orders);
        String picked = FlatRows.of(g.answer("used_by OrdersState.picked"));
        assertTrue(picked.contains("orders.ts:14  picked"), picked);
    }

    @Test
    void stateMembersTakeTheTypeWrittenOnTheCall(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@ngrx/signals\": \"20.0.0\" } }\n");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { patchState, signalStore, withMethods, withState } from '@ngrx/signals';\n"
                    + "export interface Order { total: number }\n"
                    + "export interface OrdersState { orders: Order[]; last?: Order }\n"
                    + "export const OrdersStore = signalStore(\n"
                    + "  withState<OrdersState>({ orders: [] }),\n"
                    + "  withMethods((store) => ({\n"
                    + "    sum() { return store.orders().map((o) => o.total); },\n"
                    + "    last1() { return store.last()?.total; },\n"
                    + "    drop() { patchState(store, (state) => ({ orders: state.orders.filter((o)"
                    + " => o.total > 1) })); },\n"
                    + "  })),\n"
                    + ");\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String total = FlatRows.of(g.answer("used_by Order.total"));
        for (String line : List.of("store.ts:7 ", "store.ts:8 ", "store.ts:9 ")) {
            assertTrue(total.contains(line), line + "\n" + total);
        }
        String last = FlatRows.of(g.answer("used_by OrdersStore.last"));
        assertTrue(last.contains("store.ts:8 "), last);
    }

    @Test
    void signalStoreStateAndEntityUpdatersAreTyped(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@ngrx/signals\": \"20.0.0\" } }\n");
        Fixtures.write(
                root,
                "web/src/store.ts",
                """
                import { getState, patchState, signalStore, type, withMethods, withState } from '@ngrx/signals';
                import { entityConfig, setAllEntities, updateEntities, updateEntity } from '@ngrx/signals/entities';
                export interface StockItem { qty: number; }
                export interface Shipment { id: number; code: string; }
                export const shipmentConfig = entityConfig({ entity: type<Shipment>(), collection: 'shipments', selectId: (s) => s.id });
                export const Store = signalStore(
                  withState({ items: [] as StockItem[] }),
                  withMethods((store) => ({
                    readState() { return getState(store).items[0]?.qty; },
                    renameShipment(id: number) {
                      patchState(store, updateEntity({ id, changes: (s) => ({ code: s.code + '!' }) }, shipmentConfig));
                    },
                    renameAll() {
                      patchState(store, updateEntities({ predicate: (s) => s.code === 'x', changes: (s) => ({ code: s.code }) }, shipmentConfig));
                    },
                    replaceAll(rows: Shipment[]) {
                      patchState(store, setAllEntities(rows, shipmentConfig));
                    },
                  })),
                );
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String qty = FlatRows.of(g.answer("used_by StockItem.qty"));
        assertTrue(qty.contains("store.ts:9 "), qty);
        String code = FlatRows.of(g.answer("used_by Shipment.code"));
        assertTrue(code.contains("store.ts:11 "), code);
        assertTrue(code.contains("store.ts:14 "), code);
    }

    private static Grammar ordersProject(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@ngrx/store\": \"20.0.0\" } }\n");
        Fixtures.write(
                root,
                "web/src/orders.ts",
                "import { createAction, createFeatureSelector, createReducer, createSelector, on,"
                    + " props, select, Store } from '@ngrx/store';\n"
                    + "export interface Order { id: number; total: number }\n"
                    + "export interface OrdersState { orders: Order[]; picked: Order | null }\n"
                    + "export const loaded = createAction('loaded', props<{ orders: Order[]"
                    + " }>());\n"
                    + "export const cleared = createAction('cleared');\n"
                    + "export const initial: OrdersState = { orders: [], picked: null };\n"
                    + "export const reducer = createReducer(\n"
                    + "  initial,\n"
                    + "  on(loaded, (state, { orders }) => ({ ...state, orders: orders.filter((o)"
                    + " => o.total > 1) })),\n"
                    + "  on(cleared, (state) => ({ ...state, orders: state.orders.filter((o) =>"
                    + " o.total > 2) })),\n"
                    + ");\n"
                    + "export const feature = createFeatureSelector<OrdersState>('orders');\n"
                    + "export const all = createSelector(feature, (state) => state.orders);\n"
                    + "export const picked = createSelector(feature, all, (state, orders) =>"
                    + " state.picked ?? orders[0]);\n"
                    + "export const byId = (id: number) => createSelector(all, (orders) =>"
                    + " orders.find((o) => o.id === id)!);\n"
                    + "export class Page {\n"
                    + "  constructor(private store: Store) {}\n"
                    + "  piped() { this.store.pipe(select(picked)).subscribe((o) => o.total); }\n"
                    + "  selected() { this.store.select(all).subscribe((os) => os[0].total); }\n"
                    + "  signalled() { return this.store.selectSignal(picked)().total; }\n"
                    + "  one() { return this.store.selectSignal(byId(1))().total; }\n"
                    + "}\n"
                    + "export class Typed {\n"
                    + "  constructor(private store: Store<{ orders: OrdersState }>) {}\n"
                    + "  mapped() { return this.store.selectSignal((s) =>"
                    + " s.orders.picked)()!.total; }\n"
                    + "  keyed() { this.store.select('orders').subscribe((s) => s.picked!.total);"
                    + " }\n"
                    + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static Grammar typedStateProject(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\","
                        + " \"@ngrx/signals\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/state.ts",
                "export interface CartState { lines: string[]; busy: boolean }\n"
                    + "export type AliasState = { total: number };\n"
                    + "export const initialState: CartState = { lines: [], busy: false };\n"
                    + "export const partialState: Partial<CartState> = { lines: [] };\n"
                    + "export const readonlyState: Readonly<CartState> = { lines: [], busy: false"
                    + " };\n"
                    + "export const aliasState: AliasState = { total: 0 };\n"
                    + "export const assertedState = { lines: [], busy: false } as CartState;\n");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { signalStore, withState } from '@ngrx/signals';\n"
                        + "import {\n"
                        + "  initialState,\n"
                        + "  partialState,\n"
                        + "  readonlyState,\n"
                        + "  aliasState,\n"
                        + "  assertedState,\n"
                        + "} from './state';\n"
                        + "export const CartStore = signalStore(withState(initialState));\n"
                        + "export const PartialStore = signalStore(withState(partialState));\n"
                        + "export const ReadonlyStore = signalStore(withState(readonlyState));\n"
                        + "export const AliasStore = signalStore(withState(aliasState));\n"
                        + "export const AssertedStore = signalStore(withState(assertedState));\n");
        Fixtures.write(
                root,
                "web/src/page.component.ts",
                "import { Component, inject } from '@angular/core';\n"
                        + "import { CartStore, PartialStore, ReadonlyStore, AliasStore,"
                        + " AssertedStore } from './store';\n"
                        + "@Component({ selector: 'x', template: `{{ c.lines() }}{{ p.lines() }}{{"
                        + " r.busy() }}{{ a.total() }}{{ s.busy() }}` })\n"
                        + "export class XComponent {\n"
                        + "  c = inject(CartStore);\n"
                        + "  p = inject(PartialStore);\n"
                        + "  r = inject(ReadonlyStore);\n"
                        + "  a = inject(AliasStore);\n"
                        + "  s = inject(AssertedStore);\n"
                        + "  go() { this.c.busy(); }\n"
                        + "}\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void storeFeatureParametersCarryTheMembersBeforeThem(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\","
                        + " \"@ngrx/signals\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/store.ts",
                "import { signalStore, withMethods, withState, withProps } from"
                        + " '@ngrx/signals';\n"
                        + "import { inject } from '@angular/core';\n"
                        + "export class Api { send() {} }\n"
                        + "export const CartStore = signalStore(\n"
                        + "  withState({ lines: [] as string[], busy: false }),\n"
                        + "  withProps(() => ({ api: inject(Api) })),\n"
                        + "  withMethods(({ api, ...store }) => ({\n"
                        + "    add(x: string) { api.send(); save(x); },\n"
                        + "    reload() { return store.lines(); }\n"
                        + "  })),\n"
                        + "  withMethods((store) => ({ check() { return store.busy(); } }))\n"
                        + ");\n"
                        + "export function save(x: string) { return x; }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String send = FlatRows.of(g.answer("used_by Api.send"));
        assertTrue(send.contains("web/src/store.ts:8  CartStore.add"), send);
        String lines = FlatRows.of(g.answer("used_by CartStore.lines"));
        assertTrue(lines.contains("web/src/store.ts:9  CartStore.reload"), lines);
        String busy = FlatRows.of(g.answer("used_by CartStore.busy"));
        assertTrue(busy.contains("web/src/store.ts:11  CartStore.check"), busy);
        String save = FlatRows.of(g.answer("used_by save"));
        assertTrue(save.contains("web/src/store.ts:8  CartStore.add"), save);
    }
}
