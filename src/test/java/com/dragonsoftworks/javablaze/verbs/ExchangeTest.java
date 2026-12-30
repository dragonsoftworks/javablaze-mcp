package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** RestClient exchange and WebClient exchangeToMono/Flux keep the body type of their lambdas. */
class ExchangeTest {

    private static Grammar project(Path root, String source) throws Exception {
        Fixtures.write(root, "src/main/java/app/C.java", source);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void theSampleExchangeAndRetrieveKeepTheQuoteType(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import org.springframework.web.client.RestClient;
                record Quote(int price) {}
                class QuoteClient {
                    private final RestClient rest; QuoteClient(RestClient rest) { this.rest = rest; }
                    int exchanged() { return rest.get().uri("/q").exchange((request, response) -> response.bodyTo(Quote.class)).price(); }
                    int retrieved() { return rest.get().uri("/q").retrieve().body(Quote.class).price(); }
                }
                """;
        Grammar g = project(root, source);
        String out = FlatRows.of(g.answer("used_by Quote.price"));
        assertTrue(out.contains("QuoteClient.exchanged"), out);
        assertTrue(out.contains("QuoteClient.retrieved"), out);
    }

    @Test
    void blockLambdaAndWebClientExchangesKeepTheType(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import java.util.List;
                import org.springframework.web.client.RestClient;
                import org.springframework.web.reactive.function.client.WebClient;
                record Quote(int price) {}
                class QuoteClient {
                    RestClient rest; WebClient web;
                    int block() {
                        return rest.get().uri("/q").exchange((request, response) -> {
                            Quote q = response.bodyTo(Quote.class);
                            return q;
                        }).price();
                    }
                    int mono() {
                        return web.get().uri("/q").exchangeToMono(r -> r.bodyToMono(Quote.class)).block().price();
                    }
                    void flux() {
                        web.get().uri("/q").exchangeToFlux(r -> r.bodyToFlux(Quote.class)).subscribe(q -> q.price());
                    }
                    List<Quote> list() {
                        return web.get().uri("/q").exchangeToFlux(r -> r.bodyToFlux(Quote.class)).collectList().block();
                    }
                }
                """;
        Grammar g = project(root, source);
        String out = FlatRows.of(g.answer("used_by Quote.price"));
        assertTrue(out.contains("QuoteClient.block"), out);
        assertTrue(out.contains("QuoteClient.mono"), out);
        assertTrue(out.contains("QuoteClient.flux"), out);
    }
}
