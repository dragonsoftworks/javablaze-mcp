package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.model.web.Request;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Requests of an openapi-generator typescript-angular service. */
class GeneratedAngularRequestsTest {

    @TempDir Path root;

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private List<String> rows(String... files) {
        return WebIndex.build(Syntax.standard(), root, List.of(files)).requests().stream()
                .map(GeneratedAngularRequestsTest::text)
                .toList();
    }

    private static String text(Request r) {
        return r.verb() + " " + r.url() + " " + r.file() + ":" + r.line() + " " + r.function();
    }

    private static final String SERVICE =
            """
            import { HttpClient } from '@angular/common/http';
            import { Observable } from 'rxjs';
            export class OrdersService {
              constructor(protected httpClient: HttpClient) {}
              ordersGet(): Observable<any> {
                let localVarPath = "/api/orders";
                return this.httpClient.request<any>("get", localVarPath);
              }
              itemsGet(): Observable<any> {
                let localVarPath = "/api/items";
                return this.httpClient.request<any>("get", localVarPath);
              }
            }
            """;

    @Test
    void aGeneratedMethodIsNoRowAndOnlyItsCallersSend(@TempDir Path unused) throws Exception {
        write("src/gen/OrdersService.ts", SERVICE);
        write(
                "src/use.ts",
                """
                import { OrdersService } from './gen/OrdersService';
                export function load(api: OrdersService) {
                  return api.ordersGet();
                }
                """);
        assertEquals(
                List.of("GET /api/orders src/use.ts:3 load"),
                rows("src/gen/OrdersService.ts", "src/use.ts"));
    }
}
