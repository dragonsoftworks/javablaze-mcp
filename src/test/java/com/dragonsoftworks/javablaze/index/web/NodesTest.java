package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Requests whose URL is read from a name that holds an object, an array or another name. */
class NodesTest {

    @TempDir Path root;

    /** The requests of {@code src/api.ts} as verb, url and function. */
    private List<String> rows(String text) throws Exception {
        write("src/api.ts", text);
        List<String> files;
        try (var all = Files.list(root.resolve("src"))) {
            files = all.map(p -> "src/" + p.getFileName()).sorted().toList();
        }
        return WebIndex.build(Syntax.standard(), root, files).requests().stream()
                .map(r -> r.verb() + " " + r.url() + " " + r.function())
                .toList();
    }

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    @BeforeEach
    void config() throws Exception {
        write(
                "src/config.ts",
                """
                import { InjectionToken } from "@angular/core";
                import { BASE } from "./base";
                export const APP_CONFIG = { baseUrl: "/api", nested: { url: `${BASE}/v2` }, off: window.x };
                export const ALIAS = APP_CONFIG;
                export const SEGMENTS = ["", "api", "orders"];
                export const API_CONFIG = new InjectionToken<{apiUrl: string}>("API_CONFIG", {
                  providedIn: "root", factory: () => ({ apiUrl: "/api" }) });
                export const ENV_CONFIG = new InjectionToken<any>("ENV", { factory: () => ALIAS });
                export const GIVEN = new InjectionToken<any>("GIVEN");
                export const NAMED = new InjectionToken<any>("NAMED");
                export const SPLIT = new InjectionToken<any>("SPLIT");
                export const NEVER = new InjectionToken<any>("NEVER");
                """);
        write("src/base.ts", "export const BASE = \"/api\";\n");
        write(
                "src/main.ts",
                """
                import { GIVEN, NAMED, SPLIT, ALIAS } from "./config";
                export const providers = [
                  { provide: GIVEN, useValue: { apiUrl: "/api" } },
                  { provide: NAMED, useValue: ALIAS },
                  { provide: SPLIT, useValue: { apiUrl: "/one", same: "/api" } },
                  { provide: SPLIT, useValue: { apiUrl: "/two", same: "/api", extra: "/x" } },
                ];
                """);
    }

    @Test
    void anInjectedTokenGivesItsObject() throws Exception {
        assertEquals(
                List.of(
                        "GET /api/a a",
                        "GET /api/b b",
                        "GET /api/c c",
                        "GET /api/d d",
                        "GET /api/e e",
                        "GET /api/v2/f f",
                        "GET /api/g g",
                        "GET /api/h h"),
                rows(
                        """
                        import { inject, Inject } from "@angular/core";
                        import { HttpClient } from "@angular/common/http";
                        import { API_CONFIG, ENV_CONFIG, GIVEN, NAMED } from "./config";
                        export class Api {
                          private http = inject(HttpClient);
                          private config = inject(API_CONFIG);
                          private url = inject(GIVEN).apiUrl;
                          private readonly late;
                          constructor(@Inject(GIVEN) private given: any, @Inject(NAMED) named: any) {
                            this.late = named;
                          }
                          a() { const cfg = inject(API_CONFIG); return this.http.get(`${cfg.apiUrl}/a`); }
                          b() { return this.http.get(`${this.config.apiUrl}/b`); }
                          c() { return this.http.get(this.given.apiUrl + "/c"); }
                          d() { return this.http.get(`${this.late.baseUrl}/d`); }
                          e() { return this.http.get(`${this.url}/e`); }
                          f() { return this.http.get(`${inject(ENV_CONFIG).nested.url}/f`); }
                          g() { const c = this.config; return this.http.get(`${c!.apiUrl}/g`); }
                          h() { return this.http.get(`${this.given["apiUrl"]}/h`); }
                        }
                        """));
    }

    @Test
    void providersThatDisagreeGiveABase() throws Exception {
        assertEquals(
                List.of("GET /a a", "GET /api/b b", "GET /c c", "GET /d d", "GET /e e"),
                rows(
                        """
                        import { inject } from "@angular/core";
                        import { HttpClient } from "@angular/common/http";
                        import { SPLIT, NEVER } from "./config";
                        export class Api {
                          private http = inject(HttpClient);
                          private config = inject(SPLIT);
                          private never = inject(NEVER);
                          a() { return this.http.get(`${this.config.apiUrl}/a`); }
                          b() { return this.http.get(`${this.config.same}/b`); }
                          c() { return this.http.get(`${this.config.extra}/c`); }
                          d() { const cfg = inject(SPLIT); return this.http.get(`${cfg.apiUrl}/d`); }
                          e() { return this.http.get(`${this.never.apiUrl}/e`); }
                        }
                        """));
    }

    @Test
    void aLocalNameForAnObjectIsFollowed() throws Exception {
        assertEquals(
                List.of(
                        "GET /api/a a",
                        "GET /api/b b",
                        "GET /api/c c",
                        "GET /api/v2/d d",
                        "GET /api/e e",
                        "GET /api/f f",
                        "GET /api/g g",
                        "GET /api/h h",
                        "GET /mine/i i",
                        "GET /k k"),
                rows(
                        """
                        import { inject } from "@angular/core";
                        import { HttpClient } from "@angular/common/http";
                        import { APP_CONFIG, ALIAS, API_CONFIG } from "./config";
                        const { nested: top } = ALIAS;
                        export class Api {
                          private http = inject(HttpClient);
                          private config = inject(API_CONFIG);
                          a() { const { baseUrl } = APP_CONFIG; return this.http.get(`${baseUrl}/a`); }
                          b() { const { baseUrl: url = "/no" } = ALIAS; return this.http.get(`${url}/b`); }
                          c() { const { gone = "/api" } = APP_CONFIG; return this.http.get(`${gone}/c`); }
                          d() { const { nested: { url } } = ALIAS; return this.http.get(`${url}/d`); }
                          e() { const local = APP_CONFIG; return this.http.get(`${local.baseUrl}/e`); }
                          f() { const { apiUrl } = this.config; return this.http.get(`${apiUrl}/f`); }
                          g() { const c = this.config; const { apiUrl: u } = c; return this.http.get(`${u}/g`); }
                          h() { const { gone: { x } = { x: "/api" } } = ALIAS; return this.http.get(`${x}/h`); }
                          i() {
                            const APP_CONFIG = { baseUrl: "/mine" };
                            const { baseUrl } = APP_CONFIG;
                            return this.http.get(`${baseUrl}/i`);
                          }
                          k() { const { off = "/no" } = APP_CONFIG; return this.http.get(`${off}/k`); }
                        }
                        """));
    }

    @Test
    void aNameThatChangesOrHoldsItselfHoldsNoObject() throws Exception {
        assertEquals(
                List.of("GET /c c"),
                rows(
                        """
                        import { APP_CONFIG } from "./config";
                        const { x: one } = two;
                        const { y: two } = one;
                        export function a(b) {
                          let cfg = APP_CONFIG;
                          if (b) { cfg = { baseUrl: "/other" }; }
                          return fetch(`${cfg.baseUrl}/a`);
                        }
                        export function b(APP_CONFIG) {
                          const { baseUrl } = APP_CONFIG;
                          return fetch(`${baseUrl}/b`);
                        }
                        export function c() { return fetch(`${one.z}/c`); }
                        export function d() {
                          const p = q; const q = p;
                          return fetch(`${p.url}/d`);
                        }
                        """));
    }
}
