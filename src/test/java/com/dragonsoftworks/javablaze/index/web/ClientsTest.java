package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** The clients a project makes once and calls elsewhere: exported instances, factories of calls. */
class ClientsTest {

    @TempDir Path root;

    private List<String> rows(String... files) throws Exception {
        return ClassMembersTest.rows(root, files);
    }

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @Test
    void aDefaultExportedInstanceSendsUnderTheNameOfItsImport() throws Exception {
        write(
                "src/api.ts",
                """
                import axios from 'axios';
                export default axios.create({ baseURL: '/api' });
                """);
        write(
                "src/named.ts",
                """
                import axios from 'axios';
                const http = axios.create({ baseURL: '/v1' });
                export default http;
                """);
        write("src/index.ts", "export { default as barrel } from './api';\n");
        write(
                "src/a.ts",
                """
                import api from './api';
                export const a = () => api.get('/things');
                export const b = () => api({ url: '/direct', method: 'post' });
                export const c = (api: Map<string, string>) => api.get('/no');
                """);
        write(
                "src/b.ts",
                """
                import client from './named';
                export const b = () => client.get<Thing>('/things');
                """);
        write(
                "src/c.ts",
                """
                import { barrel } from './index';
                export const c = () => barrel.delete('/things');
                """);
        write("src/d.ts", "import axios from './api';\nexport const d = axios.get('/axios');\n");
        write("src/e.ts", "import cache from './cache';\nexport const e = cache.get('/no');\n");
        write("src/cache.ts", "export default new Map();\n");
        assertEquals(
                List.of(
                        "DELETE /api/things src/c.ts:2 c",
                        "GET /api/axios src/d.ts:2 ",
                        "GET /api/things src/a.ts:2 a",
                        "GET /v1/things src/b.ts:2 b",
                        "POST /api/direct src/a.ts:3 b"),
                rows(
                        "src/api.ts",
                        "src/named.ts",
                        "src/index.ts",
                        "src/cache.ts",
                        "src/a.ts",
                        "src/b.ts",
                        "src/c.ts",
                        "src/d.ts",
                        "src/e.ts"));
    }

    @Test
    void aFactorySendsWhereItIsCalledWithAPath() throws Exception {
        write(
                "src/make.ts",
                """
                import axios from 'axios';
                const client = axios.create({ baseURL: '/api' });
                export function send(path: string) { return client.post(path); }
                export function createApi(path: string) {
                  const all = `${path}/all`;
                  return {
                    list: () => client.get(path),
                    one: (id: number) => client.get(`${path}/${id}`),
                    all() { return client.get(all); },
                    add: () => send(path),
                  };
                }
                export const byName = (name: string) => ({ list: () => client.get(`/${name}`) });
                export const inner = (path: string) => createApi(path);
                export const never = (path: string) => ({ list: () => client.get(path) });
                export const one = (id: number) => ({ list: () => client.get(`/items/${id}`) });
                """);
        write(
                "src/use.ts",
                """
                import { byName, createApi, inner, one } from './make';
                export const usersApi = createApi('/users');
                export const tagsApi = byName('tags');
                export function load() { return inner('/deep').list(); }
                export const unknown = byName(location.hash);
                export const single = one(3);
                """);
        assertEquals(
                List.of(
                        "GET /api/deep src/use.ts:4 load",
                        "GET /api/deep/all src/use.ts:4 load",
                        "GET /api/deep/{} src/use.ts:4 load",
                        "GET /api/items/{} src/make.ts:16 list",
                        "GET /api/tags src/use.ts:3 tagsApi.list",
                        "GET /api/users src/use.ts:2 usersApi.list",
                        "GET /api/users/all src/use.ts:2 usersApi.all",
                        "GET /api/users/{} src/use.ts:2 usersApi.one",
                        "POST /api/deep src/use.ts:4 load",
                        "POST /api/users src/use.ts:2 usersApi.add"),
                rows("src/make.ts", "src/use.ts"));
    }

    @Test
    void aClientAFunctionInjectsSends() throws Exception {
        write(
                "src/resolvers.ts",
                """
                import { inject } from '@angular/core';
                import { HttpClient } from '@angular/common/http';
                export const usersResolver = () => {
                  const http = inject(HttpClient);
                  return http.get('/api/users');
                };
                export function authGuard() {
                  const http = inject(HttpClient);
                  return http.get('/api/me');
                }
                export const other = (http: Map<string, string>) => http.get('/api/no');
                """);
        assertEquals(
                List.of(
                        "GET /api/me src/resolvers.ts:9 authGuard",
                        "GET /api/users src/resolvers.ts:5 usersResolver"),
                rows("src/resolvers.ts"));
    }

    @Test
    void shorthandPropertiesInConstantObjectsFold() throws Exception {
        write(
                "src/urls.service.ts",
                """
                import { HttpClient } from '@angular/common/http';
                const ROOT_BASE = '/api/v1';
                const SHORTHAND = { ROOT_BASE };
                export class UrlsService {
                  constructor(private http: HttpClient) {}
                  get() { return this.http.get(`${SHORTHAND.ROOT_BASE}/shorthand`); }
                }
                """);
        assertEquals(
                List.of("GET /api/v1/shorthand src/urls.service.ts:6 get"),
                rows("src/urls.service.ts"));
    }

    @Test
    void branchedAndDestructuredUrlHelpersFold() throws Exception {
        write(
                "src/urls.service.ts",
                """
                import { HttpClient } from '@angular/common/http';
                function switchBase(env: string) {
                  switch (env) {
                    case 'prod': return '/api/v1';
                    default: return '/api/v1';
                  }
                }
                function makeOptUrl({ base = '/api/v1', path }: { base?: string; path: string }) {
                  return `${base}${path}`;
                }
                function ifBase(flag: boolean) {
                  if (flag) { return '/api/v1'; }
                  return '/api/v2';
                }
                export class UrlsService {
                  constructor(private http: HttpClient) {}
                  switchFn() { return this.http.get(`${switchBase('dev')}/switch-fn`); }
                  optParam() { return this.http.get(makeOptUrl({ path: '/opt-param' })); }
                  ifFn() { return this.http.get(`${ifBase(true)}/if-fn`); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/v1/if-fn src/urls.service.ts:19 ifFn",
                        "GET /api/v1/opt-param src/urls.service.ts:18 optParam",
                        "GET /api/v1/switch-fn src/urls.service.ts:17 switchFn",
                        "GET /api/v2/if-fn src/urls.service.ts:19 ifFn"),
                rows("src/urls.service.ts"));
    }

    @Test
    void stringArrayAndUrlExpressionsFoldInRequests() throws Exception {
        write(
                "src/urls.service.ts",
                """
                import { HttpClient } from '@angular/common/http';
                const CFG = { api: { base: '/api/v1' } };
                const BASE = '/api/v1/';
                export class UrlsService {
                  constructor(private http: HttpClient) {}
                  joinArr() { return this.http.get(['', 'api', 'v1', 'join-arr'].join('/')); }
                  concatStr() { return this.http.get('/api/v1'.concat('/concat-str')); }
                  normSlash() { return this.http.get(BASE.replace(/\\/$/, '') + '/norm-slash'); }
                  bracket() { return this.http.get(`${CFG['api']['base']}/bracket`); }
                  urlPath() { return this.http.get(new URL('/api/v1/url-ctor', 'http://localhost').pathname); }
                  urlHref() { return this.http.get(new URL('/api/v1/url-href', 'http://localhost').href); }
                  urlStr() { return this.http.get(new URL('/api/v1/url-str', 'http://localhost').toString()); }
                  urlWhole() { return fetch(new URL('/api/v1/url-whole', 'http://localhost')); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/v1/bracket src/urls.service.ts:9 bracket",
                        "GET /api/v1/concat-str src/urls.service.ts:7 concatStr",
                        "GET /api/v1/join-arr src/urls.service.ts:6 joinArr",
                        "GET /api/v1/norm-slash src/urls.service.ts:8 normSlash",
                        "GET /api/v1/url-ctor src/urls.service.ts:10 urlPath",
                        "GET /api/v1/url-href src/urls.service.ts:11 urlHref",
                        "GET /api/v1/url-str src/urls.service.ts:12 urlStr",
                        "GET /api/v1/url-whole src/urls.service.ts:13 urlWhole"),
                rows("src/urls.service.ts"));
    }

    @Test
    void anInterceptorUrlWithALiteralReplacementFolds() throws Exception {
        String plain =
                """
                const BASE = '/api/v1/';
                export const prefix = (req, next) =>
                  next(req.clone({ url: BASE.replace(/\\/$/, '') + req.url }));
                """;
        assertEquals(served("/api/v1"), intercepted(plain, FUNCTIONAL));
    }

    @Test
    void aBaseUrlWrittenAsShorthandIsRead() throws Exception {
        write(
                "src/api.ts",
                """
                import axios from 'axios';
                const baseURL = '/api';
                export default axios.create({ baseURL });
                """);
        write("src/a.ts", "import api from './api';\nexport const a = () => api.get('/items');\n");
        assertEquals(List.of("GET /api/items src/a.ts:2 a"), rows("src/api.ts", "src/a.ts"));
    }

    @Test
    void aClientAFunctionIsGivenSendsNoRequestWithAGuessedBase() throws Exception {
        write(
                "src/api.ts",
                """
                import type { AxiosInstance } from 'axios';
                export function createApi(client: AxiosInstance) {
                  return { list: () => client.get('/items') };
                }
                """);
        write(
                "src/a.ts",
                """
                import axios from 'axios';
                import { createApi } from './api';
                const http = axios.create({ baseURL: '/api' });
                export const items = createApi(http);
                """);
        assertEquals(List.of(), rows("src/api.ts", "src/a.ts"));
    }

    @Test
    void aBaseUrlTheConstructorIsGivenIsWhatItIsMadeWith() throws Exception {
        write(
                "src/a.ts",
                """
                import axios from 'axios';
                export class A {
                  private http = axios.create({ baseURL: this.base });
                  constructor(private base: string) {}
                  load() { return this.http.get('/a'); }
                }
                export class B {
                  private http;
                  constructor(baseURL: string) { this.http = axios.create({ baseURL }); }
                  load() { return this.http.get('/b'); }
                }
                export class C {
                  private http = axios.create({ baseURL: this.base });
                  constructor(private base: string) {}
                  load() { return this.http.get('/c'); }
                }
                export class D {
                  private http = axios.create({ baseURL: this.base });
                  constructor(private base: string) {}
                  load() { return this.http.get('/never-made'); }
                }
                """);
        write(
                "src/use.ts",
                """
                import { A, B, C } from './a';
                export const a = new A('/api');
                export const b = new B('/v1');
                export const c = new C('/' + pick());
                """);
        assertEquals(
                List.of("GET /api/a src/a.ts:5 load", "GET /v1/b src/a.ts:10 load"),
                rows("src/a.ts", "src/use.ts"));
    }

    @Test
    void aMethodThatTakesTheVerbFirstSendsWhereItIsCalled() throws Exception {
        write(
                "src/base.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export abstract class BaseApi {
                  protected http = inject(HttpClient);
                  protected request<T>(method: string, url: string) {
                    return this.http.request<T>(method, url);
                  }
                  protected late<T>(url: string, body: unknown, method: string) {
                    return this.http.request<T>(method, url, { body });
                  }
                  protected known(url: string) {
                    const verb = 'PUT';
                    return this.http.request(verb, url);
                  }
                }
                """);
        write(
                "src/orders.ts",
                """
                import { environment } from './environment';
                import { BaseApi } from './base';
                export class OrdersApi extends BaseApi {
                  recent() { return this.request<Order>('GET', `${environment.apiUrl}/orders/recent`); }
                  remove(id: number) { return this.request<Order>('DELETE', `/api/orders/${id}`); }
                  add() { return this.late<Order>('/api/orders', {}, 'POST'); }
                  any(verb: string) { return this.request<Order>(verb, '/api/no'); }
                  put() { return this.known('/api/put'); }
                }
                """);
        write("src/environment.ts", "export const environment = { apiUrl: '/api' };\n");
        assertEquals(
                List.of(
                        "DELETE /api/orders/{} src/orders.ts:5 remove Order",
                        "GET /api/orders/recent src/orders.ts:4 recent Order",
                        "POST /api/orders src/orders.ts:6 add Order",
                        "PUT /api/put src/orders.ts:8 put null"),
                typed("src/base.ts", "src/orders.ts", "src/environment.ts"));
    }

    @Test
    void enumMembersAndDefaultParametersFoldInAHelper() throws Exception {
        write(
                "src/api.ts",
                """
                import { HttpClient } from '@angular/common/http';
                enum ApiPaths { Base = '/api', V1Items = Base + '/v1/items' }
                export class Api {
                  private http = inject(HttpClient);
                  items() { return this.http.get(ApiPaths.V1Items); }
                  v8(path = '/v8/items', base = '/api') { return this.http.get(`${base}${path}`); }
                  callV8() { return this.v8(); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/v1/items src/api.ts:5 items",
                        "GET /api/v8/items src/api.ts:7 callV8"),
                rows("src/api.ts"));
    }

    @Test
    void anHttpResourceSendsWhatItsFunctionGives() throws Exception {
        write(
                "src/page.ts",
                """
                import { httpResource } from '@angular/common/http';
                import { signal } from '@angular/core';
                export class Page {
                  id = signal(1);
                  orders = httpResource<Order[]>(() => '/api/orders');
                  one = httpResource<Order>(() => `/api/orders/${this.id()}`);
                  found = httpResource<Order[]>(() => ({ url: '/api/find', method: 'POST' }));
                  asked = httpResource<Order[]>(() => ({ url: '/api/asked', params: { q: 1 } }));
                  maybe = httpResource<Order>(() => (this.id() ? '/api/maybe' : undefined));
                  block = httpResource<Order>(() => { return '/api/block'; });
                  either = httpResource<Order>(() => this.id() ? { url: '/api/either' } : undefined);
                  text = httpResource.text(() => '/api/text');
                  other = resource(() => '/api/no');
                }
                """);
        write("src/own.ts", "function httpResource(f) {}\nhttpResource(() => '/api/no');\n");
        assertEquals(
                List.of(
                        "GET /api/asked src/page.ts:8  Order",
                        "GET /api/block src/page.ts:10  Order",
                        "GET /api/either src/page.ts:11  Order",
                        "GET /api/maybe src/page.ts:9  Order",
                        "GET /api/orders src/page.ts:5  Order",
                        "GET /api/orders/{} src/page.ts:6  Order",
                        "GET /api/text src/page.ts:12  null",
                        "POST /api/find src/page.ts:7  Order"),
                typed("src/page.ts", "src/own.ts"));
    }

    /** An app whose config registers {@code prefix}, and a service that sends below it. */
    private List<String> intercepted(String interceptor, String registered) throws Exception {
        write(
                "src/tokens.ts",
                "export const API_URL = new InjectionToken('u', { factory: () => '/api' });\n");
        write("src/prefix.ts", "import { API_URL } from './tokens';\n" + interceptor);
        write(
                "src/auth.ts",
                """
                export const auth = (req, next) =>
                  next(req.clone({ setHeaders: { Authorization: req.url } }));
                """);
        write(
                "src/config.ts",
                """
                import { auth } from './auth';
                import { prefix, Prefix } from './prefix';
                export const config = { providers: [%s] };
                """
                        .formatted(registered));
        write(
                "src/service.ts",
                """
                import axios from 'axios';
                export class Service {
                  private http = inject(HttpClient);
                  recent() { return this.http.get('/orders/recent'); }
                  far() { return this.http.get('http://localhost:8080/far'); }
                  env() { return this.http.get(`${window.base}/env`); }
                  other() { return axios.get('/axios'); }
                  get(url: string) { return this.http.get(url); }
                  mine() { return this.get('/mine'); }
                  given() { return this.get(`${window.base}/given`); }
                }
                """);
        return rows(
                "src/tokens.ts", "src/prefix.ts", "src/auth.ts", "src/config.ts", "src/service.ts");
    }

    private static List<String> served(String prefix) {
        return List.of(
                        "GET " + prefix + "/mine src/service.ts:9 mine",
                        "GET " + prefix + "/orders/recent src/service.ts:4 recent",
                        "GET /axios src/service.ts:7 other",
                        "GET /env src/service.ts:6 env",
                        "GET /far src/service.ts:5 far",
                        "GET /given src/service.ts:10 given")
                .stream()
                .sorted()
                .toList();
    }

    private static final String FUNCTIONAL = "provideHttpClient(withInterceptors([auth, prefix]))";

    @Test
    void anInterceptorPutsItsPrefixBeforeTheUrlsOfTheAngularClient() throws Exception {
        for (String plain :
                List.of(
                        """
                        export const prefix: HttpInterceptorFn = (req, next) =>
                          next(req.clone({ url: `${inject(API_URL)}${req.url}` }));
                        """,
                        """
                        export function prefix(req: HttpRequest<unknown>, next: HttpHandlerFn) {
                          const base = inject(API_URL);
                          if (req.url.startsWith('http')) { return next(req); }
                          const sent = req.clone({ url: base + req.url, withCredentials: true });
                          return next(sent).pipe(retry(1));
                        }
                        """,
                        """
                        export const prefix: HttpInterceptorFn = (req, next) => {
                          if (req.url.startsWith("http://") || req.url.startsWith("https://")) return next(req);
                          return next(req.clone({ url: "/api" + req.url }));
                        };
                        """)) {
            assertEquals(served("/api"), intercepted(plain, FUNCTIONAL), plain);
        }
        assertEquals(
                served("/api"),
                intercepted(
                        """
                        export const prefix = (req, next) => next(req.clone({ url: '/api' + req.url }));
                        export const Prefix = [prefix];
                        """,
                        "provideHttpClient(withInterceptors(Prefix))"));
        assertEquals(
                served("/v1"),
                intercepted(
                        """
                        export class Prefix implements HttpInterceptor {
                          private base = '/v1';
                          intercept(req: HttpRequest<unknown>, next: HttpHandler) {
                            return next.handle(req.clone({ url: this.base + req.url }));
                          }
                        }
                        """,
                        "{ provide: HTTP_INTERCEPTORS, useClass: Prefix, multi: true }"));
    }

    @Test
    void anInterceptorThatMayNotRewriteOrCannotBeReadChangesNothing() throws Exception {
        String sent = "next(req.clone({ url: `/api${req.url}` }))";
        for (String other :
                List.of(
                        "export const prefix = (req, next) => req.context.get(RAW) ? next(req) : "
                                + sent,
                        "export const prefix = (req, next) => {\n  if (req.method === 'GET') {"
                                + " return next(req); }\n  return "
                                + sent
                                + ";\n};",
                        "export const prefix = (req, next) =>"
                                + " next(req.clone({ url: `${window.x}${req.url}` }));",
                        "export const prefix = (req, next) =>"
                                + " next(req.clone({ url: `https://far.example${req.url}` }));",
                        "export const prefix = (req, next) =>"
                                + " next(req.clone({ url: `/api${req.url}/x` }));",
                        "export const prefix = (req, next) => { const a = req.clone({ url: '/api'"
                                + " + req.url }); return next(req); };")) {
            assertEquals(served(""), intercepted(other + "\n", FUNCTIONAL), other);
        }
        String plain = "export const prefix = (req, next) => " + sent + ";\n";
        assertEquals(served(""), intercepted(plain, "provideHttpClient()"));
        assertEquals(
                served(""),
                intercepted(plain, "provideHttpClient(withInterceptors([prefix, ...more]))"));
    }

    @Test
    void anInterceptorFollowsClonesDestructuringBranchesAndHelpers() throws Exception {
        for (String plain :
                List.of(
                        """
                        export const prefix = (req, next) => {
                          const r = req.clone({ setHeaders: { 'X-Test': '1' } });
                          return next(r.clone({ url: '/api' + r.url }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          const { url } = req;
                          return next(req.clone({ url: '/api' + url }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          const { url: path } = req;
                          return next(req.clone({ url: '/api' + path }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          if (req.url.startsWith('http')) {
                            return next(req);
                          } else {
                            return next(req.clone({ url: '/api' + req.url }));
                          }
                        };
                        """,
                        """
                        export const prefix = (req, next) =>
                          next(req.clone({ url: req.url.startsWith('/') ? '/api' + req.url : '/api/' + req.url }));
                        """,
                        """
                        function buildUrl(url: string) { return '/api' + url; }
                        export const prefix = (req, next) =>
                          next(req.clone({ url: buildUrl(req.url) }));
                        """)) {
            assertEquals(served("/api"), intercepted(plain, FUNCTIONAL), plain);
        }
        assertEquals(
                served("/v2"),
                intercepted(
                        """
                        export class Prefix implements HttpInterceptor {
                          private base = '/v2';
                          private buildUrl(url: string) { return this.base + url; }
                          intercept(req: HttpRequest<unknown>, next: HttpHandler) {
                            return next.handle(req.clone({ url: this.buildUrl(req.url) }));
                          }
                        }
                        """,
                        "{ provide: HTTP_INTERCEPTORS, useClass: Prefix, multi: true }"));
    }

    @Test
    void anInterceptorFollowsTheNamesItGivesTheUrl() throws Exception {
        for (String plain :
                List.of(
                        """
                        export const prefix = (req, next) => {
                          const url = req.url, path = url;
                          return next(req.clone({ url: '/api' + path }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          const { url: path = '', method } = req;
                          return next(req.clone({ url: '/api' + path }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          const { url = '', ...rest } = req;
                          return next(req.clone({ url: '/api' + url }));
                        };
                        """)) {
            assertEquals(served("/api"), intercepted(plain, FUNCTIONAL), plain);
        }
    }

    @Test
    void anInterceptorThatSendsDifferentUrlsOnBranchesPutsBothPrefixes() throws Exception {
        String plain =
                """
                export const prefix = (req, next) =>
                  next(req.clone({ url: req.url.startsWith('/x') ? '/api' + req.url : '/v1' + req.url }));
                """;
        List<String> expected =
                Stream.concat(served("/api").stream(), served("/v1").stream())
                        .distinct()
                        .sorted()
                        .toList();
        assertEquals(expected, intercepted(plain, FUNCTIONAL));
    }

    @Test
    void anInterceptorActsInTheAppThatRegistersIt() throws Exception {
        String service =
                """
                export class S {
                  constructor(private http: HttpClient) {}
                  a() { return this.http.get('/a'); }
                }
                """;
        write("one/src/main.ts", "bootstrapApplication(App, config);\n");
        write("two/src/main.ts", "bootstrapApplication(App);\n");
        write(
                "one/src/app/config.ts",
                """
                const prefix = (req, next) => next(req.clone({ url: '/api' + req.url }));
                export const config = { providers: [provideHttpClient(withInterceptors([prefix]))] };
                """);
        write("one/src/app/s.ts", service);
        write("two/src/app/s.ts", service);
        write("lib/s.ts", service);
        assertEquals(
                List.of(
                        "GET /a lib/s.ts:3 a",
                        "GET /a two/src/app/s.ts:3 a",
                        "GET /api/a one/src/app/s.ts:3 a"),
                rows(
                        "one/src/main.ts",
                        "two/src/main.ts",
                        "one/src/app/config.ts",
                        "one/src/app/s.ts",
                        "two/src/app/s.ts",
                        "lib/s.ts"));
    }

    private List<String> typed(String... files) {
        return WebIndex.build(Syntax.standard(), root, List.of(files)).requests().stream()
                .map(r ->
                        "%s %s %s:%d %s %s"
                                .formatted(
                                        r.verb(),
                                        r.url(),
                                        r.file(),
                                        r.line(),
                                        r.function(),
                                        r.type()))
                .sorted()
                .toList();
    }
}
