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
                        .toList());
    }

    @Test
    void axiosVerbsConfigObjectAndInstanceBase() throws Exception {
        write(
                "a.ts",
                "import axios from 'axios';\n"
                        + "const api = axios.create({ baseURL: 'http://localhost:4200/v1' });\n"
                        + "export function a() { axios.post('/x', {}); }\n"
                        + "export function b(id: string) { return axios({ url: `/y/${id}`, method: 'put' }); }\n"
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
                "import axios from 'axios';\nexport const http = axios.create({ baseURL: '/api' });\n");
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
                        + "export function del(path: string) { return apiFetch(path, { method: 'DELETE' }); }\n"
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
    void aWrapperThatBuildsItsOptionsByCallKeepsTheVerbItStates() throws Exception {
        write(
                "h/http.ts",
                "function request(path: string, init?: RequestInit) { return fetch(path, init); }\n"
                        + "function jsonRequest(method: string, data: unknown) { return { method, body: data }; }\n"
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
                "{ \"compilerOptions\": { \"baseUrl\": \".\", \"paths\": { \"@/*\": [\"src/*\"] } } }");
        write("src/core/get.ts", "export function get(path: string) { return fetch(path); }\n");
        write(
                "src/feature.ts",
                "import { get } from '@/core/get';\nexport const f = () => get('/api/f');\n");
        assertEquals(
                List.of("GET /api/f src/feature.ts:2 f"),
                rows("src/core/get.ts", "src/feature.ts"));
    }

    @Test
    void generatedAxiosClientMethodsAreRows() throws Exception {
        write(
                "api/post-api.ts",
                """
                import type { RawAxiosRequestConfig } from 'axios';
                export const PostApiAxiosParamCreator = function () {
                    return {
                        createPost: async (post?: object, options: RawAxiosRequestConfig = {}) => {
                            const localVarPath = `/apis/content/v1/posts`;
                            const localVarRequestOptions = { method: 'POST', ...options };
                            return { url: localVarPath, options: localVarRequestOptions };
                        },
                        getPost: async (name: string, options: RawAxiosRequestConfig = {}) => {
                            const localVarPath = `/apis/content/v1/posts/{name}`
                                .replace(`{${"name"}}`, encodeURIComponent(String(name)));
                            const localVarRequestOptions = { method: 'GET', ...options };
                            return { url: localVarPath, options: localVarRequestOptions };
                        },
                    };
                };
                """);
        assertEquals(
                List.of(
                        "POST /apis/content/v1/posts api/post-api.ts:5 createPost",
                        "GET /apis/content/v1/posts/{name} api/post-api.ts:10 getPost"),
                rows("api/post-api.ts"));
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
                .filter(
                        r -> {
                            int line = Integer.parseInt(r.split(" ")[2].split(":")[1]);
                            return from <= line && line <= to;
                        })
                .toList();
    }

    @Test
    void aLocalUrlThatOnlyGainsAQueryIsRead() throws Exception {
        assertEquals(
                List.of(
                        "GET /api/things/{} src/app/local.service.ts:11 find",
                        "DELETE /api/fixed/{} src/app/local.service.ts:47 fixed"),
                angularWrap("local.service", 0, 99));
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
}
