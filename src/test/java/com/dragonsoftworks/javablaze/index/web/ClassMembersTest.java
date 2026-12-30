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
}
