package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.model.web.Request;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Requests read from literal calls: fetch, axios, instances and the angular client. */
class RequestsTest {

    @TempDir Path root;

    private List<String> rows(String... files) throws Exception {
        return WebIndex.build(Syntax.standard(), root, List.of(files)).requests().stream()
                .map(RequestsTest::text)
                .toList();
    }

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Path fixtures() throws Exception {
        return Path.of(RequestsTest.class.getResource("/fixtures").toURI());
    }

    @Test
    void reactShopRows() throws Exception {
        Path react = fixtures().resolve("react-shop");
        assertEquals(
                List.of(
                        "GET /api/orders/{} src/App.tsx:7 load",
                        "GET /api/orders/{} src/api.ts:6 getOrder",
                        "POST /api/ping src/legacy.js:2 ping"),
                WebIndex.build(
                                Syntax.standard(),
                                react,
                                List.of("src/App.tsx", "src/api.ts", "src/legacy.js"))
                        .requests()
                        .stream()
                        .map(RequestsTest::text)
                        .toList());
    }

    private static String text(Request r) {
        return r.verb() + " " + r.url() + " " + r.file() + ":" + r.line() + " " + r.function();
    }

    @Test
    void angularClientByItsStatedType() throws Exception {
        Path angular = fixtures().resolve("angular-shop");
        assertEquals(
                List.of("GET /api/orders src/app/orders.service.ts:9 load"),
                WebIndex.build(Syntax.standard(), angular, List.of("src/app/orders.service.ts"))
                        .requests()
                        .stream()
                        .map(RequestsTest::text)
                        .toList());
    }

    @Test
    void aPrivateFieldWithAnInjectedOrStatedTypeSends() throws Exception {
        write(
                "src/api.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export class ApiService {
                  constructor(private http: HttpClient) {}
                  get(path: string) { return this.http.get(path); }
                }
                """);
        write(
                "src/use.ts",
                """
                import { inject } from '@angular/core';
                import { ApiService } from './api';
                export class Injected {
                  readonly #api = inject(ApiService);
                  load() { return this.#api.get('/api/injected'); }
                }
                export class Stated {
                  private readonly #api: ApiService = new ApiService();
                  load() { return this.#api.get('/api/stated'); }
                }
                """);
        assertEquals(
                List.of("GET /api/injected src/use.ts:5 load", "GET /api/stated src/use.ts:9 load"),
                rows("src/api.ts", "src/use.ts"));
    }

    @Test
    void aLocalServiceFromInjectOrAnInjectorSends() throws Exception {
        write(
                "src/api.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export class ApiService {
                  constructor(private http: HttpClient) {}
                  get(path: string) { return this.http.get(path); }
                }
                """);
        write(
                "src/use.ts",
                """
                import { Injector, inject } from '@angular/core';
                import { ApiService } from './api';
                export function load() {
                  const api = inject(ApiService);
                  return api.get('/api/local');
                }
                export function fromInjector(injector: Injector) {
                  const api = injector.get(ApiService);
                  return api.get('/api/injector');
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/local src/use.ts:5 load",
                        "GET /api/injector src/use.ts:9 fromInjector"),
                rows("src/api.ts", "src/use.ts"));
    }

    @Test
    void axiosVerbsConfigObjectAndInstanceBase() throws Exception {
        write(
                "a.ts",
                "import axios from 'axios';\n"
                        + "const api = axios.create({ baseURL: 'http://localhost:4200/v1' });\n"
                        + "export function a() { axios.post('/x', {}); }\n"
                        + "export function b(id: string) { return axios({ url: `/y/${id}`, method:"
                        + " 'put' }); }\n"
                        + "export const c = () => api.delete('/z');\n"
                        + "export const d = () => axios.request({ url: '/r' });\n");
        assertEquals(
                List.of(
                        "POST /x a.ts:3 a",
                        "PUT /y/{} a.ts:4 b",
                        "DELETE /v1/z a.ts:5 c",
                        "GET /r a.ts:6 d"),
                rows("a.ts"));
    }

    @Test
    void anUnreadablePartGivesNoRow() throws Exception {
        write(
                "b.ts",
                "export function f(u: string, o: object) {\n"
                        + "  fetch(u);\n"
                        + "  fetch('/m', { ...o });\n"
                        + "  fetch('https://example.org/x');\n"
                        + "  map.get('/not-http');\n"
                        + "  fetch('/ok', { method: 'PATCH' });\n"
                        + "}\n");
        assertEquals(List.of("PATCH /ok b.ts:6 f"), rows("b.ts"));
    }

    @Test
    void anImportedInstanceAndAnUnknownBaseAreFollowed() throws Exception {
        write(
                "lib/http.ts",
                "import axios from 'axios';\n"
                        + "export const http = axios.create({ baseURL: '/api' });\n");
        write("lib/cfg.ts", "export const HOST = window.location.origin;\n");
        write(
                "c.ts",
                "import { http } from './lib/http';\nimport { HOST } from './lib/cfg';\n"
                        + "export function g() { return http.get('/items'); }\n"
                        + "export function h() { return fetch(`${HOST}/hosted`); }\n");
        assertEquals(
                List.of("GET /api/items c.ts:3 g", "GET /hosted c.ts:4 h"),
                rows("lib/http.ts", "lib/cfg.ts", "c.ts"));
        assertTrue(Stream.of("lib/http.ts").allMatch(f -> Files.exists(root.resolve(f))));
    }

    @Test
    void aFileWithNoClientWordIsNotRead() throws Exception {
        write("d.ts", "export function f(m: Map<string, string>) { return m.get('/api/x'); }\n");
        assertEquals(List.of(), rows("d.ts"));
    }

    @Test
    void wrapperChainsFoldTheirCallSites() throws Exception {
        write(
                "w/http.ts",
                "export async function apiFetch(input: string, init: RequestInit = {}) {\n"
                        + "  return fetchWithTimeout(input, init);\n"
                        + "}\n"
                        + "function fetchWithTimeout(input: string, init: RequestInit) {\n"
                        + "  return fetchHeaders(input, { ...init, signal: null });\n"
                        + "}\n"
                        + "function fetchHeaders(input: string, init: RequestInit) {\n"
                        + "  const prepared = { ...init };\n"
                        + "  return fetch(input, prepared);\n"
                        + "}\n");
        write(
                "w/api.ts",
                "import { apiFetch } from './http';\n"
                    + "const paths = { one: (id: string) => `/api/one/${id}`, all: '/api/all' };\n"
                    + "export function del(path: string) { return apiFetch(path, { method: 'DELETE'"
                    + " }); }\n"
                    + "export const list = () => apiFetch('/api/items');\n"
                    + "export const save = () => apiFetch('/api/items', { method: 'POST' });\n"
                    + "export const rm = () => del('/api/items/1');\n"
                    + "export const one = (id: string) => apiFetch(paths.one(id));\n"
                    + "export const all = () => apiFetch(paths.all);\n"
                    + "export const dyn = (p: string) => apiFetch(p);\n");
        assertEquals(
                List.of(
                        "GET /api/items w/api.ts:4 list",
                        "POST /api/items w/api.ts:5 save",
                        "DELETE /api/items/1 w/api.ts:6 rm",
                        "GET /api/one/{} w/api.ts:7 one",
                        "GET /api/all w/api.ts:8 all"),
                rows("w/http.ts", "w/api.ts"));
    }

    @Test
    void destructuredFrozenAndIndexedConstantsFold() throws Exception {
        write(
                "src/service.ts",
                """
                const CFG = { api: { prefix: '/api' } }, { api: { prefix: DESTR_PREFIX } } = CFG, FROZEN = Object.freeze({ prefix: '/api' }), PATHS = ['/api/v2/items'] as const;
                export function destr() { return fetch(`${DESTR_PREFIX}/destr`); }
                export function frozen() { return fetch(`${FROZEN.prefix}/frozen`); }
                export function v2() { return fetch(PATHS[0]); }
                """);
        assertEquals(
                List.of(
                        "GET /api/destr src/service.ts:2 destr",
                        "GET /api/frozen src/service.ts:3 frozen",
                        "GET /api/v2/items src/service.ts:4 v2"),
                rows("src/service.ts"));
    }

    @Test
    void aStringConstantFoldsInAWrapperCallAndATemplate() throws Exception {
        write(
                "c/http.ts",
                "export function apiFetch(input: string, init: RequestInit = {}) {\n"
                        + "  return fetch(input, init);\n"
                        + "}\n");
        write("c/base.ts", "export const IMPORTED = '/api/imp';\n");
        write(
                "c/page.ts",
                "import { apiFetch } from './http';\n"
                        + "import { IMPORTED } from './base';\n"
                        + "const BASE_URL = '/api/things';\n"
                        + "export const a = () => apiFetch(BASE_URL);\n"
                        + "export const b = () => apiFetch(`${BASE_URL}/x`);\n"
                        + "export const c = () => apiFetch(BASE_URL + '/y');\n"
                        + "export const d = () => apiFetch(IMPORTED);\n"
                        + "export function e() {\n"
                        + "  const LOCAL = '/api/local';\n"
                        + "  return apiFetch(`${LOCAL}/z`);\n"
                        + "}\n");
        assertEquals(
                List.of(
                        "GET /api/things c/page.ts:4 a",
                        "GET /api/things/x c/page.ts:5 b",
                        "GET /api/things/y c/page.ts:6 c",
                        "GET /api/imp c/page.ts:7 d",
                        "GET /api/local/z c/page.ts:10 e"),
                rows("c/http.ts", "c/base.ts", "c/page.ts"));
    }

    @Test
    void aWrapperThatBuildsItsOptionsByCallKeepsTheVerbItStates() throws Exception {
        write(
                "h/http.ts",
                "function request(path: string, init?: RequestInit) { return fetch(path, init); }\n"
                    + "function jsonRequest(method: string, data: unknown) { return { method, body:"
                    + " data }; }\n"
                    + "export function post(path: string, data: unknown) {\n"
                    + "  return request(path, jsonRequest('POST', data));\n"
                    + "}\n"
                    + "export function pass(path: string, init: RequestInit) {\n"
                    + "  return request(path, defaults(path, init));\n"
                    + "}\n"
                    + "export function odd(path: string, data: unknown) {\n"
                    + "  return request(path, build(data));\n"
                    + "}\n");
        write(
                "h/api.ts",
                "import { post, odd, pass } from './http';\n"
                        + "export const stop = (id: string) => post(`/api/runs/${id}/stop`, {});\n"
                        + "export const other = () => odd('/api/other', {});\n"
                        + "export const put = () => pass('/api/put', { method: 'PUT' });\n");
        assertEquals(
                List.of("POST /api/runs/{}/stop h/api.ts:2 stop", "PUT /api/put h/api.ts:4 put"),
                rows("h/http.ts", "h/api.ts"));
    }

    @Test
    void typedJavascriptWrappersWithAnImportedBase() throws Exception {
        write("l/config.js", "export const backend = env('BACKEND') || ''\n");
        write(
                "l/helpers.js",
                "export async function postJson<T, U>(url: string, params: T): Promise<U> {\n"
                        + "  return fetch(url, { method: 'POST', body: JSON.stringify(params) })\n"
                        + "}\n"
                        + "export async function getJson<T>(url: string): Promise<T> {\n"
                        + "  return fetch(url)\n"
                        + "}\n");
        write(
                "l/api.js",
                "import { backend } from './config'\n"
                        + "import { postJson, getJson } from './helpers'\n"
                        + "function urlFor(endpoint: string): string {\n"
                        + "  return `${backend}${endpoint}`\n"
                        + "}\n"
                        + "export function login(email: string) {\n"
                        + "  const url = urlFor('/auth')\n"
                        + "  return postJson(url, { email })\n"
                        + "}\n"
                        + "export function me() { return getJson(urlFor('/me')) }\n");
        assertEquals(
                List.of("POST /auth l/api.js:8 login", "GET /me l/api.js:10 me"),
                rows("l/config.js", "l/helpers.js", "l/api.js"));
    }

    @Test
    void anInstanceBaseJoinsAWrapperPath() throws Exception {
        write(
                "i/http.ts",
                "import axios from 'axios';\n"
                        + "const api = axios.create({ baseURL: '/v2' });\n"
                        + "export function get(path: string) { return api.get(path); }\n");
        write(
                "i/use.ts",
                "import { get } from './http';\n"
                        + "export const users = () => get('/users');\n"
                        + "export const user = (id: string) => get(`/users/${id}`);\n"
                        + "export const any = (p: string) => get(p);\n");
        assertEquals(
                List.of("GET /v2/users i/use.ts:2 users", "GET /v2/users/{} i/use.ts:3 user"),
                rows("i/http.ts", "i/use.ts"));
    }

    @Test
    void anAliasInAReferencedProjectConfigIsFollowed() throws Exception {
        write(
                "tsconfig.json",
                "{ \"files\": [], \"references\": [{ \"path\": \"./tsconfig.app.json\" }] }");
        write(
                "tsconfig.app.json",
                "{ \"compilerOptions\": { \"baseUrl\": \".\", \"paths\": { \"@/*\": [\"src/*\"] } }"
                        + " }");
        write("src/core/get.ts", "export function get(path: string) { return fetch(path); }\n");
        write(
                "src/feature.ts",
                "import { get } from '@/core/get';\nexport const f = () => get('/api/f');\n");
        assertEquals(
                List.of("GET /api/f src/feature.ts:2 f"),
                rows("src/core/get.ts", "src/feature.ts"));
    }

    private void generatedAxiosApis() throws Exception {
        write(
                "api/order-api.ts",
                """
                import type { RawAxiosRequestConfig } from 'axios';
                export const OrderApiAxiosParamCreator = function () {
                    return {
                        createOrder: async (order?: object, options: RawAxiosRequestConfig = {}) => {
                            const localVarPath = `/apis/shop/v1/orders`;
                            const localVarRequestOptions = { method: 'POST', ...options };
                            return { url: localVarPath, options: localVarRequestOptions };
                        },
                        getOrder: async (name: string, options: RawAxiosRequestConfig = {}) => {
                            const localVarPath = `/apis/shop/v1/orders/{name}`
                                .replace(`{${"name"}}`, encodeURIComponent(String(name)));
                            const localVarRequestOptions = { method: 'GET', ...options };
                            return { url: localVarPath, options: localVarRequestOptions };
                        },
                    };
                };
                export const OrderApiFp = function () {
                    return {
                        async getOrder(name: string) { return 1; },
                    };
                };
                export class OrderApi extends BaseAPI {
                    public createOrder(r: object) { return OrderApiFp().createOrder(r); }
                    public getOrder(r: object) { return OrderApiFp().getOrder(r); }
                }
                """);
        write(
                "api/customer-api.ts",
                """
                import type { RawAxiosRequestConfig } from 'axios';
                export const CustomerApiAxiosParamCreator = function () {
                    return {
                        listCustomers: async (options: object = {}) => {
                            const localVarPath = `/apis/shop/v1/customers`;
                            const localVarRequestOptions = { method: 'GET', ...options };
                            return { url: localVarPath, options: localVarRequestOptions };
                        },
                    };
                };
                export class CustomerApi extends BaseAPI {
                    public listCustomers() { return 1; }
                }
                """);
        write("api/index.ts", "export * from './order-api';\nexport * from './customer-api';\n");
    }

    private void generatedAxiosClient() throws Exception {
        generatedAxiosApis();
        write(
                "entry/client.ts",
                """
                import { OrderApi, CustomerApi } from '../api';
                function createClient(axiosInstance: object) {
                    const baseURL = '';
                    return {
                        order: new OrderApi(undefined, baseURL, axiosInstance),
                        people: { customer: new CustomerApi(undefined, baseURL, axiosInstance) },
                    };
                }
                const defaultClient = /*#__PURE__*/ createClient({});
                export { defaultClient as shopClient };
                """);
        write(
                "src/use-orders.ts",
                """
                import { shopClient } from '../entry/client';
                export function load() {
                    return shopClient.order.getOrder({ name: 'a' });
                }
                export const add = () => shopClient.order.createOrder({});
                export const all = () => shopClient.people.customer.listCustomers();
                export const wrong = () => shopClient.people.nothing.listCustomers();
                """);
    }

    @Test
    void aGeneratedAxiosDefinitionSendsNothingAndItsCallsOnAClientTreeDo() throws Exception {
        generatedAxiosClient();
        assertEquals(
                List.of(
                        "GET /apis/shop/v1/orders/{name} src/use-orders.ts:3 load",
                        "POST /apis/shop/v1/orders src/use-orders.ts:5 add",
                        "GET /apis/shop/v1/customers src/use-orders.ts:6 all"),
                rows(
                        "api/order-api.ts",
                        "api/customer-api.ts",
                        "api/index.ts",
                        "entry/client.ts",
                        "src/use-orders.ts"));
    }

    @Test
    void aCallersMethodOverridesTheWrappersDestructuredDefault() throws Exception {
        write(
                "src/lib/fetcher.ts",
                """
                export async function fetcher(
                    url: string,
                    options?: { method?: string; headers?: object },
                ) {
                    const { method = "GET", headers = {} } = options ?? {};
                    return fetch(url, { method, headers });
                }
                """);
        write(
                "src/orders.ts",
                """
                import { fetcher } from './lib/fetcher';
                export const list = () => fetcher('/api/orders');
                export const drop = (id: string) => fetcher(`/api/orders/${id}`, { method: 'DELETE' });
                export const add = () => fetcher('/api/orders', { method: 'POST' });
                export const unknown = (m: string) => fetcher('/api/orders', { method: m });
                """);
        assertEquals(
                List.of(
                        "GET /api/orders src/orders.ts:2 list",
                        "DELETE /api/orders/{} src/orders.ts:3 drop",
                        "POST /api/orders src/orders.ts:4 add"),
                rows("src/lib/fetcher.ts", "src/orders.ts"));
    }

    private List<String> angularWrap() throws Exception {
        Path app = fixtures().resolve("angular-wrap");
        return WebIndex.build(
                        Syntax.standard(),
                        app,
                        List.of(
                                "src/environments/environment.ts",
                                "src/app/api.service.ts",
                                "src/app/orders.service.ts",
                                "src/app/local.service.ts"))
                .requests()
                .stream()
                .map(RequestsTest::text)
                .toList();
    }

    private List<String> angularWrap(String file, int from, int to) throws Exception {
        return angularWrap().stream()
                .filter(r -> r.contains(file))
                .filter(r -> {
                    int line = Integer.parseInt(r.split(" ")[2].split(":")[1]);
                    return from <= line && line <= to;
                })
                .toList();
    }

    @Test
    void aLocalUrlIsEachPathItMayHold() throws Exception {
        assertEquals(
                "[GET /api/things/{}, GET /api/things/{}/q, GET /api/a, GET /api/b, GET /api/c,"
                        + " GET /api/c/more, GET /x, DELETE /api/fixed/{}]",
                angularWrap("local.service", 0, 99)
                        .toString()
                        .replaceAll(" src/[^,]*(?=[,\\]])", ""));
    }

    @Test
    void aMethodOnAnInjectedTypeIsAWrapper() throws Exception {
        assertEquals(
                List.of(
                        "GET /api/orders src/app/orders.service.ts:9 load",
                        "POST /api/orders src/app/orders.service.ts:13 save",
                        "GET /api/orders/{} src/app/orders.service.ts:17 one",
                        "GET /api/again src/app/orders.service.ts:21 viaThis",
                        "GET /api/ping src/app/orders.service.ts:34 ping"),
                angularWrap("orders.service", 0, 99));
    }

    @Test
    void aBaseFromAConstantObjectOrAFieldIsFolded() throws Exception {
        assertEquals(
                List.of(
                        "GET /api/things src/app/api.service.ts:23 list",
                        "GET /hub/items src/app/api.service.ts:27 hubbed",
                        "GET /v2/items/{} src/app/api.service.ts:31 prefixed"),
                angularWrap("api.service", 22, 34));
    }

    @Test
    void theRequestMethodFormsAreRead() throws Exception {
        assertEquals(
                List.of(
                        "GET /api/raw src/app/api.service.ts:39 raw",
                        "DELETE /api/raw/{} src/app/api.service.ts:40 raw"),
                angularWrap("api.service", 36, 99));
    }

    @Test
    void aGeneratedAngularClientMethodIsTheWrapperAndItsCallersSend() throws Exception {
        write(
                "src/gen/PagesService.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { Observable } from 'rxjs';
                export class PagesService {
                  constructor(protected httpClient: HttpClient) {}
                  public site(observe?: 'body'): Observable<object>;
                  public site(observe: any = 'body'): Observable<any> {
                    let localVarPath = `/api/pages/write/site`;
                    const { basePath, withCredentials } = this.configuration;
                    return this.httpClient.request<object>('get', `${basePath}${localVarPath}`, { observe: observe });
                  }
                  public updateSite(body: object, observe?: 'body'): Observable<object>;
                  public updateSite(body: object, observe: any = 'body'): Observable<any> {
                    let localVarPath = `/api/pages/write/site`;
                    const { basePath, withCredentials } = this.configuration;
                    return this.httpClient.request<object>('put', `${basePath}${localVarPath}`, { observe: observe, body: body });
                  }
                  public publish(id: string, body: object, observe?: 'body'): Observable<object>;
                  public publish(id: string, body: object, observe: any = 'body'): Observable<any> {
                    let localVarPath = `/api/pages/write/pages/${this.configuration.encodeParam({name: "id", value: id, in: "path", style: "simple", explode: false, dataType: "string", dataFormat: "uuid"})}/publish`;
                    const { basePath, withCredentials } = this.configuration;
                    return this.httpClient.request<object>('post', `${basePath}${localVarPath}`, { observe: observe, body: body });
                  }
                }
                """);
        write(
                "src/features/pages.facade.ts",
                """
                import { inject } from '@angular/core';
                import { PagesService } from '../gen/PagesService';
                export class PagesFacade {
                  private readonly api = inject(PagesService);
                  site() {
                    return this.api.site();
                  }
                  save(body: object) {
                    return this.api.updateSite(body);
                  }
                  publish(id: string, body: object) {
                    return this.api.publish(id, body);
                  }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/pages/write/site src/features/pages.facade.ts:6 site",
                        "PUT /api/pages/write/site src/features/pages.facade.ts:9 save",
                        "POST /api/pages/write/pages/{}/publish src/features/pages.facade.ts:12"
                                + " publish"),
                rows("src/gen/PagesService.ts", "src/features/pages.facade.ts"));
    }

    private void generatedClient() throws Exception {
        write(
                "src/gen/runtime.ts",
                "export class BaseAPI {\n"
                        + "  protected async request(context: any): Promise<any> { return 1; }\n"
                        + "}\n");
        write(
                "src/gen/AclsApi.ts",
                "import { BaseAPI } from './runtime';\n"
                        + "export class AclsApi extends BaseAPI {\n"
                        + "  async listAclsRaw(p: any): Promise<any> {\n"
                        + "    const r = await this.request({\n"
                        + "      path:"
                        + " `/api/clusters/{clusterName}/acls`.replace(`{${\"clusterName\"}}`,"
                        + " encodeURIComponent(String(p.clusterName))),\n"
                        + "      method: 'GET',\n"
                        + "    });\n"
                        + "    return r;\n"
                        + "  }\n"
                        + "  async listAcls(p: any): Promise<any> {\n"
                        + "    const r = await this.listAclsRaw(p);\n"
                        + "    return r;\n"
                        + "  }\n"
                        + "  async dropRaw(p: any): Promise<any> {\n"
                        + "    return this.request({ path: '/api/acls/drop', method: 'DELETE' });\n"
                        + "  }\n"
                        + "}\n");
        write("src/gen/index.ts", "export * from './AclsApi';\n");
        write(
                "src/lib/api.ts",
                "import { AclsApi } from '../gen';\n"
                        + "export const aclApiClient = new AclsApi();\n");
        write(
                "src/hooks/acl.ts",
                "import { aclApiClient as api } from '../lib/api';\n"
                        + "export const useAcls = () => api.listAcls({ clusterName: 'a' });\n"
                        + "export const drop = () => api.dropRaw({});\n"
                        + "export const other = () => nothing.listAcls({});\n");
    }

    @Test
    void aRequestByObjectIsSentByTheCallsOfItsMethodsThroughAnInstance() throws Exception {
        generatedClient();
        assertEquals(
                List.of(
                        "GET /api/clusters/{clusterName}/acls src/hooks/acl.ts:2 useAcls",
                        "DELETE /api/acls/drop src/hooks/acl.ts:3 drop"),
                rows(
                        "src/gen/runtime.ts",
                        "src/gen/AclsApi.ts",
                        "src/gen/index.ts",
                        "src/lib/api.ts",
                        "src/hooks/acl.ts"));
    }

    @Test
    void anInstanceOfAnUnknownClassGivesNoRow() throws Exception {
        generatedClient();
        write(
                "src/lib/api.ts",
                "import { AclsApi } from '../gen';\n"
                        + "export const aclApiClient = makeClient(AclsApi);\n");
        assertEquals(
                List.of(),
                rows(
                        "src/gen/runtime.ts",
                        "src/gen/AclsApi.ts",
                        "src/gen/index.ts",
                        "src/lib/api.ts",
                        "src/hooks/acl.ts"));
    }

    @Test
    void methodsThatCallEachOtherInACycleTerminate() throws Exception {
        write(
                "src/gen/C.ts",
                "export class C {\n"
                    + "  async a(): Promise<any> { return this.request({ path: '/x', method: 'GET'"
                    + " }); }\n"
                    + "  async b(): Promise<any> { return this.c(); }\n"
                    + "  async c(): Promise<any> { return this.b(); }\n"
                    + "  async d(): Promise<any> { await this.a(); return this.b(); }\n"
                    + "}\n");
        assertEquals(List.of(), rows("src/gen/C.ts"));
    }
}
