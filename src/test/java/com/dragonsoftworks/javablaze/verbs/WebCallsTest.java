package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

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
}
