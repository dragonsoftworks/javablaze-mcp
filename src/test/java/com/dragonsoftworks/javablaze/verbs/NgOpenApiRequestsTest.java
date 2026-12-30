package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A generated ng-openapi-gen client sends where its callers call it. */
class NgOpenApiRequestsTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "pom.xml",
                "<project><modelVersion>4.0.0</modelVersion><artifactId>shop</artifactId></project>");
        Fixtures.write(
                root,
                "src/main/java/shop/Shop.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                @RequestMapping("/api/orders")
                class OrderController {
                  @GetMapping("/{id}") public Object get(@PathVariable Long id) { return null; }
                }
                """);
        Fixtures.write(
                root, "package.json", "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(
                root,
                "src/app/model.ts",
                "export interface Ord { id: number; a: string; b: string; }\n");
        Fixtures.write(
                root,
                "src/app/api/api-configuration.ts",
                "import { Injectable } from '@angular/core';\n"
                        + "@Injectable({ providedIn: 'root' }) export class ApiConfiguration {"
                        + " rootUrl: string = 'http://localhost:8080'; }\n");
        Fixtures.write(
                root,
                "src/app/api/base-service.ts",
                "import { Injectable } from '@angular/core';\n"
                        + "import { HttpClient } from '@angular/common/http';\n"
                        + "import { ApiConfiguration } from './api-configuration';\n"
                        + "@Injectable() export class BaseService {\n"
                        + "  constructor(protected config: ApiConfiguration, protected http:"
                        + " HttpClient) {}\n"
                        + "  get rootUrl(): string { return this.config.rootUrl; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/app/api/strict-http-response.ts",
                "import { HttpResponse } from '@angular/common/http';\n"
                        + "export type StrictHttpResponse<T> = HttpResponse<T> & { readonly body: T"
                        + " };\n");
        Fixtures.write(
                root,
                "src/app/api/request-builder.ts",
                "import { HttpRequest, HttpContext } from '@angular/common/http';\n"
                        + "export class RequestBuilder {\n"
                        + "  constructor(public rootUrl: string, public operationPath: string,"
                        + " public method: string) {}\n"
                        + "  path(n: string, v: any, o?: any): void {}\n"
                        + "  build<T = any>(o?: { responseType?: 'json' }): HttpRequest<T> { return"
                        + " null as any; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/app/api/fn-get.ts",
                """
                import { HttpClient, HttpContext, HttpResponse } from '@angular/common/http';
                import { Observable } from 'rxjs';
                import { filter, map } from 'rxjs/operators';
                import { StrictHttpResponse } from './strict-http-response';
                import { RequestBuilder } from './request-builder';
                import { Ord } from '../model';
                export interface GetOrder$Params { id: number; }
                export function getOrder(http: HttpClient, rootUrl: string, params: GetOrder$Params, context?: HttpContext): Observable<StrictHttpResponse<Ord>> {
                  const rb = new RequestBuilder(rootUrl, getOrder.PATH, 'get');
                  if (params) { rb.path('id', params.id, {}); }
                  return http.request(rb.build({ responseType: 'json', context })).pipe(
                    filter((r: any): r is HttpResponse<any> => r instanceof HttpResponse),
                    map((r: HttpResponse<any>) => { return r as StrictHttpResponse<Ord>; }));
                }
                getOrder.PATH = '/api/orders/{id}';
                """);
        Fixtures.write(
                root,
                "src/app/api/order-api.service.ts",
                """
                import { Injectable } from '@angular/core';
                import { HttpClient, HttpContext } from '@angular/common/http';
                import { Observable, map } from 'rxjs';
                import { BaseService } from './base-service';
                import { ApiConfiguration } from './api-configuration';
                import { StrictHttpResponse } from './strict-http-response';
                import { Ord } from '../model';
                import { getOrder, GetOrder$Params } from './fn-get';
                @Injectable({ providedIn: 'root' })
                export class OrderApi extends BaseService {
                  constructor(config: ApiConfiguration, http: HttpClient) { super(config, http); }
                  static readonly GetOrderPath = '/api/orders/{id}';
                  getOrder$Response(params: GetOrder$Params, context?: HttpContext): Observable<StrictHttpResponse<Ord>> { return getOrder(this.http, this.rootUrl, params, context); }
                  getOrder(params: GetOrder$Params, context?: HttpContext): Observable<Ord> { return this.getOrder$Response(params, context).pipe(map((r: StrictHttpResponse<Ord>): Ord => r.body)); }
                }
                """);
        Fixtures.write(
                root,
                "src/app/use.ts",
                """
                import { Component, inject } from '@angular/core';
                import { AsyncPipe } from '@angular/common';
                import { OrderApi } from './api/order-api.service';
                @Component({ selector: 'app-u', imports: [AsyncPipe], template: `@if (o$ | async; as o) { {{ o.a }} }` })
                export class UComponent { private api = inject(OrderApi); o$ = this.api.getOrder({ id: 1 }); b() { this.api.getOrder$Response({ id: 1 }).subscribe(r => r.body.b); } }
                """);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aServiceStaticPathAndAMethodRequestBuilderResolve(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "pom.xml",
                "<project><modelVersion>4.0.0</modelVersion><artifactId>shop</artifactId></project>");
        Fixtures.write(
                root,
                "src/main/java/shop/Shop.java",
                """
                package shop;
                import org.springframework.web.bind.annotation.*;
                @RestController
                class OrderController {
                  @GetMapping("/api/orders") public Object list() { return null; }
                }
                """);
        Fixtures.write(
                root, "package.json", "{ \"dependencies\": { \"@angular/core\": \"^20.0.0\" } }");
        Fixtures.write(
                root,
                "src/app/api/request-builder.ts",
                "import { HttpRequest } from '@angular/common/http';\n"
                        + "export class RequestBuilder {\n"
                        + "  constructor(public rootUrl: string, public operationPath: string,"
                        + " public method: string) {}\n"
                        + "  build<T = any>(o?: any): HttpRequest<T> { return null as any; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/app/api/order-api.service.ts",
                """
                import { HttpClient } from '@angular/common/http';
                import { RequestBuilder } from './request-builder';
                export class OrderApi {
                  static readonly ListPath = '/api/orders';
                  constructor(private http: HttpClient) {}
                  listOrders() {
                    const rb = new RequestBuilder('', OrderApi.ListPath, 'get');
                    return this.http.request(rb.build({}));
                  }
                }
                """);
        Fixtures.write(
                root,
                "src/app/use.ts",
                """
                import { Component, inject } from '@angular/core';
                import { OrderApi } from './api/order-api.service';
                @Component({ selector: 'app-u', template: '' })
                export class U { private api = inject(OrderApi); load() { return this.api.listOrders(); } }
                """);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String used = FlatRows.of(g.answer("used_by GET /api/orders"));
        assertTrue(used.contains("src/app/use.ts:4"), used);
        assertFalse(used.contains("order-api.service.ts"), used);
        String calls = FlatRows.of(g.answer("calls U.load"));
        assertTrue(calls.contains("GET /api/orders"), calls);
    }

    @Test
    void generatedClientsSendWhereTheirCallersCallThem(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String used = FlatRows.of(g.answer("used_by GET /api/orders/{id}"));
        assertTrue(used.contains("src/app/use.ts:5"), used);
        assertFalse(used.contains("order-api.service.ts"), used);
        assertFalse(used.contains("fn-get.ts"), used);
        String calls = FlatRows.of(g.answer("calls UComponent.b"));
        assertTrue(calls.contains("GET /api/orders/{id}"), calls);
    }
}
