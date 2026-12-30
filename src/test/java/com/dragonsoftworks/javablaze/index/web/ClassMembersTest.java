package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The value of a class member in a request's URL, for the class that sends it. */
class ClassMembersTest {

    @TempDir Path root;

    private List<String> rows(String... files) throws Exception {
        return rows(root, files);
    }

    static List<String> rows(Path root, String... files) throws Exception {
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
    void aFieldAssignedOnceInTheConstructorHoldsThatValue() throws Exception {
        write("src/paths.ts", "export const TASKS = '/api/tasks';\n");
        write(
                "src/svc.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { TASKS } from './paths';
                export class A {
                  private url: string;
                  constructor(private http: HttpClient) { this.url = '/api/a'; }
                  a() { return this.http.get(this.url); }
                }
                export class B {
                  private url: string;
                  constructor(private http: HttpClient) {
                    const base = TASKS;
                    this.url = `${base}/b`;
                  }
                  b() { return this.http.get(this.url); }
                }
                export class Twice {
                  private url: string;
                  constructor(private http: HttpClient) { this.url = '/api/one'; }
                  move() { this.url = '/api/two'; }
                  c() { return this.http.get(this.url); }
                }
                export class Maybe {
                  private url: string;
                  constructor(private http: HttpClient, on: boolean) {
                    if (on) { this.url = '/api/on'; }
                  }
                  d() { return this.http.get(this.url); }
                }
                export class Added {
                  private url = '/api/added';
                  constructor(private http: HttpClient) {}
                  more() { this.url += '/more'; }
                  e() { return this.http.get(this.url); }
                }
                export class Hidden {
                  #url: string;
                  constructor(private http: HttpClient) { this.#url = '/api/hidden'; }
                  f() { return this.http.get(this.#url); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/a src/svc.ts:6 a",
                        "GET /api/hidden src/svc.ts:38 f",
                        "GET /api/tasks/b src/svc.ts:14 b"),
                rows("src/paths.ts", "src/svc.ts"));
    }

    @Test
    void aGetterOrMethodThatReturnsOneExpressionHoldsIt() throws Exception {
        write("src/env.ts", "export const environment = { apiUrl: '/api' };\n");
        write(
                "src/svc.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { environment } from './env';
                export class A {
                  constructor(private http: HttpClient) {}
                  private get url() { return `${environment.apiUrl}/getter`; }
                  private one(id: string) { return `${this.url}/${id}/one`; }
                  private get either() { if (this.on) { return '/api/x'; } return '/api/y'; }
                  a() { return this.http.get(this.url); }
                  b(id: string) { return this.http.get(this.one(id)); }
                  c() { return this.http.get(this.either); }
                }
                """);
        assertEquals(
                List.of("GET /api/getter src/svc.ts:8 a", "GET /api/getter/{}/one src/svc.ts:9 b"),
                rows("src/env.ts", "src/svc.ts"));
    }

    @Test
    void aStaticMemberIsReadByTheNameOfItsClass() throws Exception {
        write(
                "src/urls.ts",
                """
                export class Urls {
                  static readonly BASE = '/api/stat';
                  static readonly ITEMS = `${Urls.BASE}/items`;
                  static of(id: string) { return `${Urls.BASE}/${id}/of`; }
                  plain = '/api/plain';
                }
                export class More extends Urls {}
                """);
        write("src/other.ts", "export class Urls { static BASE = '/api/other'; }\n");
        write(
                "src/svc.ts",
                """
                import { Urls, More } from './urls';
                import { Urls as Other } from './other';
                export class Own {
                  static readonly URL = '/api/own';
                  a() { return fetch(Own.URL); }
                }
                export function b() { return fetch(Urls.BASE); }
                export function c() { return fetch(Urls.ITEMS); }
                export function d() { return fetch(Other.BASE); }
                export function e() { return fetch(More.BASE); }
                export function f() { return fetch(Urls.plain); }
                export function g(id: string) { return fetch(Urls.of(id)); }
                """);
        assertEquals(
                List.of(
                        "GET /api/other src/svc.ts:9 d",
                        "GET /api/own src/svc.ts:5 a",
                        "GET /api/stat src/svc.ts:10 e",
                        "GET /api/stat src/svc.ts:7 b",
                        "GET /api/stat/items src/svc.ts:8 c",
                        "GET /api/stat/{}/of src/svc.ts:12 g"),
                rows("src/urls.ts", "src/other.ts", "src/svc.ts"));
    }

    @Test
    void aRequestOfABaseClassIsReadForEachConcreteSubclass() throws Exception {
        write(
                "src/base.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export abstract class Base {
                  protected abstract path: string;
                  protected http = inject(HttpClient);
                  all() { return this.http.get(`/api/${this.path}`); }
                  fixed() { return this.http.get('/api/fixed'); }
                }
                export abstract class Mid extends Base { kind = 'mid'; }
                """);
        write(
                "src/crud.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export class Crud<T> {
                  constructor(protected http: HttpClient, private name: string) {}
                  find() { return this.http.get<T[]>(`/api/${this.name}`); }
                }
                """);
        write(
                "src/svc.ts",
                """
                import { Base, Mid } from './base';
                import { Crud as Rest } from './crud';
                const TAGS = 'tags';
                export class Notes extends Base { protected path = 'notes'; }
                export class Users extends Mid { get path() { return 'users'; } }
                export class Set extends Mid { constructor() { super(); this.path = 'set'; } }
                export class Own extends Mid { path = 'own'; all() { return null; } }
                export class Customers extends Rest<string> {
                  constructor(http: HttpClient) { super(http, 'customers'); }
                }
                export class Tagged extends Rest<string> {
                  constructor(http: HttpClient, kind = TAGS) { super(http, kind); }
                }
                export class Deep extends Customers {}
                """);
        write(
                "src/same.ts",
                """
                export class Base { path = 'none'; }
                export class Other extends Base { path = 'other'; }
                """);
        assertEquals(
                List.of(
                        "GET /api/customers src/crud.ts:4 find",
                        "GET /api/fixed src/base.ts:6 fixed",
                        "GET /api/notes src/base.ts:5 all",
                        "GET /api/set src/base.ts:5 all",
                        "GET /api/tags src/crud.ts:4 find",
                        "GET /api/users src/base.ts:5 all"),
                rows("src/base.ts", "src/crud.ts", "src/svc.ts", "src/same.ts"));
    }

    @Test
    void aBaseClassThatIsUsedItselfKeepsItsOwnRequest() throws Exception {
        write(
                "src/svc.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export class Items {
                  protected path = 'items';
                  constructor(protected http: HttpClient) {}
                  all() { return this.http.get(`/api/${this.path}`); }
                }
                export class Old extends Items { protected path = 'old'; }
                export class Alone {
                  constructor(private http: HttpClient, private name: string) {}
                  one() { return this.http.get(`/api/${this.name}/one`); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/items src/svc.ts:5 all",
                        "GET /api/old src/svc.ts:5 all",
                        "GET /api/{}/one src/svc.ts:10 one"),
                rows("src/svc.ts"));
    }

    @Test
    void aSubclassSendsThroughTheClientItInherits() throws Exception {
        write(
                "src/base.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export abstract class Base {
                  protected url = '/api/base';
                  constructor(protected http: HttpClient) {}
                }
                export abstract class Mid extends Base {}
                """);
        write(
                "src/svc.ts",
                """
                import { Mid } from './base';
                export class Sub extends Mid {
                  load() { return this.http.get(`${this.url}/sub`); }
                  cached() { return this.cache.get('/api/no'); }
                }
                """);
        assertEquals(
                List.of("GET /api/base/sub src/svc.ts:3 load"), rows("src/base.ts", "src/svc.ts"));
    }

    @Test
    void aWrapperOfABaseClassIsCalledOnItsSubclasses() throws Exception {
        write(
                "src/base.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export abstract class Base {
                  protected abstract path: string;
                  constructor(protected http: HttpClient) {}
                  read(tail: string) { return this.http.get(`/api/${this.path}${tail}`); }
                  list() { return this.read('/list'); }
                }
                """);
        write(
                "src/svc.ts",
                """
                import { Base } from './base';
                export class Notes extends Base {
                  path = 'notes';
                  mine() { return this.read('/mine'); }
                }
                export class Users extends Base { path = 'users'; }
                export class Page {
                  constructor(private notes: Notes) {}
                  open() { return this.notes.read('/open'); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/notes/list src/base.ts:6 list",
                        "GET /api/notes/mine src/svc.ts:4 mine",
                        "GET /api/notes/open src/svc.ts:9 open",
                        "GET /api/users/list src/base.ts:6 list"),
                rows("src/base.ts", "src/svc.ts"));
    }

    @Test
    void anInjectedTokenHoldsWhatItsFactoryReturns() throws Exception {
        write("src/env.ts", "export const environment = { apiUrl: '/env' };\n");
        write(
                "src/tokens.ts",
                """
                import { InjectionToken } from '@angular/core';
                import { environment } from './env';
                export const MADE = new InjectionToken<string>('a', { factory: () => '/api' });
                export const BLOCK = new InjectionToken<string>('b', {
                  providedIn: 'root',
                  factory() { return `${environment.apiUrl}/v1`; },
                });
                """);
        write(
                "src/svc.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { MADE, BLOCK } from './tokens';
                export class A {
                  private http = inject(HttpClient);
                  private made = inject(MADE);
                  private readonly url = `${inject(BLOCK, { optional: true })}/block`;
                  a() { return this.http.get(`${this.made}/a`); }
                  b() { return this.http.get(this.url); }
                }
                """);
        assertEquals(
                List.of("GET /api/a src/svc.ts:7 a", "GET /env/v1/block src/svc.ts:8 b"),
                rows("src/tokens.ts", "src/env.ts", "src/svc.ts"));
    }

    @Test
    void anInjectedTokenHoldsTheOneValueItIsProvided() throws Exception {
        write(
                "src/tokens.ts",
                """
                export const GIVEN = new InjectionToken<string>('c');
                export const TWICE = new InjectionToken<string>('d');
                export const NEVER = new InjectionToken<string>('e');
                """);
        write(
                "src/main.ts",
                """
                import { GIVEN as G, TWICE } from './tokens';
                export const providers = [
                  { provide: G, useValue: '/given' },
                  { provide: TWICE, useValue: '/one' },
                  { provide: TWICE, useValue: '/two' },
                ];
                """);
        write(
                "src/svc.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { GIVEN, TWICE, NEVER } from './tokens';
                export class B {
                  constructor(
                    private http: HttpClient,
                    @Inject(GIVEN) private given: string,
                    @Inject(TWICE) private twice: string,
                    @Inject(NEVER) private never: string,
                    @Inject(GIVEN) made: string,
                  ) { this.own = `${made}/own`; }
                  c() { return this.http.get(`${this.given}/c`); }
                  d() { return this.http.get(`${this.twice}/d`); }
                  e() { return this.http.get(this.never + '/e'); }
                  f() { return this.http.get(this.own); }
                }
                export class C extends B {}
                """);
        assertEquals(
                List.of(
                        "GET /d src/svc.ts:12 d",
                        "GET /e src/svc.ts:13 e",
                        "GET /given/c src/svc.ts:11 c",
                        "GET /given/own src/svc.ts:14 f"),
                rows("src/tokens.ts", "src/main.ts", "src/svc.ts"));
    }

    @Test
    void aLeadingPartThatCannotBeReadIsABase() throws Exception {
        write(
                "src/base.ts",
                """
                export const API = `${import.meta.env.VITE_API_URL}/api`;
                export const conf = { url: `${process.env.API_URL}/conf` };
                """);
        write(
                "src/svc.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { API, conf } from './base';
                export class A {
                  private url = this.cfg.apiUrl + '/field';
                  constructor(private http: HttpClient, private cfg: Config) {}
                  a() { return this.http.get(`${this.cfg.apiUrl}/api/a`); }
                  b() { return this.http.get(this.url); }
                  c() { return this.http.get(this.cfg.apiUrl); }
                  d(id: string) { return this.http.get('/api/' + this.cfg.kind + '/d'); }
                }
                export function e() { return fetch(`${process.env.NEXT_PUBLIC_API_URL}/api/e`); }
                export function f() { return fetch(import.meta.env.VITE_API + '/api/f'); }
                export function g() { return fetch(`${process.env.API ?? ''}/api/g`); }
                export function h() { return fetch(`${API}/h`); }
                export function i() { return fetch(`${conf.url}/i`); }
                export function j(order: Order) { return fetch(`${order.href}/api/j`); }
                """);
        assertEquals(
                List.of(
                        "GET /api/a src/svc.ts:6 a",
                        "GET /api/e src/svc.ts:11 e",
                        "GET /api/f src/svc.ts:12 f",
                        "GET /api/g src/svc.ts:13 g",
                        "GET /api/h src/svc.ts:14 h",
                        "GET /api/{}/d src/svc.ts:9 d",
                        "GET /conf/i src/svc.ts:15 i",
                        "GET /field src/svc.ts:7 b"),
                rows("src/base.ts", "src/svc.ts"));
    }

    @Test
    void aBaseThatEndsInItsOwnSlashKeepsTheRequest() throws Exception {
        write(
                "src/a.ts",
                """
                const admin = window.location.href.replace('frame/', '') + 'api/admin';
                export function a(id: string) { return fetch(`${admin}/comments/${id}`); }
                export function b() { return fetch(process.env.ROOT + 'api/b'); }
                export function c() { return fetch(`${process.env.ROOT}?x=1`); }
                """);
        assertEquals(
                List.of("GET /api/admin/comments/{} src/a.ts:2 a", "GET /api/b src/a.ts:3 b"),
                rows("src/a.ts"));
    }

    @Test
    void aChoiceInAClassMemberIsARequestForEachValue() throws Exception {
        write(
                "src/crud.ts",
                """
                import { inject } from '@angular/core';
                import { HttpClient } from '@angular/common/http';
                export abstract class Crud {
                  protected abstract path: string;
                  protected http = inject(HttpClient);
                  private root = environment.api ?? '/api';
                  one(id: number) { return this.http.get(this.url(id)); }
                  all() { return this.http.get(this.list); }
                  protected get list() { return this.old ? `/old/${this.path}` : `/new/${this.path}`; }
                  protected url(id?: number) {
                    return id ? `${this.root}/${this.path}/${id}` : `${this.root}/${this.path}`;
                  }
                }
                """);
        write(
                "src/items.ts",
                """
                import { Crud } from './crud';
                export class ItemApi extends Crud { protected path = 'items'; }
                """);
        assertEquals(
                List.of(
                        "GET /api/items src/crud.ts:7 one",
                        "GET /api/items/{} src/crud.ts:7 one",
                        "GET /new/items src/crud.ts:8 all",
                        "GET /old/items src/crud.ts:8 all"),
                rows("src/crud.ts", "src/items.ts"));
    }

    @Test
    void aChoiceOfTheWholeUrlIsARequestForEachValue() throws Exception {
        write("src/http.ts", "export function apiFetch(url: string) { return fetch(url); }\n");
        write(
                "src/paths.ts",
                """
                export const ONE = isAdmin ? '/api/admin' : '/api/user';
                export function item(id?: number) { return id ? `/api/items/${id}` : '/api/items'; }
                """);
        write(
                "src/use.ts",
                """
                import { apiFetch } from './http';
                import { ONE, item } from './paths';
                export const a = (on: boolean) => fetch(on ? '/api/a1' : '/api/a2');
                export const b = () => fetch(ONE);
                export const c = () => fetch(item(1));
                export function d(id?: number) {
                  const url = id ? `/api/d/${id}` : '/api/d';
                  return fetch(url);
                }
                export const e = (on: boolean) => apiFetch(on ? '/api/e1' : '/api/e2');
                export const f = (q?: string) => fetch(`/api/f${q ? `?q=${q}` : ''}`);
                export const g = (on: boolean) => fetch(on ? later() : '/api/g');
                export const h = (id?: string) => fetch(`/api/h/${id ?? 'me'}`);
                export const i = (n: number) =>
                  fetch(n > 3 ? '/i/4' : n > 2 ? '/i/3' : n > 1 ? '/i/2' : n ? '/i/1' : '/i/0');
                """);
        assertEquals(
                List.of(
                        "GET /api/a1 src/use.ts:3 a",
                        "GET /api/a2 src/use.ts:3 a",
                        "GET /api/admin src/use.ts:4 b",
                        "GET /api/d src/use.ts:8 d",
                        "GET /api/d/{} src/use.ts:8 d",
                        "GET /api/e1 src/use.ts:10 e",
                        "GET /api/e2 src/use.ts:10 e",
                        "GET /api/f?q={} src/use.ts:11 f",
                        "GET /api/g src/use.ts:12 g",
                        "GET /api/h/me src/use.ts:13 h",
                        "GET /api/h/{} src/use.ts:13 h",
                        "GET /api/items src/use.ts:5 c",
                        "GET /api/items/{} src/use.ts:5 c",
                        "GET /api/user src/use.ts:4 b",
                        "GET /i/1 src/use.ts:15 i",
                        "GET /i/2 src/use.ts:15 i",
                        "GET /i/3 src/use.ts:15 i",
                        "GET /i/4 src/use.ts:15 i"),
                rows("src/http.ts", "src/paths.ts", "src/use.ts"));
    }

    @Test
    void aNameAssignedAgainIsEachValueItMayHoldWhereItIsUsed() throws Exception {
        write(
                "src/use.ts",
                """
                export function a(id?: number) {
                  let url = '/api/a';
                  if (id) url = `/api/a/${id}`;
                  return fetch(url);
                }
                export function b(id?: number) {
                  let url;
                  if (id) { url = '/api/b1'; } else { url = '/api/b2'; }
                  return fetch(url);
                }
                export function c(id?: number) {
                  let url = '/api/c';
                  if (id) url += `/${id}`;
                  url += '?x=1';
                  return fetch(url);
                }
                export function d() {
                  let url = '/api/d1';
                  fetch(url);
                  url = '/api/d2';
                  return fetch(url);
                }
                export async function e() {
                  let url = '/api/e';
                  while (url) { const page = await fetch(url); url = page.next; }
                }
                export function f(query: string) {
                  let url = '/api/f';
                  url = sign(url, query);
                  return fetch(url);
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/a src/use.ts:4 a",
                        "GET /api/a/{} src/use.ts:4 a",
                        "GET /api/b1 src/use.ts:9 b",
                        "GET /api/b2 src/use.ts:9 b",
                        "GET /api/c src/use.ts:15 c",
                        "GET /api/c/{} src/use.ts:15 c",
                        "GET /api/d1 src/use.ts:19 d",
                        "GET /api/d2 src/use.ts:21 d",
                        "GET /api/e src/use.ts:25 e"),
                rows("src/use.ts"));
    }

    @Test
    void aWrapperThatPutsABaseBeforeARelativePathSendsOneRequest() throws Exception {
        write(
                "src/http.ts",
                """
                export function send(path: string) {
                  const url = path.startsWith('http') ? path : `/v1${path}`;
                  return fetch(url);
                }
                export function slash(path: string) {
                  let url = path;
                  if (!path.startsWith('/')) url = `/${path}`;
                  return fetch(url);
                }
                export function outer(path: string) { return send(path); }
                """);
        write(
                "src/use.ts",
                """
                import { send, slash, outer } from './http';
                export const a = () => send('/a');
                export const b = () => send('/v1/b');
                export const c = () => send('https://example.com/c');
                export const d = () => slash('/d');
                export const e = () => outer('/e');
                """);
        assertEquals(
                List.of(
                        "GET /d src/use.ts:5 d",
                        "GET /v1/a src/use.ts:2 a",
                        "GET /v1/b src/use.ts:3 b",
                        "GET /v1/e src/use.ts:6 e"),
                rows("src/http.ts", "src/use.ts"));
    }

    @Test
    void anAxiosClientHeldByAFieldSendsWithItsBase() throws Exception {
        write(
                "src/http.ts",
                """
                import axios from 'axios';
                export const shared = axios.create({ baseURL: '/shared' });
                """);
        write(
                "src/api.ts",
                """
                import axios, { AxiosInstance } from 'axios';
                import { shared } from './http';
                export class Own {
                  private http = axios.create({ baseURL: '/api' });
                  load() { return this.http.get('/things'); }
                }
                export class Made {
                  #http: AxiosInstance;
                  constructor() { this.#http = axios.create({ baseURL: '/made' }); }
                  load() { return this.#http.post('/things'); }
                }
                export class Shared {
                  private readonly http = shared;
                  load() { return this.http.get('/things'); }
                }
                export class Typed {
                  constructor(private http: AxiosInstance) {}
                  load() { return this.http.get('/typed'); }
                }
                export class Other {
                  private cache = new Map();
                  load() { return this.cache.get('/no'); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/things src/api.ts:5 load",
                        "GET /shared/things src/api.ts:14 load",
                        "GET /typed src/api.ts:18 load",
                        "POST /made/things src/api.ts:10 load"),
                rows("src/http.ts", "src/api.ts"));
    }

    @Test
    void anAxiosClientGivenToAConstructorSendsWithItsBase() throws Exception {
        write(
                "src/api.ts",
                """
                import type { AxiosInstance } from 'axios';
                export class Given {
                  private http: AxiosInstance;
                  constructor(http: AxiosInstance) { this.http = http; }
                  load() { return this.http.get('/given'); }
                  one(path: string) { return this.http.get(path); }
                }
                export class Base { constructor(protected http: AxiosInstance) {} }
                """);
        write(
                "src/use.ts",
                """
                import axios from 'axios';
                import { Base, Given } from './api';
                const http = axios.create({ baseURL: '/api' });
                export const given = new Given(http);
                export const one = () => given.one('/one');
                export class Sub extends Base {
                  constructor() { super(axios.create({ baseURL: '/sub' })); }
                  load() { return this.http.get('/things'); }
                }
                """);
        assertEquals(
                List.of(
                        "GET /api/given src/api.ts:5 load",
                        "GET /api/one src/use.ts:5 one",
                        "GET /sub/things src/use.ts:8 load"),
                rows("src/api.ts", "src/use.ts"));
    }
}
