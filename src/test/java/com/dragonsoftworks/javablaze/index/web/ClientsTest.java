package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** The clients a project makes once and calls elsewhere: exported instances, factories of calls. */
class ClientsTest {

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
}
