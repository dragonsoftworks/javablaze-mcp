package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.index.web.Decls;
import com.dragonsoftworks.javablaze.index.web.Syntax;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** TS types and schema consts are targets by name; a joined call that names a type says so. */
class WebTypeTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/OrderApi.java",
                "package shop;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "@RestController @RequestMapping(\"/api/orders\") public class OrderApi {\n"
                    + "  @GetMapping(\"/{id}\") public String get(@PathVariable Long id) { return"
                    + " \"\"; }\n"
                    + "  @GetMapping(\"/mine\") public String mine() { return \"\"; }\n"
                    + "  @PostMapping public void save() { }\n"
                    + "}\n");
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/types.ts",
                "import { z } from 'zod';\n"
                        + "export interface Order { id: number }\n"
                        + "export type Customer = { name: string };\n"
                        + "export const OrderSchema = z.object({ id: z.number() });\n"
                        + "export const Plain = makeThing({});\n"
                        + "export interface Twin { a: number }\n");
        Fixtures.write(root, "web/src/other.ts", "export interface Twin { b: number }\n");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "import axios from 'axios';\n"
                        + "import { Order, Customer, OrderSchema, Twin } from './types';\n"
                        + "export function loadOrder(): Promise<Order> {\n"
                        + "  return axios.get<Order>('/api/orders/1');\n"
                        + "}\n"
                        + "export async function loadMine() {\n"
                        + "  const r: Customer = await axios.get('/api/orders/mine');\n"
                        + "  return r;\n"
                        + "}\n"
                        + "export async function save() {\n"
                        + "  return axios.post<z.infer<typeof OrderSchema>>('/api/orders', {});\n"
                        + "}\n"
                        + "export const t: Twin | null = null;\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void searchListsTypesAndSchemaConstsAsRows(@TempDir Path root) throws Exception {
        String got = FlatRows.of(project(root).answer("search Order"));
        assertTrue(got.contains("web/src/types.ts:2  Order  [type]"), got);
        assertTrue(got.contains("web/src/types.ts:4  OrderSchema  [type]"), got);
        assertTrue(
                FlatRows.of(project(root).answer("search Plain"))
                        .contains("types.ts:5  Plain  [const]"));
        assertTrue(
                FlatRows.of(project(root).answer("search Customer"))
                        .contains("types.ts:3  Customer  [type]"));
    }

    @Test
    void usedByListsTheDeclarationAndTheFilesThatUseIt(@TempDir Path root) throws Exception {
        String got = FlatRows.of(project(root).answer("used_by Order"));
        assertTrue(got.contains("web/src/types.ts:2  Order  [type]"), got);
        assertTrue(got.contains("web/src/api.ts:3  loadOrder"), got);
        assertTrue(got.contains("web/src/api.ts:4  GET /api/orders/1  [type Order]"), got);
    }

    @Test
    void aQualifiedJavaTypeFindsTheWebRowsOfItsSimpleName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/OrderDto.java",
                "package shop; public class OrderDto { private String id; public String getId() {"
                        + " return id; } }");
        Fixtures.write(
                root,
                "src/main/java/shop/OrderController.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController public class OrderController {\n"
                        + "  @GetMapping(\"/order\") public OrderDto get() { return new"
                        + " OrderDto(); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/package.json",
                "{\"name\": \"w\", \"dependencies\": {\"@angular/core\": \"20\"}}");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "import { HttpClient } from '@angular/common/http';\n"
                        + "export interface OrderDto { id: string; }\n"
                        + "export class Api { constructor(private http: HttpClient) {}\n"
                        + "  getItem() { return this.http.get<OrderDto>('/order'); }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertEquals(g.answer("used_by OrderDto"), g.answer("used_by shop.OrderDto"));
    }

    @Test
    void aTypedResultAndAnInferredSchemaNameTheirType(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        assertTrue(
                FlatRows.of(g.answer("used_by Customer"))
                        .contains("api.ts:7  GET /api/orders/mine  [type Customer]"));
        assertTrue(
                FlatRows.of(g.answer("used_by OrderSchema"))
                        .contains("POST /api/orders  [type OrderSchema]"));
        String route = FlatRows.of(g.answer("used_by GET /api/orders/{id}"));
        assertTrue(route.contains("GET /api/orders/1  [type Order]"), route);
    }

    @Test
    void aBuilderNameCountsOnlyWhenImportedFromItsLibrary(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                "import * as v from 'valibot';\nexport const InvoiceSchema = v.object({});\n");
        Fixtures.write(
                root,
                "web/src/b.ts",
                "const v = make();\nexport const LocalThing = v.object({});\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(
                FlatRows.of(g.answer("search InvoiceSchema"))
                        .contains("a.ts:2  InvoiceSchema  [type]"));
        assertTrue(
                FlatRows.of(g.answer("search LocalThing")).contains("b.ts:2  LocalThing  [const]"));
    }

    @Test
    void aNameDeclaredTwiceIsUsedAsImported(@TempDir Path root) throws Exception {
        String got = FlatRows.of(project(root).answer("used_by Twin"));
        assertEquals(2, got.lines().filter(l -> l.contains("[type]")).count(), got);
        assertTrue(got.contains("api.ts:13  t  [of web/src/types.ts:6]"), got);
    }

    @Test
    void globalsRenamedExportsAndCallsOnInjectAreFound(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        Fixtures.write(root, "web/src/version.d.ts", "declare const BUILD_VERSION: string;\n");
        Fixtures.write(root, "web/src/media.ts", "export interface MediaProps { id: number }\n");
        Fixtures.write(
                root,
                "web/src/index.ts",
                "export type { MediaProps as HeroProps } from './media';\n");
        Fixtures.write(
                root,
                "web/src/use.ts",
                "import type { HeroProps } from './index';\n"
                        + "export const shown = BUILD_VERSION;\n"
                        + "export function hero(p: HeroProps) { return p.id; }\n");
        Fixtures.write(
                root,
                "web/src/settings.ts",
                "import { HttpClient } from '@angular/common/http';\n"
                        + "export class Settings {\n"
                        + "  private readonly http = inject(HttpClient);\n"
                        + "  load(url: string) { return this.http.get(url); }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/guard.ts",
                "import { Settings } from './settings';\n"
                        + "export const guard = () =>"
                        + " inject(Settings).load('/api/settings/status');\n");
        Fixtures.write(
                root,
                "src/main/java/a/SettingsController.java",
                "package a;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController class SettingsController {\n"
                        + "  @GetMapping(\"/api/settings/status\") public String status() { return"
                        + " \"\"; }\n"
                        + "}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(
                FlatRows.of(g.answer("used_by BUILD_VERSION")).contains("use.ts:2  shown"),
                FlatRows.of(g.answer("used_by BUILD_VERSION")));
        assertTrue(
                FlatRows.of(g.answer("used_by MediaProps")).contains("use.ts:3  hero"),
                FlatRows.of(g.answer("used_by MediaProps")));
        String route = FlatRows.of(g.answer("used_by GET /api/settings/status"));
        assertTrue(route.contains("guard.ts:2"), route);
    }

    @Test
    void defaultExportsUsedUnderAnotherNameThroughBarrelsAreFound(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(root, "web/src/home.ts", "export default function buildHome() {}\n");
        Fixtures.write(root, "web/src/use.ts", "import home from './home';\nhome();\n");
        Fixtures.write(root, "web/src/impl.ts", "export default function buildThing() {}\n");
        Fixtures.write(root, "web/src/barrel.ts", "export { default as Fancy } from './impl';\n");
        Fixtures.write(
                root,
                "web/src/view.tsx",
                "import { Fancy } from './barrel';\nexport const v = Fancy;\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String home = g.answer("used_by buildHome");
        assertTrue(home.contains("web/src/use.ts:2"), home);
        String thing = g.answer("used_by buildThing");
        assertTrue(thing.contains("web/src/view.tsx:2"), thing);
    }

    private static Grammar aliasProject(Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/customer.ts",
                "import { z } from 'zod';\n"
                        + "export const customerSchema = z.object({ id: z.number() });\n"
                        + "export type Customer = z.infer<typeof customerSchema>;\n"
                        + "export type Other = Array<typeof customerSchema>;\n");
        Fixtures.write(
                root,
                "web/src/page.tsx",
                "import { useForm } from 'react-hook-form';\n"
                        + "import { zodResolver } from '@hookform/resolvers/zod';\n"
                        + "import { Customer, customerSchema } from './customer';\n"
                        + "export function show(c: Customer) { return c; }\n"
                        + "export function form() { return useForm({ resolver:"
                        + " zodResolver(customerSchema) }); }\n");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void anAliasOfInferredSchemaAndItsSchemaShareTheirUsers(@TempDir Path root) throws Exception {
        Grammar g = aliasProject(root);
        String schema = FlatRows.of(g.answer("used_by customerSchema"));
        assertTrue(schema.contains("customer.ts:2  customerSchema  [type]"), schema);
        assertTrue(schema.contains("customer.ts:3  Customer  [type]"), schema);
        assertTrue(schema.contains("page.tsx:4  show"), schema);
        // the resolver call stays a plain use
        assertTrue(schema.contains("page.tsx:5  form"), schema);
        String alias = FlatRows.of(g.answer("used_by Customer"));
        assertTrue(alias.contains("customer.ts:2  customerSchema  [type]"), alias);
        assertTrue(alias.contains("page.tsx:4  show"), alias);
        assertTrue(alias.contains("page.tsx:5  form"), alias);
        String search = FlatRows.of(g.answer("search Customer"));
        assertTrue(search.contains("customer.ts:3  Customer  [type]"), search);
        assertTrue(search.contains("customer.ts:2  customerSchema  [type]"), search);
        // a type that only mentions the schema is no alias
        assertFalse(FlatRows.of(g.answer("used_by Other")).contains("customerSchema  [type]"));
    }

    @Test
    void aSchemaOptionNamesTheTypeOfTheCall(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/shop/CustomerApi.java",
                "package shop;\n"
                    + "import org.springframework.web.bind.annotation.*;\n"
                    + "@RestController @RequestMapping(\"/api/customers\") public class CustomerApi"
                    + " {\n"
                    + "  @GetMapping public String all() { return \"\"; }\n"
                    + "}\n");
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "import axios from 'axios';\n"
                        + "import { customerSchema } from './customer';\n"
                        + "export function all() {\n"
                        + "  return axios.request({ url: '/api/customers', method: 'GET', schema:"
                        + " customerSchema });\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/customer.ts",
                "import { z } from 'zod';\nexport const customerSchema = z.object({});\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(
                FlatRows.of(g.answer("used_by customerSchema"))
                        .contains("GET /api/customers  [type customerSchema]"));
    }

    @Test
    void aHandWrittenIndexBesideAConfigurationFileIsRead(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(root, "web/src/options/configuration.ts", "export const c = 1;\n");
        Fixtures.write(root, "web/src/options/index.ts", "export function option() {}\n");
        Fixtures.write(
                root, "web/src/options/use.ts", "import { option } from './index';\noption();\n");
        String got = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by option"));
        assertTrue(got.contains("options/use.ts:2"), got);
    }

    @Test
    void aTemplateUseBelongsToItsOwnComponentOfThatName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        for (String dir : new String[] {"one", "two"}) {
            String src = "web/src/" + dir + "/";
            Fixtures.write(root, src + "leaf.ts", component("Leaf", "leaf", "", "''"));
            Fixtures.write(
                    root,
                    src + "page.ts",
                    component("Page", dir + "-page", "Leaf", "'<leaf></leaf>'"));
            String tag = "<" + dir + "-page></" + dir + "-page>";
            Fixtures.write(
                    root, src + "root.ts", component("Root" + dir, "r", "Page", "'" + tag + "'"));
        }
        // the template in its own file names no class
        Fixtures.write(
                root,
                "web/src/two/page.ts",
                component("Page", "two-page", "Leaf", "''")
                        .replace("template: ''", "templateUrl: './page.html'"));
        Fixtures.write(root, "web/src/two/page.html", "<leaf></leaf>\n");
        String got =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Leaf depth 3"));
        assertTrue(got.contains("web/src/one/root.ts:3  Rootone"), got);
        assertTrue(got.contains("web/src/two/root.ts:3  Roottwo"), got);
    }

    @Test
    void aComponentSeeItsModuleDeclarationsImportsReexportsAndItself(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/widget.ts",
                "import { Component } from '@angular/core';\n"
                        + "@Component({ selector: 'app-widget', template: '' })\n"
                        + "export class Widget {}\n");
        Fixtures.write(
                root,
                "web/src/shared.module.ts",
                "import { NgModule } from '@angular/core';\n"
                        + "import { Widget } from './widget';\n"
                        + "@NgModule({ declarations: [Widget], exports: [Widget] })\n"
                        + "export class SharedModule {}\n");
        Fixtures.write(
                root,
                "web/src/core.module.ts",
                "import { NgModule } from '@angular/core';\n"
                        + "import { SharedModule } from './shared.module';\n"
                        + "@NgModule({ imports: [SharedModule], exports: [SharedModule] })\n"
                        + "export class CoreModule {}\n");
        Fixtures.write(
                root,
                "web/src/peer.ts",
                "import { Component } from '@angular/core';\n"
                        + "@Component({ selector: 'leaf-peer', template: '' })\n"
                        + "export class Peer {}\n");
        Fixtures.write(
                root,
                "web/src/leaf.ts",
                "import { Component } from '@angular/core';\n"
                        + "@Component({ selector: 'app-leaf', template:"
                        + " '<app-leaf></app-leaf><leaf-peer></leaf-peer><app-widget></app-widget>'"
                        + " })\n"
                        + "export class Leaf {}\n");
        Fixtures.write(
                root,
                "web/src/feature.module.ts",
                "import { NgModule } from '@angular/core';\n"
                        + "import { Leaf } from './leaf';\n"
                        + "import { Peer } from './peer';\n"
                        + "import { CoreModule } from './core.module';\n"
                        + "@NgModule({ declarations: [Leaf, Peer], imports: [CoreModule] })\n"
                        + "export class FeatureModule {}\n");
        Fixtures.write(
                root,
                "web/src/tree.ts",
                "import { Component } from '@angular/core';\n"
                    + "@Component({ selector: 'app-tree', template: '<app-tree></app-tree>' })\n"
                    + "export class Tree {}\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        assertTrue(g.answer("used_by Leaf").contains("web/src/leaf.ts:2  Leaf"), "self");
        assertTrue(g.answer("used_by Peer").contains("web/src/leaf.ts:2  Leaf"), "declared");
        assertTrue(g.answer("used_by Widget").contains("web/src/leaf.ts:2  Leaf"), "imported");
        assertTrue(g.answer("used_by Tree").contains("web/src/tree.ts:2  Tree"), "self");
    }

    @Test
    void aComponentDoesNotSeeWhatItsModuleOnlyExports(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/gadget.ts",
                "import { Component, NgModule } from '@angular/core';\n"
                        + "@Component({ selector: 'app-gadget', template: '' })\n"
                        + "export class Gadget {}\n"
                        + "@NgModule({ declarations: [Gadget], exports: [Gadget] })\n"
                        + "export class GadgetModule {}\n");
        Fixtures.write(
                root,
                "web/src/leaf.ts",
                "import { Component, NgModule } from '@angular/core';\n"
                        + "import { GadgetModule } from './gadget';\n"
                        + "@Component({ selector: 'app-leaf', template: '<app-gadget/>' })\n"
                        + "export class Leaf {}\n"
                        + "@NgModule({ declarations: [Leaf], exports: [GadgetModule] })\n"
                        + "export class LeafModule {}\n");
        String answer = new Grammar(SourceIndex.build(root, 2)).answer("used_by Gadget");
        assertFalse(answer.contains("web/src/leaf.ts"), answer);
    }

    @Test
    void anInputDecoratorOnAnAccessorOrWithOptionsBindsTheTemplate(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"20.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/card.ts",
                "import { Component, Input } from '@angular/core';\n"
                        + "@Component({ selector: 'card', template: '' })\n"
                        + "export class Card {\n"
                        + "  @Input()\n"
                        + "  set title(v: string) {}\n"
                        + "  @Input({ alias: 'sub' }) subtitle = '';\n"
                        + "}\n");
        Fixtures.write(
                root,
                "web/src/page.ts",
                component("Page", "page", "Card", "'<card [title]=\"a\" [sub]=\"b\"></card>'"));
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String title = FlatRows.of(g.answer("used_by Card.title"));
        assertTrue(title.contains("web/src/page.ts:3  Page  [template]"), title);
        String subtitle = FlatRows.of(g.answer("used_by Card.subtitle"));
        assertTrue(subtitle.contains("web/src/page.ts:3  Page  [template]"), subtitle);
    }

    @Test
    void aCycleOfBarrelsHidesNoName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(root, "web/src/a.ts", "export * from './b';\nexport * from './c';\n");
        Fixtures.write(root, "web/src/b.ts", "export * from './a';\n");
        Fixtures.write(root, "web/src/c.ts", "export function deep() {}\n");
        Fixtures.write(
                root, "web/src/use.ts", "import { deep } from './a';\nexport const x = deep();\n");
        String got = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by deep"));
        assertTrue(got.contains("web/src/use.ts:2  x"), got);
    }

    @Test
    void aNameBeyondAsciiIsATargetLikeAnyOther(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/a.ts",
                "export function gr\u00fc\u00dfe() {}\n"
                        + "export interface Gr\u00f6\u00dfe { b: number }\n"
                        + "export { gr\u00fc\u00dfe as \u00fcber };\n");
        Fixtures.write(
                root,
                "web/src/use.ts",
                "import { \u00fcber, Gr\u00f6\u00dfe } from './a';\n"
                        + "export const x = \u00fcber();\n"
                        + "export let y: Gr\u00f6\u00dfe;\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String function = FlatRows.of(g.answer("used_by gr\u00fc\u00dfe"));
        assertTrue(function.contains("web/src/use.ts:2  x"), function);
        String type = FlatRows.of(g.answer("used_by Gr\u00f6\u00dfe"));
        assertTrue(type.contains("web/src/use.ts:3  y"), type);
    }

    @Test
    void aLazyImportUsesTheDefaultExport(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/Page.ts", "export default function Page() {}\n");
        Fixtures.write(
                root,
                "web/src/routes.ts",
                "import { lazy } from 'react';\n"
                        + "export const LazyPage = lazy(() => import('./Page'));\n"
                        + "export const named = () => import('./Page').then((m) => m.other);\n");
        String got = FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Page"));
        assertTrue(got.contains("web/src/routes.ts:2  LazyPage"), got);
        assertFalse(got.contains("routes.ts:3"), got);
    }

    @Test
    void aJsxAttributeUsesThePropOfItsComponent(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(
                root,
                "web/src/Form.tsx",
                "export interface Props { onSave(): void }\n"
                        + "export function Form({ onSave }: Props) { return null; }\n");
        Fixtures.write(
                root,
                "web/src/Home.tsx",
                "import { Form } from './Form';\n"
                        + "export function Home() { return <Form onSave={() => 1}/>; }\n");
        String got =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Props.onSave"));
        assertTrue(got.contains("web/src/Home.tsx:2  Home"), got);
    }

    @Test
    void reactHooksAndFcPropsAreTyped(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/user.ts", "export interface User { email: string }\n");
        Fixtures.write(
                root,
                "web/src/Home.tsx",
                "import { useState, useMemo, useContext, createContext, FC, FunctionComponent }"
                        + " from 'react';\n"
                        + "import { User } from './user';\n"
                        + "export function state() { const [all] = useState<User[]>([]);\n"
                        + "  return all.map(u => u.email); }\n"
                        + "export function lazyState(x: User) { const [one] = useState(() => x);\n"
                        + "  return one.email; }\n"
                        + "export function memo(x: User) { const m = useMemo(() => x, []);\n"
                        + "  return m.email; }\n"
                        + "const Ctx = createContext<User | null>(null);\n"
                        + "export function context() { return useContext(Ctx)?.email; }\n"
                        + "export const List: FC<{ items: User[] }> = ({ items }) =>\n"
                        + "  items.map(i => i.email);\n"
                        + "export const One: FunctionComponent<{ user: User }> = (props) =>\n"
                        + "  props.user.email;\n");
        String got =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by User.email"));
        for (String row :
                List.of(
                        "Home.tsx:4  state",
                        "Home.tsx:6  lazyState",
                        "Home.tsx:8  memo",
                        "Home.tsx:10  context",
                        "Home.tsx:12  List",
                        "Home.tsx:14  One")) {
            assertTrue(got.contains(row), row + " in " + got);
        }
    }

    @Test
    void anInheritedInferredReturnKeepsTheTypeArgument(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"@angular/core\": \"19.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/repo.ts",
                "export interface Item { name: string }\n"
                        + "export class Repo<T> { http: HttpClient; items: T[] = [];\n"
                        + "  all() { return this.http.get<T[]>('/items'); }\n"
                        + "  held() { return this.items; } }\n"
                        + "export class ItemRepo extends Repo<Item> {}\n");
        Fixtures.write(
                root,
                "web/src/list.ts",
                "import { Component, inject } from '@angular/core';\n"
                        + "import { ItemRepo } from './repo';\n"
                        + "@Component({ template: `<p *ngFor=\"let it of x$ | async\">"
                        + "{{ it.name }}</p>` })\n"
                        + "export class List { repo = inject(ItemRepo); x$ = this.repo.all(); }\n"
                        + "export function first(r: ItemRepo) {\n"
                        + "  return r.held()[0].name; }\n");
        String got =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Item.name"));
        assertTrue(got.contains("web/src/list.ts:3  List"), got);
        assertTrue(got.contains("web/src/list.ts:6  first"), got);
    }

    @Test
    void reactNamesReadOffTheWholeImportAreTheNamedOnes(@TempDir Path root) throws Exception {
        Fixtures.write(root, "web/package.json", "{ \"name\": \"w\" }");
        Fixtures.write(root, "web/src/user.ts", "export interface User { email: string }\n");
        Fixtures.write(root, "web/src/Page.ts", "export default function Page() {}\n");
        Fixtures.write(
                root,
                "web/src/Home.tsx",
                "import React from 'react';\n"
                        + "import { User } from './user';\n"
                        + "export function state() { const [all] = React.useState<User[]>([]);\n"
                        + "  return all.map(u => u.email); }\n"
                        + "export function memo(x: User) { const m = React.useMemo(() => x, []);\n"
                        + "  return m.email; }\n"
                        + "const Ctx = React.createContext<User | null>(null);\n"
                        + "export function context() { return React.useContext(Ctx)?.email; }\n"
                        + "export const List: React.FC<{ items: User[] }> = ({ items }) =>\n"
                        + "  items.map(i => i.email);\n"
                        + "export const LazyPage = React.lazy(() => import('./Page'));\n");
        Fixtures.write(
                root,
                "web/src/Other.tsx",
                "import * as R from 'react';\n"
                        + "import { useState as useS } from 'react';\n"
                        + "import { User } from './user';\n"
                        + "export const One: R.FunctionComponent<{ user: User }> = (props) =>\n"
                        + "  props.user.email;\n"
                        + "export function aliased() { const [u] = useS<User>();\n"
                        + "  return u.email; }\n");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String got = FlatRows.of(g.answer("used_by User.email"));
        for (String row :
                List.of(
                        "Home.tsx:4  state",
                        "Home.tsx:6  memo",
                        "Home.tsx:8  context",
                        "Home.tsx:10  List",
                        "Other.tsx:5  One",
                        "Other.tsx:7  aliased")) {
            assertTrue(got.contains(row), row + " in " + got);
        }
        String page = FlatRows.of(g.answer("used_by Page"));
        assertTrue(page.contains("Home.tsx:11  LazyPage"), page);
    }

    private static String component(String name, String selector, String uses, String template) {
        String imported =
                uses.isEmpty()
                        ? "\n"
                        : "import { "
                                + uses
                                + " } from './"
                                + uses.toLowerCase(Locale.ROOT)
                                + "';\n";
        return "import { Component } from '@angular/core';\n"
                + imported
                + "@Component({ selector: '"
                + selector
                + "', imports: ["
                + uses
                + "], template: "
                + template
                + " })\nexport class "
                + name
                + " {}\n";
    }

    @Test
    void aLocalAliasSaysNothingAboutTheTopLevelNameItShadows(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "types.ts",
                "import { z } from 'zod';\n"
                        + "export interface Order { id: string }\n"
                        + "function h() { type Order = z.infer<typeof Local>; }\n"
                        + "export type User = z.infer<typeof UserSchema>;\n"
                        + "type Item = z.infer<typeof ItemSchema>;\n");
        assertEquals(List.of("Order null", "User UserSchema", "Item ItemSchema"), declared(root));
    }

    @Test
    void aBuilderImportedByNameDeclaresASchemaAndAReaderDoesNot(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "types.ts",
                "import { object, string as text, parse } from 'valibot';\n"
                        + "import { array } from './lists';\n"
                        + "export const UserSchema = object({ id: text() });\n"
                        + "const Name = text();\n"
                        + "export const user = parse(UserSchema, {});\n"
                        + "export const all = array([]);\n");
        assertEquals(List.of("UserSchema null", "Name null"), declared(root));
    }

    private static List<String> declared(Path root) {
        return Decls.find(Syntax.standard(), root, List.of("types.ts")).stream()
                .map(d -> d.name() + " " + d.of())
                .toList();
    }
}
