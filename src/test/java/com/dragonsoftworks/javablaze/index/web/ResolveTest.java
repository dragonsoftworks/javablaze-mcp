package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Imports by path and name over the web-imports fixture. */
class ResolveTest {

    private static final String MAIN = "src/main.ts";
    private static Resolve resolve;

    @BeforeAll
    static void open() throws Exception {
        Path root = Path.of(ResolveTest.class.getResource("/fixtures/web-imports").toURI());
        resolve = new Resolve(Syntax.standard(), root);
    }

    @Test
    void relativePathsTryExtensionsAndIndex() {
        assertEquals("src/api/paths.ts", resolve.module(MAIN, "./api/paths"));
        assertEquals("src/api/paths.ts", resolve.module(MAIN, "./api/paths.js"));
        assertEquals("src/shared/index.ts", resolve.module(MAIN, "./shared"));
        assertEquals("src/api/version.ts", resolve.module("src/api/paths.ts", "./version"));
        assertNull(resolve.module(MAIN, "./missing"));
        assertNull(resolve.module(MAIN, "../../../outside"));
    }

    @Test
    void aRelativePathToNoFileMeansTheOneFileThatEndsInMostOfIt() {
        Resolve parts =
                new Resolve(
                        Syntax.standard(),
                        Path.of("nowhere"),
                        List.of(
                                "presets/core/auth/session.ts",
                                "presets/old/session.ts",
                                "one/util/text.ts",
                                "two/util/text.ts",
                                "solo.ts"));
        String from = "modules/a/src/app/page.ts";
        assertEquals("presets/core/auth/session.ts", parts.module(from, "../core/auth/session"));
        assertNull(parts.module(from, "../util/text"));
        assertEquals("one/util/text.ts", parts.module("one/app/page.ts", "../core/util/text"));
        assertNull(parts.module(from, "./solo"));
    }

    @Test
    void tsconfigPathsAndBaseUrlComeThroughExtends() {
        assertEquals("src/api/paths.ts", resolve.module(MAIN, "@api/paths"));
        assertEquals("src/shared/index.ts", resolve.module(MAIN, "@shared"));
        assertEquals("src/api/version.ts", resolve.module(MAIN, "api/version"));
        assertNull(resolve.module(MAIN, "some-package"));
    }

    @Test
    void aPathsPatternWithTwoHitsIsAmbiguousAndOneHitResolves() {
        assertNull(resolve.module(MAIN, "@amb/thing"));
        assertEquals("src/a/only.ts", resolve.module(MAIN, "@amb/only"));
    }

    @Test
    void anAliasedImportFoldsToTheConstant() {
        assertEquals("/api", resolve.scope(MAIN).value("ROOT"));
        assertEquals("/orders", resolve.scope(MAIN).value("ORDERS"));
        assertNull(resolve.scope(MAIN).value("ROOT_UNKNOWN"));
    }

    @Test
    void aConstantFoldsThroughItsOwnImports() {
        assertEquals("/api/v1", resolve.scope(MAIN).value("VERSIONED"));
    }

    @Test
    void namespaceImportsFoldMembers() {
        assertEquals("/orders", resolve.scope(MAIN).member("P", "ORDERS"));
        assertEquals("/b", resolve.scope(MAIN).member("Barrel", "B"));
        assertEquals("/a", resolve.scope(MAIN).member("ns", "A"));
        assertNull(resolve.scope(MAIN).member("P", "NOPE"));
        assertNull(resolve.scope(MAIN).member("ROOT", "x"));
    }

    @Test
    void sameFileConstantsFoldAcrossFiles() {
        assertEquals("/api/orders", resolve.constant(MAIN, "URL"));
        assertEquals("/api/orders/self", resolve.constant(MAIN, "SELF"));
    }

    @Test
    void aBarrelsLocalExportBeatsItsStar() {
        assertEquals("/local-a", resolve.scope(MAIN).value("A"));
    }

    @Test
    void barrelNamedReExportWithAlias() {
        assertEquals("/items", resolve.scope(MAIN).value("ITEMS2"));
    }

    @Test
    void aNameTwoStarsGiveDifferentlyIsNothingAndTheOtherNamesStay() {
        assertNull(resolve.scope(MAIN).value("DUP"));
        assertEquals("/ox", resolve.scope(MAIN).value("ONLY_X"));
    }

    @Test
    void aCyclicBarrelEndsAndStillFindsTheNames() {
        assertEquals("/from-a", resolve.scope(MAIN).value("FROM_A"));
        assertEquals("/from-b", resolve.scope(MAIN).value("FROM_B"));
        assertNull(resolve.export("src/cyc/a.ts", "MISSING"));
    }

    @Test
    void whatCannotBeReadIsNothing() {
        assertNull(resolve.scope(MAIN).value("MUTABLE"));
        assertNull(resolve.scope(MAIN).value("LOOP"));
        assertNull(resolve.scope(MAIN).value("ONE"));
        assertNull(resolve.scope(MAIN).value("NOPE"));
        assertNull(resolve.scope(MAIN).value("T"));
    }

    @Test
    void barrelsAreFollowedToDepthEightOnly() {
        assertEquals(
                new Resolve.Binding("src/deep/d0.ts", "DEEP"),
                resolve.export("src/deep/d8.ts", "DEEP"));
        assertNull(resolve.export("src/deep/d9.ts", "DEEP"));
    }

    @Test
    void aBrokenOrOutsideConfigNamesNoFileAndDoesNotStopTheAnswer(@TempDir Path dir)
            throws Exception {
        Files.writeString(dir.resolve("a.ts"), "");
        for (String config :
                List.of(
                        "{\"compilerOptions\": {\"baseUrl\": \"\\uZZZZ\"}}",
                        "{\"compilerOptions\": {\"baseUrl\": \"\\u00",
                        "{\"files\": [], \"references\": [{\"path\": \"../../outside\"}]}")) {
            Files.writeString(dir.resolve("tsconfig.json"), config);
            assertNull(new Resolve(Syntax.standard(), dir).module("a.ts", "lib/x"), config);
        }
    }

    @Test
    void aDefaultExportIsTheNameItNamesOrDeclares(@TempDir Path dir) throws Exception {
        Files.writeString(
                dir.resolve("http.ts"),
                "const http = axios.create({ baseURL: '/api' });\nexport default http;\n");
        Files.writeString(
                dir.resolve("fetch.ts"), "export default function apiFetch(url: string) {}\n");
        Files.writeString(dir.resolve("client.ts"), "export default class Client {}\n");
        Files.writeString(dir.resolve("anon.ts"), "export default axios.create();\n");
        Files.writeString(dir.resolve("list.ts"), "export default [];\n");
        Resolve r = new Resolve(Syntax.standard(), dir);
        assertEquals(new Resolve.Binding("http.ts", "http"), r.export("http.ts", "default"));
        assertEquals(new Resolve.Binding("fetch.ts", "apiFetch"), r.export("fetch.ts", "default"));
        assertEquals(new Resolve.Binding("client.ts", "Client"), r.export("client.ts", "default"));
        assertEquals(new Resolve.Binding("anon.ts", "default"), r.export("anon.ts", "default"));
        assertNull(r.export("list.ts", "default"));
    }

    @Test
    void aDefaultExportedInstanceAndWrapperSend(@TempDir Path dir) throws Exception {
        Files.writeString(
                dir.resolve("http.ts"),
                "const http = axios.create({ baseURL: '/api' });\nexport default http;\n");
        Files.writeString(
                dir.resolve("apiFetch.ts"),
                "export default function apiFetch(url: string) {\n  return fetch(url);\n}\n");
        Files.writeString(
                dir.resolve("orders.ts"),
                """
                import http from './http';
                import apiFetch from './apiFetch';
                export function load() {
                  http.get('/orders');
                  apiFetch('/users');
                }
                """);
        List<String> rows =
                WebIndex.build(
                                Syntax.standard(),
                                dir,
                                List.of("http.ts", "apiFetch.ts", "orders.ts"))
                        .requests()
                        .stream()
                        .map(q -> q.verb() + " " + q.url() + " " + q.file() + ":" + q.line())
                        .toList();
        assertEquals(List.of("GET /api/orders orders.ts:4", "GET /users orders.ts:5"), rows);
    }

    @Test
    void aConfigCutShortDeepInAChainIsReadAgainFromNearer(@TempDir Path dir) throws Exception {
        for (int i = 0; i < 10; i++) {
            Files.createDirectory(dir.resolve("c" + i));
            Files.writeString(
                    dir.resolve("c" + i + "/tsconfig.json"),
                    "{\"extends\": \"../c" + (i + 1) + "/tsconfig\"}");
        }
        Files.createDirectory(dir.resolve("c10"));
        Files.writeString(
                dir.resolve("c10/tsconfig.json"),
                "{\"compilerOptions\": {\"paths\": {\"@lib\": [\"lib\"]}}}");
        Files.writeString(dir.resolve("c10/lib.ts"), "");
        Resolve r = new Resolve(Syntax.standard(), dir);
        assertNull(r.module("c0/a.ts", "@lib"));
        assertEquals("c10/lib.ts", r.module("c5/a.ts", "@lib"));
    }

    @Test
    void configsThatExtendAndReferenceEachOtherAreEachRead(@TempDir Path dir) throws Exception {
        Files.writeString(
                dir.resolve("tsconfig.json"),
                "{\"references\": [{\"path\": \"./tsconfig.app.json\"},"
                        + " {\"path\": \"./tsconfig.app.json\"}]}");
        Files.writeString(
                dir.resolve("tsconfig.app.json"),
                "{\"extends\": \"./tsconfig.json\","
                        + " \"compilerOptions\": {\"paths\": {\"@lib\": [\"lib\"]}}}");
        Files.writeString(dir.resolve("lib.ts"), "");
        assertEquals("lib.ts", new Resolve(Syntax.standard(), dir).module("a.ts", "@lib"));
    }

    @Test
    void aConstantObjectIsReadThroughItsAssertions(@TempDir Path dir) throws Exception {
        Files.writeString(
                dir.resolve("api.ts"),
                """
                export const API = { users: '/api/users' } as const;
                export const MORE = ({ orders: '/api/orders' }) satisfies Record<string, string>;
                """);
        Files.writeString(
                dir.resolve("use.ts"),
                """
                import { API, MORE } from './api';
                export function load() {
                  fetch(API.users);
                  fetch(MORE.orders);
                }
                """);
        List<String> rows =
                WebIndex.build(Syntax.standard(), dir, List.of("api.ts", "use.ts"))
                        .requests()
                        .stream()
                        .map(q -> q.verb() + " " + q.url() + " " + q.file() + ":" + q.line())
                        .toList();
        assertEquals(List.of("GET /api/users use.ts:3", "GET /api/orders use.ts:4"), rows);
    }

    @Test
    void anObjectReturnedWithAnAssertionHoldsItsClasses(@TempDir Path dir) throws Exception {
        Files.writeString(
                dir.resolve("api.ts"),
                """
                export class Api {}
                export function make() { return { api: new Api() } as const; }
                const made = make();
                export const held = { in: { api: new Api() } as const } as const;
                """);
        Resolve r = new Resolve(Syntax.standard(), dir);
        Resolve.Binding api = new Resolve.Binding("api.ts", "Api");
        assertEquals(api, r.classAt("api.ts", "made", List.of("api")));
        assertEquals(api, r.classAt("api.ts", "held", List.of("in", "api")));
    }

    @Test
    void anNxWorkspaceStatesItsPathsInTheBaseConfig(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("apps/shop/src"));
        Files.createDirectories(dir.resolve("apps/own/src"));
        Files.createDirectories(dir.resolve("apps/bare/src"));
        Files.createDirectories(dir.resolve("libs"));
        Files.writeString(dir.resolve("libs/orders.ts"), "");
        Files.writeString(dir.resolve("libs/mine.ts"), "");
        Files.writeString(
                dir.resolve("tsconfig.base.json"),
                "{\"compilerOptions\": {\"baseUrl\": \".\","
                        + " \"paths\": {\"@shop/orders\": [\"libs/orders.ts\"]}}}");
        Files.writeString(
                dir.resolve("apps/shop/tsconfig.app.json"),
                "{\"extends\": \"../../tsconfig.base.json\"}");
        Files.writeString(
                dir.resolve("apps/own/tsconfig.json"), "{\"compilerOptions\": {\"strict\": true}}");
        Files.writeString(dir.resolve("apps/own/tsconfig.a.json"), "{}");
        Files.writeString(
                dir.resolve("apps/own/tsconfig.app.json"),
                "{\"compilerOptions\": {"
                        + " \"paths\": {\"@shop/orders\": [\"../../libs/mine.ts\"]}}}");
        Resolve r = new Resolve(Syntax.standard(), dir);
        assertEquals("libs/orders.ts", r.module("apps/shop/src/a.ts", "@shop/orders"));
        assertEquals("libs/mine.ts", r.module("apps/own/src/a.ts", "@shop/orders"));
        assertEquals("libs/orders.ts", r.module("apps/bare/src/a.ts", "@shop/orders"));
    }

    @Test
    void aConfigWithoutPathsKeepsTheOnesFurtherUpOut(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("app"));
        Files.writeString(dir.resolve("lib.ts"), "");
        Files.writeString(
                dir.resolve("tsconfig.base.json"),
                "{\"compilerOptions\": {\"paths\": {\"@lib\": [\"lib.ts\"]}}}");
        Files.writeString(dir.resolve("app/tsconfig.json"), "{}");
        assertNull(new Resolve(Syntax.standard(), dir).module("app/a.ts", "@lib"));
    }

    @Test
    void dotAndDotDotSpecifiersReachADirectoryIndex(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("src/sub"));
        Files.writeString(dir.resolve("src/index.ts"), "");
        Files.writeString(dir.resolve("src/sub/index.ts"), "");
        Files.writeString(dir.resolve("src/sub/a.ts"), "");
        Resolve r = new Resolve(Syntax.standard(), dir);
        assertEquals("src/sub/index.ts", r.module("src/sub/a.ts", "."));
        assertEquals("src/index.ts", r.module("src/sub/a.ts", ".."));
    }

    @Test
    void pathsPickTheLongestKeyAndAWildcardKeepsItsTail(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("src/old"));
        Files.createDirectories(dir.resolve("src/api/v2"));
        Files.createDirectories(dir.resolve("src/pages/home"));
        Files.createDirectories(dir.resolve("src/lib"));
        Files.writeString(dir.resolve("src/old/thing.ts"), "");
        Files.writeString(dir.resolve("src/api/v2/orders.ts"), "");
        Files.writeString(dir.resolve("src/pages/home/index.ts"), "");
        Files.writeString(dir.resolve("src/lib/thing.ts"), "");
        Files.writeString(
                dir.resolve("tsconfig.json"),
                """
                {"compilerOptions": {"baseUrl": ".", "paths": {
                  "@api/*": ["src/old/*"],
                  "@api/v2/*": ["src/api/v2/*"],
                  "@pages/*/index": ["src/pages/*/index"],
                  "@lib/*.js": ["src/lib/*.js"]
                }}}
                """);
        Resolve r = new Resolve(Syntax.standard(), dir);
        assertEquals("src/old/thing.ts", r.module("src/a.ts", "@api/thing"));
        assertEquals("src/api/v2/orders.ts", r.module("src/a.ts", "@api/v2/orders"));
        assertNull(r.module("src/a.ts", "@api"));
        assertNull(r.module("src/a.ts", "@nope/x"));
        assertEquals("src/pages/home/index.ts", r.module("src/a.ts", "@pages/home/index"));
        assertNull(r.module("src/a.ts", "@pages/home/other"));
        assertNull(r.module("src/a.ts", "@lib/thing"));
        assertEquals("src/lib/thing.ts", r.module("src/a.ts", "@lib/thing.js"));
    }

    @Test
    void aPackageOutputEntryFindsItsSourceFile(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("libs/shop"));
        Files.writeString(dir.resolve("libs/shop/index.ts"), "");
        Files.writeString(
                dir.resolve("libs/shop/package.json"),
                """
                {
                  "name": "shop",
                  "exports": {".": {"import": ["./dist/index.js"], "types": "./dist/index.d.ts"}},
                  "files": ["dist"]
                }
                """);
        Files.writeString(
                dir.resolve("tsconfig.json"),
                """
                {"compilerOptions": {"paths": {
                  "@shop": ["libs/shop/dist/index.js"],
                  "@bare/*": ["dist/*"]
                }}}
                """);
        Resolve r = new Resolve(Syntax.standard(), dir);
        assertEquals("libs/shop/index.ts", r.module("src/main.ts", "@shop"));
        assertNull(r.module("src/main.ts", "@bare/thing"));
    }

    @Test
    void anImportOfAFileThatIsNotCodeResolvesToNothing(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("src"));
        Files.writeString(dir.resolve("src/data.json"), "{}");
        Files.writeString(dir.resolve("src/legacy.cjs"), "module.exports = {};\n");
        Resolve r = new Resolve(Syntax.standard(), dir);
        assertNull(r.module("src/a.ts", "./data.json"));
        assertEquals("src/legacy.cjs", r.module("src/a.ts", "./legacy"));
        assertEquals("src/legacy.cjs", r.module("src/a.ts", "./legacy.cjs"));
    }

    @Test
    void aSharedPathLeadOfSeveralPartsPicksTheNearestFile() {
        Resolve r =
                new Resolve(
                        Syntax.standard(),
                        Path.of("nowhere"),
                        List.of("one/auth/session.ts", "two/auth/session.ts"));
        assertEquals("one/auth/session.ts", r.module("one/auth/app/page.ts", "../../auth/session"));
    }
}
