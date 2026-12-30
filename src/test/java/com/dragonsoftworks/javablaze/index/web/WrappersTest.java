package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
