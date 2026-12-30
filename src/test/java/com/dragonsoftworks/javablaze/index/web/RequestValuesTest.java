package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Requests whose URL comes from a constant that a call or a destructuring sets. */
class RequestValuesTest {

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

    @Test
    void aConstantSetByACallFolds() throws Exception {
        write("src/base.ts", "export function getBase() { return \"/api/v1\"; }\n");
        write("src/env.ts", "export const environment = { api: \" /api/v1 \" };\n");
        write(
                "src/api.ts",
                """
                import { getBase } from "./base";
                import { environment } from "./env";
                function localBase() { return "/api/v1"; }
                const A = "/api/v1/".replace(/\\/$/, "");
                const B = getBase();
                const C = localBase();
                const D = environment.api.trim();
                const E = B + "/sub";
                export const a = () => fetch(`${A}/a`);
                export const b = () => fetch(`${B}/b`);
                export const c = () => fetch(`${C}/c`);
                export const d = () => fetch(`${D}/d`);
                export const e = () => fetch(`${E}/e`);
                """);
        assertEquals(
                List.of(
                        "GET /api/v1/a src/api.ts:9 a",
                        "GET /api/v1/b src/api.ts:10 b",
                        "GET /api/v1/c src/api.ts:11 c",
                        "GET /api/v1/d src/api.ts:12 d",
                        "GET /api/v1/sub/e src/api.ts:13 e"),
                rows("src/base.ts", "src/env.ts", "src/api.ts"));
    }

    @Test
    void constantsSetByCallsThatNeedEachOtherTerminate() throws Exception {
        write(
                "src/api.ts",
                """
                function one() { return B; }
                function two() { return A; }
                const A = one();
                const B = two();
                export const a = () => fetch(`${A}/a`);
                """);
        assertEquals(List.of("GET /a src/api.ts:5 a"), rows("src/api.ts"));
    }

    @Test
    void aDestructuringDefaultHoldsWhereThePropertyIsAbsent() throws Exception {
        write("src/cfg.ts", "export const EMPTY = {};\nexport const SET = { BASE: \"/set\" };\n");
        write(
                "src/api.ts",
                """
                import { EMPTY, SET } from "./cfg";
                const CFG = { in: { x: 1 } };
                const { BASE = "/api/v1" } = CFG;
                const { BASE: other = "/api/v2" } = EMPTY;
                const { BASE: set = "/no" } = SET;
                const { in: { y = "/api/v3" } = {} } = CFG;
                const { deep: { z = "/api/v4" } = {} } = CFG;
                const { BASE: far = "/no" } = window.env;
                export const a = () => fetch(`${BASE}/a`);
                export const b = () => fetch(`${other}/b`);
                export const c = () => fetch(`${set}/c`);
                export const d = () => fetch(`${y}/d`);
                export const e = () => fetch(`${z}/e`);
                export const f = () => fetch(`${far}/f`);
                """);
        assertEquals(
                List.of(
                        "GET /api/v1/a src/api.ts:9 a",
                        "GET /api/v2/b src/api.ts:10 b",
                        "GET /set/c src/api.ts:11 c",
                        "GET /api/v3/d src/api.ts:12 d",
                        "GET /api/v4/e src/api.ts:13 e",
                        "GET /f src/api.ts:14 f"),
                rows("src/cfg.ts", "src/api.ts"));
    }
}
