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
}
