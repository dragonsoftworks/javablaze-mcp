package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Wrapper helpers: choices, relays, base fields, options passed in calls and shadowed names. */
class WrappersHelpersTest {

    @TempDir Path root;

    private List<String> rows(String... files) throws Exception {
        return WebIndex.build(Syntax.standard(), root, List.of(files)).requests().stream()
                .map(r ->
                        r.verb()
                                + " "
                                + r.url()
                                + " "
                                + r.file()
                                + ":"
                                + r.line()
                                + " "
                                + r.function())
                .sorted()
                .toList();
    }

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @Test
    void aRelayedWrapperWithAChoiceOfBasesSendsEachBase() throws Exception {
        write(
                "src/base.ts",
                """
                export const TWO = isProd ? '/v1' : '/v2';
                export function sendTwo(path: string) { return fetch(TWO + path); }
                export function relay(path: string) { return sendTwo(path); }
                export const top = relay('/top');
                """);
        write(
                "src/use.ts",
                """
                import { relay } from './base';
                export function via() { return relay('/via'); }
                """);
        write("src/page.html", "<div>page</div>\n");
        write("src/notes.md", "notes\n");
        assertEquals(
                List.of(
                        "GET /v1/top src/base.ts:4 ",
                        "GET /v1/via src/use.ts:2 via",
                        "GET /v2/top src/base.ts:4 ",
                        "GET /v2/via src/use.ts:2 via"),
                rows("src/base.ts", "src/use.ts", "src/page.html", "src/notes.md"));
    }

    @Test
    void anAliasedWrapperBesideAMemberWrapperAndAShadowedName() throws Exception {
        write(
                "src/http.ts",
                """
                export function apiFetch(url: string) { return fetch(url); }
                export function loadData(url: string) { return fetch(url); }
                """);
        write(
                "src/orders.ts",
                """
                export class Orders {
                  get(url: string) { return fetch(url); }
                }
                export const orders = new Orders();
                """);
        write(
                "src/use.ts",
                """
                import { apiFetch as req } from './http';
                import { orders } from './orders';
                function loadData(url: string) { return url; }
                export function a() { return req('/api/alias'); }
                export function b() { return orders.get('/api/orders'); }
                export function c() { return loadData('/api/local'); }
                """);
        assertEquals(
                List.of("GET /api/alias src/use.ts:4 a", "GET /api/orders src/use.ts:5 b"),
                rows("src/http.ts", "src/orders.ts", "src/use.ts"));
    }

    @Test
    void aWrapperTypedFieldFromABaseClassIsTheCallersWrapper() throws Exception {
        write(
                "src/api.ts",
                """
                export class Api {
                  get(url: string) { return fetch(url); }
                }
                """);
        write(
                "src/base.ts",
                """
                import { Api } from './api';
                export class Base {
                  protected api: Api;
                  constructor(api: Api) { this.api = api; }
                }
                """);
        write(
                "src/child.ts",
                """
                import { Base } from './base';
                export class Child extends Base {
                  load() { return this.api.get('/api/orders'); }
                }
                """);
        assertEquals(
                List.of("GET /api/orders src/child.ts:3 load"),
                rows("src/api.ts", "src/base.ts", "src/child.ts"));
    }

    @Test
    void anOptionsParameterPassedInsideACallBuildsTheCallersVerb() throws Exception {
        write(
                "src/http.ts",
                """
                export function send(url: string, options?: RequestInit) { return fetch(url, options); }
                export function cached(path: string, options?: RequestInit) {
                  return send(`/api${path}`, merge({ headers: {} }, options));
                }
                export function raw(path: string, settings?: RequestInit) {
                  return send(`/raw${path}`, merge({}, settings));
                }
                """);
        write(
                "src/use.ts",
                """
                import { cached, raw } from './http';
                export function list() { return cached('/orders'); }
                export function save() { return cached('/orders', { method: 'POST' }); }
                export function other() { return raw('/x'); }
                """);
        assertEquals(
                List.of("GET /api/orders src/use.ts:2 list", "POST /api/orders src/use.ts:3 save"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void aDefaultUrlParameterAndABodyParameterAreRead() throws Exception {
        write(
                "src/http.ts",
                """
                export function getOrders(path = '/api/orders') { return fetch(path); }
                export function post(url: string, body: unknown) {
                  return fetch(url, { method: 'POST', body });
                }
                """);
        write(
                "src/use.ts",
                """
                import { getOrders, post } from './http';
                export const a = () => getOrders();
                export const b = () => post('/api/items', { id: 1 });
                """);
        assertEquals(
                List.of("GET /api/orders src/use.ts:2 a", "POST /api/items src/use.ts:3 b"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void renamedAndDefaultedPartsOfAPatternFold() throws Exception {
        write(
                "src/urls.service.ts",
                """
                import { HttpClient } from '@angular/common/http';
                const CONFIG = { api: '/api', orders: '/orders', nested: { items: '/items' } };
                const { api: root, orders = '/none', nested: { items } } = CONFIG;
                function renamed({ base: b = '/v1', path: p }: { base?: string; path: string }) {
                  return `${b}${p}`;
                }
                function quoted({ 'path': p }: { path: string }) { return '/v3' + p; }
                export class UrlsService {
                  constructor(private http: HttpClient) {}
                  a() { return this.http.get(root + orders); }
                  b() { return this.http.get(`${root}${items}`); }
                  d() { return this.http.get(renamed({ path: '/d' })); }
                  e() { return this.http.get(renamed({ base: '/v2', path: '/e' })); }
                  f() { return this.http.get(quoted({ path: '/f' })); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/items src/urls.service.ts:11 b",
                        "GET /api/orders src/urls.service.ts:10 a",
                        "GET /v1/d src/urls.service.ts:12 d",
                        "GET /v2/e src/urls.service.ts:13 e",
                        "GET /v3/f src/urls.service.ts:14 f"),
                rows("src/urls.service.ts"));
    }
}
