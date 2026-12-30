package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.model.web.Request;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Interceptors that recognise an absolute URL by a literal regex. */
class InterceptorHostCheckTest {

    @TempDir Path root;

    private void write(String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static String text(Request r) {
        return r.verb() + " " + r.url() + " " + r.file() + ":" + r.line() + " " + r.function();
    }

    private List<String> intercepted(String interceptor) throws Exception {
        write("src/main.ts", "bootstrapApplication(App, config);\n");
        write("src/urls.ts", "export const ABSOLUTE = /^https?:\\/\\//;\n");
        write("src/prefix.ts", interceptor);
        write(
                "src/config.ts",
                """
                import { prefix } from './prefix';
                export const config = { providers: [provideHttpClient(withInterceptors([prefix]))] };
                """);
        write(
                "src/service.ts",
                """
                import { HttpClient } from '@angular/common/http';
                export class S {
                  private http = inject(HttpClient);
                  load() { return this.http.get('/orders'); }
                }
                """);
        return WebIndex.build(
                        Syntax.standard(),
                        root,
                        List.of(
                                "src/main.ts",
                                "src/urls.ts",
                                "src/prefix.ts",
                                "src/config.ts",
                                "src/service.ts"))
                .requests()
                .stream()
                .map(InterceptorHostCheckTest::text)
                .toList();
    }

    @Test
    void aHostRegexByTestMatchOrSearchPutsThePrefix() throws Exception {
        for (String plain :
                List.of(
                        """
                        export const prefix = (req, next) => {
                          if (/^https?:\\/\\//.test(req.url)) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          if (req.url.match(/^https?:\\/\\//) !== null) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          if (req.url.search(/^https?:\\/\\//) !== -1) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          if (req.url.search(/^https?:\\/\\//) === 0) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          const absolute = /^https?:\\/\\//;
                          if (absolute.test(req.url)) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """,
                        """
                        const ABSOLUTE = /^https?:\\/\\//;
                        export const prefix = (req, next) => {
                          if (ABSOLUTE.test(req.url)) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """,
                        """
                        import { ABSOLUTE } from './urls';
                        export const prefix = (req, next) => {
                          if (ABSOLUTE.test(req.url)) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """,
                        """
                        export const prefix = (req, next) => {
                          if (/^\\/\\//.test(req.url)) return next(req);
                          return next(req.clone({ url: '/api' + req.url }));
                        };
                        """)) {
            assertEquals(
                    List.of("GET /api/orders src/service.ts:4 load"), intercepted(plain), plain);
        }
    }

    @Test
    void aRegexThatTestsAPathIsNoHostCheck() throws Exception {
        String plain =
                """
                export const prefix = (req, next) => {
                  if (/^\\/api\\//.test(req.url)) return next(req);
                  return next(req.clone({ url: '/api' + req.url }));
                };
                """;
        assertEquals(List.of("GET /orders src/service.ts:4 load"), intercepted(plain));
    }

    private List<String> passing(String condition) throws Exception {
        return intercepted(
                "export const prefix = (req, next) => {\n"
                        + "  if ("
                        + condition
                        + ") return next(req);\n"
                        + "  return next(req.clone({ url: '/api' + req.url }));\n"
                        + "};\n");
    }

    @Test
    void aTestThatOnlyAHostPassesIsAHostCheck() throws Exception {
        for (String condition :
                List.of(
                        "/^(?:[a-z][a-z0-9+.-]*:)?\\/\\//i.test(req.url)",
                        "/^(http|https):/.test(req.url) || req.url.startsWith('//')",
                        "/^HTTPS?:/i.test(req.url) === true",
                        "/^https:\\/\\/cdn\\.shop\\.gr/.test(req.url)",
                        "req.url.startsWith('https://cdn.shop.gr')",
                        "req.url.startsWith('http') && !req.url.includes('/orders')",
                        "req.url.indexOf('://') > -1",
                        "req.url.indexOf('http') === 0",
                        "req.url.includes('://')",
                        "!(req.url.match(/^https?:/) === null)")) {
            assertEquals(
                    List.of("GET /api/orders src/service.ts:4 load"),
                    passing(condition),
                    condition);
        }
    }

    @Test
    void aTestThatAPathMayPassIsNoHostCheck() throws Exception {
        for (String condition :
                List.of(
                        "/^(https?:)?\\//.test(req.url)",
                        "/^(https?:|\\/assets)/.test(req.url)",
                        "!/^https?:/.test(req.url)",
                        "req.url.search(/^https?:/)",
                        "req.url.search(/^https?:/) === -1",
                        "req.url.startsWith('/users')",
                        "req.url.startsWith('http') || skip(req)",
                        "/users/.test(req.url)",
                        "/^[/.test(req.url)")) {
            assertEquals(
                    List.of("GET /orders src/service.ts:4 load"), passing(condition), condition);
        }
    }
}
