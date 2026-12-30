package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.model.web.Request;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The calls of wrappers, and which declaration a name in them means. */
class WrappersTest {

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

    private void apiFetch() throws Exception {
        write(
                "src/http.ts",
                """
                export function apiFetch(url: string) { return fetch(url); }
                export { apiFetch as default };
                """);
    }

    @Test
    void aFileThatDeclaresAWrapperStillCallsOtherWrapperMethods() throws Exception {
        write(
                "src/orders.ts",
                """
                export class Orders {
                  get(url: string) { return fetch(url); }
                }
                export const orders = new Orders();
                """);
        write(
                "src/api.ts",
                """
                import { orders } from './orders';
                export function apiFetch(url: string) { return fetch(url); }
                export function load() { return orders.get('/api/orders'); }
                """);
        assertEquals(
                List.of("GET /api/orders src/api.ts:3 load"), rows("src/orders.ts", "src/api.ts"));
    }

    @Test
    void aCallWithTypeArgumentsIsACall() throws Exception {
        apiFetch();
        write(
                "src/orders.ts",
                """
                export class Orders {
                  get(url: string) { return fetch(url); }
                }
                export const orders = new Orders();
                """);
        write(
                "src/plain.ts",
                """
                import { apiFetch } from './http';
                export function one() { return apiFetch<Order>('/api/one'); }
                export function page() { return apiFetch<Page<Order>>('/api/page'); }
                """);
        write(
                "src/member.ts",
                """
                import { orders } from './orders';
                export function all() { return orders.get<Page<Order>>('/api/all'); }
                """);
        assertEquals(
                List.of(
                        "GET /api/all src/member.ts:2 all",
                        "GET /api/one src/plain.ts:2 one",
                        "GET /api/page src/plain.ts:3 page"),
                rows("src/http.ts", "src/orders.ts", "src/plain.ts", "src/member.ts"));
    }

    @Test
    void anAwaitedCallWithTypeArgumentsIsACall() throws Exception {
        apiFetch();
        write(
                "src/orders.ts",
                """
                export class Orders {
                  get(url: string) { return fetch(url); }
                }
                export const orders = new Orders();
                """);
        write(
                "src/plain.ts",
                """
                import { apiFetch } from './http';
                export async function one() { return await apiFetch<Order>('/api/one'); }
                export async function raw() { return await fetch<Order>('/api/raw'); }
                """);
        write(
                "src/member.ts",
                """
                import { orders } from './orders';
                export async function all() { return await orders.get<Page<Order>>('/api/all'); }
                """);
        write(
                "src/axios.ts",
                """
                import axios from 'axios';
                export async function list() { return await axios.get<Order>('/api/orders'); }
                """);
        assertEquals(
                List.of(
                        "GET /api/all src/member.ts:2 all",
                        "GET /api/one src/plain.ts:2 one",
                        "GET /api/orders src/axios.ts:2 list",
                        "GET /api/raw src/plain.ts:3 raw"),
                rows(
                        "src/http.ts",
                        "src/orders.ts",
                        "src/plain.ts",
                        "src/member.ts",
                        "src/axios.ts"));
        assertEquals(
                List.of("Order"),
                WebIndex.build(Syntax.standard(), root, List.of("src/axios.ts")).requests().stream()
                        .map(Request::type)
                        .toList());
    }

    @Test
    void aRenamedImportOfAWrapperIsCalled() throws Exception {
        apiFetch();
        write(
                "src/named.ts",
                """
                import { apiFetch as req } from './http';
                export function a() { return req('/api/named'); }
                """);
        write(
                "src/renamed.ts",
                """
                import send from './http';
                export function b() { return send('/api/default'); }
                """);
        assertEquals(
                List.of("GET /api/default src/renamed.ts:2 b", "GET /api/named src/named.ts:2 a"),
                rows("src/http.ts", "src/named.ts", "src/renamed.ts").stream().sorted().toList());
    }

    @Test
    void aNameIsTheInnermostDeclarationAroundItsUse() throws Exception {
        write(
                "src/api.ts",
                """
                const url = '/api/right';
                export function outer() {
                  function inner() { const url = '/api/wrong'; return url; }
                  return fetch(url);
                }
                export function after() {
                  const done = fetch(url);
                  if (done) { const url = '/api/block'; }
                }
                export function nested() {
                  const base = '/api/closure';
                  return () => fetch(base);
                }
                export function shadowed(ids: string[]) {
                  ids.forEach((url) => fetch(url));
                  const { url: other } = window;
                  return fetch(other);
                }
                export function hoisted(on: boolean) {
                  if (on) { var url = '/api/var'; }
                  return fetch(url);
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/closure src/api.ts:12 nested",
                        "GET /api/right src/api.ts:4 outer",
                        "GET /api/right src/api.ts:7 after",
                        "GET /api/var src/api.ts:21 hoisted"),
                rows("src/api.ts"));
    }

    @Test
    void theArgumentsOfAWrapperCallReadTheirOwnScope() throws Exception {
        apiFetch();
        write(
                "src/use.ts",
                """
                import { apiFetch } from './http';
                const url = '/api/right';
                export function outer() {
                  function inner() { const url = '/api/wrong'; return url; }
                  return apiFetch(url);
                }
                export function f() {
                  const urls = { item: '/api/orders' };
                  return apiFetch(urls.item);
                }
                export function g() {
                  const urls = { item: '/api/users' };
                  return apiFetch(urls.item);
                }
                export function h(urls: Urls) { return apiFetch(urls.item); }
                export function i() {
                  const urlFor = (id: string) => `/api/i/${id}`;
                  return apiFetch(urlFor('1'));
                }
                export function j() {
                  function urlFor(id: string) { return `/api/j/${id}`; }
                  return apiFetch(urlFor('1'));
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/i/1 src/use.ts:18 i",
                        "GET /api/j/1 src/use.ts:22 j",
                        "GET /api/orders src/use.ts:9 f",
                        "GET /api/right src/use.ts:5 outer",
                        "GET /api/users src/use.ts:13 g"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void anInstanceAndAClientAreSeenOnlyInTheirScope() throws Exception {
        write(
                "src/api.ts",
                """
                import axios from 'axios';
                import { HttpClient } from '@angular/common/http';
                export function f() {
                  const api = axios.create({ baseURL: '/v1' });
                  return api.get('/a');
                }
                export function g() {
                  const api = axios.create({ baseURL: '/v2' });
                  return api.get('/b');
                }
                export function h(api: Cache) { return api.get('/none'); }
                export class Svc {
                  constructor(private http: HttpClient) {}
                  load() { return this.http.get('/api/field'); }
                }
                export function cached(http: Cache) { return http.get('/api/key'); }
                export class Other {
                  load() { return this.http.get('/api/key2'); }
                }
                export function typed(client: HttpClient) { return client.get('/api/param'); }
                """);
        assertEquals(
                List.of(
                        "GET /api/field src/api.ts:14 load",
                        "GET /api/param src/api.ts:20 typed",
                        "GET /v1/a src/api.ts:5 f",
                        "GET /v2/b src/api.ts:9 g"),
                rows("src/api.ts"));
    }

    @Test
    void aConfigCallTakesALowerCaseDefaultMethod() throws Exception {
        write(
                "src/hooks.ts",
                """
                export function useSend({ url, method = 'post' }: Conf) {
                  return run(() => fetch(url, { method }));
                }
                """);
        write(
                "src/page.ts",
                """
                import { useSend } from './hooks';
                export function Page() { useSend({ url: '/api/a' }); }
                """);
        assertEquals(
                List.of("POST /api/a src/page.ts:2 Page"), rows("src/hooks.ts", "src/page.ts"));
    }

    @Test
    void anOmittedOptionsArgumentTakesTheVerbOfTheParameterDefault() throws Exception {
        write(
                "src/http.ts",
                """
                export function post(url: string, opts = { method: 'POST' }) {
                  return fetch(url, opts);
                }
                export function plain(url: string, opts?: RequestInit) { return fetch(url, opts); }
                export function unread(url: string, opts = defaults) { return fetch(url, opts); }
                export function through(url: string, o?: RequestInit) { return post(url, o); }
                export function put(url: string, o = { method: 'PUT' }) { return post(url, o); }
                """);
        write(
                "src/use.ts",
                """
                import { post, plain, unread, through, put } from './http';
                export function a() { return post('/api/post'); }
                export function b() { return plain('/api/get'); }
                export function c() { return unread('/api/unread'); }
                export function d() { return through('/api/through'); }
                export function e() { return put('/api/put'); }
                export function f() { return post('/api/stated', { method: 'DELETE' }); }
                """);
        assertEquals(
                List.of(
                        "DELETE /api/stated src/use.ts:7 f",
                        "GET /api/get src/use.ts:3 b",
                        "POST /api/post src/use.ts:2 a",
                        "POST /api/through src/use.ts:5 d",
                        "PUT /api/put src/use.ts:6 e"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void aPathGluedToAPrefixIsAWrapper() throws Exception {
        write(
                "src/http.ts",
                """
                export function call(path: string, init?: RequestInit) {
                  return fetch('/api' + path, init);
                }
                export function read(path: string) { return fetch(`/api${path}`); }
                export function again(path: string) { return read(path); }
                """);
        write(
                "src/use.ts",
                """
                import { call, again } from './http';
                export function load() { return call('/orders'); }
                export function other() { return again('/users'); }
                """);
        assertEquals(
                List.of("GET /api/orders src/use.ts:2 load", "GET /api/users src/use.ts:3 other"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void aMethodNamedByAParameterIsTheCallersVerb() throws Exception {
        write(
                "src/http.ts",
                """
                export function send(method: string, url: string, body?: unknown) {
                  return fetch(url, { method, body });
                }
                export function ask(url: string, verb = 'PUT') {
                  return fetch(url, { method: verb });
                }
                export function pass(method: string, url: string) { return send(method, url); }
                """);
        write(
                "src/use.ts",
                """
                import { send, ask, pass } from './http';
                export function patch() { return send('PATCH', '/api/a'); }
                export function put() { return ask('/api/b'); }
                export function post() { return ask('/api/c', 'POST'); }
                export function drop() { return pass('DELETE', '/api/d'); }
                """);
        assertEquals(
                List.of(
                        "DELETE /api/d src/use.ts:5 drop",
                        "PATCH /api/a src/use.ts:2 patch",
                        "POST /api/c src/use.ts:4 post",
                        "PUT /api/b src/use.ts:3 put"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void aMethodThatPutsABaseBeforeItsParameterIsAWrapper() throws Exception {
        write("src/env.ts", "export const environment = { apiUrl: '/env' };\n");
        write(
                "src/client.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { environment } from './env';
                @Injectable() export class ApiClient {
                  private base = environment.apiUrl;
                  private http = inject(HttpClient);
                  get<T>(path: string) { return this.http.get<T>(`${environment.apiUrl}${path}`); }
                  put(path: string, b: Body) { return this.http.put(`/api${path}`, b); }
                  post(path: string, b: Body) { return this.http.post(this.base + path, b); }
                  patch(path: string, b: Body) { return this.http.patch(this.full(path), b); }
                  delete(path: string) { return this.http.delete(`${this.cfg.url}${path}`); }
                  private full(path: string) { return `${this.base}${path}`; }
                }
                """);
        write("src/same.ts", "export class ApiClient { get(path: string) { return path; } }\n");
        write(
                "src/svc.ts",
                """
                import { ApiClient } from './client';
                import { ApiClient as Fake } from './same';
                export class A {
                  private api = inject(ApiClient);
                  private url = '/field';
                  a() { return this.api.get<Order>('/a'); }
                  b() { return this.api.get(this.url); }
                }
                export class B {
                  constructor(private readonly api: ApiClient, private fake: Fake) {}
                  c() { return this.api.put('/c', {}); }
                  d() { return this.api.post('/d', {}); }
                  e() { return this.api.patch('/e', {}); }
                  f() { return this.api.delete('/f'); }
                  g() { return this.fake.get('/g'); }
                }
                """);
        assertEquals(
                List.of(
                        "DELETE /f src/svc.ts:14 f",
                        "GET /env/a src/svc.ts:6 a",
                        "GET /env/field src/svc.ts:7 b",
                        "PATCH /env/e src/svc.ts:13 e",
                        "POST /env/d src/svc.ts:12 d",
                        "PUT /api/c src/svc.ts:11 c"),
                rows("src/env.ts", "src/client.ts", "src/same.ts", "src/svc.ts"));
    }

    @Test
    void aFunctionBuildsTheUrlsItReturns() throws Exception {
        write(
                "src/urls.ts",
                """
                const ROOT = '/api';
                export const userUrl = (id: string) => `${ROOT}/users/${id}`;
                export const plain = id => `${ROOT}/plain/${id}`;
                export function orderUrl(id: string) {
                  const base = `${ROOT}/orders`;
                  return `${base}/${id}`;
                }
                export function either(on: boolean) { if (on) { return '/a'; } return '/b'; }
                export const endpoints = {
                  list: '/api/list',
                  user: (id: string) => `${ROOT}/user/${id}`,
                  item(id: string) { return `${ROOT}/item/${id}`; },
                  nested: { one: (id: string) => `${ROOT}/nested/${id}`, all: '/api/nested' },
                } as const;
                """);
        write("src/other.ts", "export const userUrl = (id: string) => `/api/other/${id}`;\n");
        write(
                "src/use.ts",
                """
                import axios from 'axios';
                import { userUrl, plain, orderUrl, either, endpoints } from './urls';
                import { userUrl as otherUrl } from './other';
                import * as urls from './urls';
                export function a(id: string) { return axios.delete(userUrl(id)); }
                export function b(id: string) { return axios.get(plain(id)); }
                export function c(id: string) { return fetch(orderUrl(id) + '/lines'); }
                export function d(on: boolean) { return fetch(either(on)); }
                export function e(id: string) { return axios.get(endpoints.user(id)); }
                export function f(id: string) { return axios.get(endpoints.item(id)); }
                export function g(id: string) { return axios.get(endpoints.nested.one(id)); }
                export function h() { return axios.get(endpoints.nested.all); }
                export function i(id: string) { return axios.get(otherUrl(id)); }
                export function j() { return axios.get(urls.userUrl('7')); }
                """);
        assertEquals(
                List.of(
                        "DELETE /api/users/{} src/use.ts:5 a",
                        "GET /a src/use.ts:8 d",
                        "GET /api/item/{} src/use.ts:10 f",
                        "GET /api/nested src/use.ts:12 h",
                        "GET /api/nested/{} src/use.ts:11 g",
                        "GET /api/orders/{}/lines src/use.ts:7 c",
                        "GET /api/other/{} src/use.ts:13 i",
                        "GET /api/plain/{} src/use.ts:6 b",
                        "GET /api/user/{} src/use.ts:9 e",
                        "GET /api/users/7 src/use.ts:14 j",
                        "GET /b src/use.ts:8 d"),
                rows("src/urls.ts", "src/other.ts", "src/use.ts"));
    }

    @Test
    void anObjectOfWrappersSendsWhatItsCallersPass() throws Exception {
        write(
                "src/api.ts",
                """
                import axios from 'axios';
                const http = axios.create({ baseURL: `${import.meta.env.VITE_API_URL}/api` });
                export const api = {
                  get: (url: string) => http.get(url),
                  post: async (url: string, b: unknown) => axios.post(url, b),
                  put(url: string, b: unknown) { return axios.put(`/api${url}`, b); },
                  users: { read: (tail: string) => http.get('/users' + tail) },
                  all() { return this.put('/all', {}); },
                };
                export default api;
                """);
        write(
                "src/other.ts",
                "export const api = { get: (url: string) => cache.get(url), post: 1 };\n");
        write(
                "src/use.ts",
                """
                import { api } from './api';
                import client from './api';
                import { api as other } from './other';
                export function a() { return api.get('/users'); }
                export function b() { return api.post('/api/b', {}); }
                export function c() { return client.put('/c', {}); }
                export function d() { return api.users.read('/d'); }
                export function e() { return other.get('/e'); }
                export function f(api: Cache) { return api.get('/f'); }
                """);
        assertEquals(
                List.of(
                        "GET /api/users src/use.ts:4 a",
                        "GET /api/users/d src/use.ts:7 d",
                        "POST /api/b src/use.ts:5 b",
                        "PUT /api/all src/api.ts:8 all",
                        "PUT /api/c src/use.ts:6 c"),
                rows("src/api.ts", "src/other.ts", "src/use.ts"));
    }

    @Test
    void anEnumMemberIsItsValue() throws Exception {
        write(
                "src/paths.ts",
                """
                export enum Paths { Users = '/api/users', Orders = `/api/orders`, Count = 1, Next }
                export const enum Short { A = '/api/a' }
                """);
        write(
                "src/use.ts",
                """
                import { Paths, Short } from './paths';
                enum Own { B = '/api/b' }
                export function a() { return fetch(Paths.Users); }
                export function b(id: string) { return fetch(`${Paths.Orders}/${id}`); }
                export function c() { return fetch(Short.A); }
                export function d() { return fetch(Own.B); }
                export function e() { return fetch(Paths.Next); }
                """);
        assertEquals(
                List.of(
                        "GET /api/a src/use.ts:5 c",
                        "GET /api/b src/use.ts:6 d",
                        "GET /api/orders/{} src/use.ts:4 b",
                        "GET /api/users src/use.ts:3 a"),
                rows("src/paths.ts", "src/use.ts"));
    }

    @Test
    void aBaseWithAFallbackOrAChoiceIsEachValueItCanHave() throws Exception {
        write(
                "src/base.ts",
                """
                import axios from 'axios';
                export const ROOT = import.meta.env.VITE_API ?? '/api';
                export const SIDE = isProd ? '/api' : 'http://localhost:8080/api';
                export const TWO = isProd ? '/v1' : '/v2';
                export const AWAY = process.env.API_URL || 'https://api.example.com';
                export const http = axios.create({ baseURL: process.env.API_URL || '/api' });
                export const both = axios.create({ baseURL: isProd ? '/v1' : '/v2' });
                export function send(path: string) { return fetch(`${ROOT}${path}`); }
                export function sendTwo(path: string) { return fetch(TWO + path); }
                """);
        write(
                "src/use.ts",
                """
                import { ROOT, SIDE, TWO, AWAY, http, both, send, sendTwo } from './base';
                export const a = () => fetch(`${ROOT}/a`);
                export const b = () => fetch(SIDE + '/b');
                export const c = () => fetch(`${TWO}/c`);
                export const d = () => fetch(`${AWAY}/d`);
                export const e = () => http.get('/e');
                export const f = () => both.get('/f');
                export const g = () => send('/g');
                export const h = () => sendTwo('/h');
                """);
        assertEquals(
                List.of(
                        "GET /api/a src/use.ts:2 a",
                        "GET /api/b src/use.ts:3 b",
                        "GET /api/e src/use.ts:6 e",
                        "GET /api/g src/use.ts:8 g",
                        "GET /d src/use.ts:5 d",
                        "GET /v1/c src/use.ts:4 c",
                        "GET /v1/f src/use.ts:7 f",
                        "GET /v1/h src/use.ts:9 h",
                        "GET /v2/c src/use.ts:4 c",
                        "GET /v2/f src/use.ts:7 f",
                        "GET /v2/h src/use.ts:9 h"),
                rows("src/base.ts", "src/use.ts"));
    }

    @Test
    void anAxiosInstanceCalledItselfHasItsBase() throws Exception {
        write(
                "src/http.ts",
                """
                import axios from 'axios';
                const service = axios.create({ baseURL: import.meta.env.VITE_API ?? '/api' });
                export default service;
                export const http = axios.create({ baseURL: '/v1' });
                export const own = () => http('/own');
                export function send(url: string, options?: object) { return http(url, options); }
                """);
        write(
                "src/use.ts",
                """
                import request, { http, send } from './http';
                import { http as client } from './http';
                export const a = () => request('/a');
                export const b = () => request({ url: '/b', method: 'post' });
                export const c = (id: number) => http<Item>(`/c/${id}`, { method: 'DELETE' });
                export const d = (on: boolean) => client(on ? '/d1' : '/d2');
                export const e = () => send('/e', { method: 'PUT' });
                export const f = () => request({ url: '/f' });
                export function g(http: Cache) { return http('/g'); }
                """);
        assertEquals(
                List.of(
                        "DELETE /v1/c/{} src/use.ts:5 c",
                        "GET /api/a src/use.ts:3 a",
                        "GET /api/f src/use.ts:8 f",
                        "GET /v1/d1 src/use.ts:6 d",
                        "GET /v1/d2 src/use.ts:6 d",
                        "GET /v1/own src/http.ts:5 own",
                        "POST /api/b src/use.ts:4 b",
                        "PUT /v1/e src/use.ts:7 e"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void aWrapperMayHandItsParametersOnInAConfigObject() throws Exception {
        write(
                "src/http.ts",
                """
                import axios from 'axios';
                const http = axios.create({ baseURL: process.env.API ?? '/api' });
                export async function request<T>(method: string, url: string, body?: unknown) {
                  return http.request({ method, url, data: body });
                }
                export const pairs = (verb: string, path: string) => http({ method: verb, url: path });
                export function plain(url: string) { return axios({ url }); }
                export function local(id: number) {
                  const url = `/local/${id}`;
                  return http.request({ url, method: 'patch' });
                }
                export class Client {
                  send(url: string, method = 'GET') { return http.request({ url, method }); }
                }
                """);
        write(
                "src/use.ts",
                """
                import { request, pairs, plain, Client } from './http';
                export const a = () => request('GET', '/a');
                export const b = (id: number) => request<Item>('DELETE', `/b/${id}`);
                export const c = () => pairs('put', '/c');
                export const d = () => plain('/d');
                export const e = (on: boolean) => request('POST', on ? '/e1' : '/e2');
                export class Use {
                  constructor(private client: Client) {}
                  f() { return this.client.send('/f'); }
                  g() { return this.client.send('/g', 'POST'); }
                }
                """);
        assertEquals(
                List.of(
                        "DELETE /api/b/{} src/use.ts:3 b",
                        "GET /api/a src/use.ts:2 a",
                        "GET /api/f src/use.ts:9 f",
                        "GET /d src/use.ts:5 d",
                        "PATCH /api/local/{} src/http.ts:10 local",
                        "POST /api/e1 src/use.ts:6 e",
                        "POST /api/e2 src/use.ts:6 e",
                        "POST /api/g src/use.ts:10 g",
                        "PUT /api/c src/use.ts:4 c"),
                rows("src/http.ts", "src/use.ts"));
    }
}
