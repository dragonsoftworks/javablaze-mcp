package com.dragonsoftworks.javablaze.rules.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.dragonsoftworks.javablaze.index.web.Syntax;
import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

/** Folding a web expression to its string, or to nothing. */
class FoldTest {

    private static final Fold.Scope SCOPE = new Names();

    /** Knows {@code API}, an empty {@code NUM} and {@code C.ORDERS}. */
    private static final class Names implements Fold.Scope {
        @Override
        public String value(String name) {
            return Map.of("API", "/api", "NUM", "").get(name);
        }

        @Override
        public String member(String object, String property) {
            return "C".equals(object) && "ORDERS".equals(property) ? "/orders" : null;
        }
    }

    /** The initialiser of {@code const x = <expr>;}. */
    private static String fold(String expr) {
        return fold(expr, SCOPE);
    }

    private static String fold(String expr, Fold.Scope scope) {
        List<Map<String, WebNode>> rows =
                Syntax.standard()
                        .query(
                                "a.ts",
                                "const x = " + expr + ";",
                                "(variable_declarator value: (_) @v)");
        return Fold.fold(rows.get(0).get("v"), scope);
    }

    @Test
    void stringsFoldWithEscapes() {
        assertEquals("/a b", fold("'/a b'"));
        assertEquals("a\nb\"", fold("\"a\\nb\\\"\""));
        assertEquals("é", fold("'\\u00e9'"));
        assertEquals("", fold("''"));
        assertEquals("/a/b?q=$1", fold("'\\/a\\x2fb?q=\\$1'"));
        assertEquals("a\tb\r\\", fold("'a\\tb\\r\\\\'"));
    }

    @Test
    void plusFolds() {
        assertEquals("/api/orders", fold("API + '/orders'"));
        assertEquals("/a/b/c", fold("'/a' + '/b' + '/c'"));
        assertEquals("/api/x", fold("(API + '/x') as string"));
    }

    @Test
    void templatesFold() {
        assertEquals("/api/orders/7", fold("`${API}/orders/${'7'}`"));
        assertEquals("/plain", fold("`/plain`"));
        assertEquals("/api/orders", fold("`${API}/orders`"));
    }

    @Test
    void membersGoThroughTheScope() {
        assertEquals("/orders", fold("C.ORDERS"));
        assertNull(fold("C.OTHER"));
    }

    @Test
    void aPartThatCannotBeReadMakesTheWholeNull() {
        assertNull(fold("API + id"));
        assertNull(fold("`${API}/orders/${id}`"));
        assertNull(fold("API + f()"));
        assertNull(fold("`${API}/${'a' + other}`"));
        assertNull(fold("123"));
        assertNull(fold("'a' + 1"));
        assertNull(fold("'\\q'"));
    }

    @Test
    void aScopeThatKnowsNothingFoldsLiteralsOnly() {
        assertEquals("/a/b", fold("'/a' + '/b'", Fold.Scope.NONE));
        assertNull(fold("API", Fold.Scope.NONE));
    }

    @Test
    void anItemOfAnArrayFolds() {
        assertEquals("/b", fold("['/a', /* two */ '/b'][1]"));
        assertNull(fold("['/a', '/b'][2]"));
        assertNull(fold("['/a', '/b'][i]"));
    }

    @Test
    void stringArrayAndUrlLiteralsFold() {
        assertEquals("/api/v1/join-arr", fold("['', 'api', 'v1', 'join-arr'].join('/')"));
        assertEquals("/api/v1/concat-str", fold("'/api/v1'.concat('/concat-str')"));
        assertEquals("/api", fold("'/api/'.replace(/\\/$/, '')"));
        assertEquals("v1", fold("'/v1'.replace(/^\\//, '')"));
        assertEquals("/v2/v1", fold("'/api/v1'.replace('/api', '/v2')"));
        assertEquals(
                "/api/v1/url-ctor",
                fold("new URL('/api/v1/url-ctor', 'http://localhost').pathname"));
        assertEquals(
                "http://localhost/api/v1/url-ctor",
                fold("new URL('/api/v1/url-ctor', 'http://localhost').href"));
        assertEquals(
                "http://localhost/api/v1/url-ctor",
                fold("new URL('/api/v1/url-ctor', 'http://localhost').toString()"));
        assertEquals(
                "http://localhost/api/v1/url-ctor",
                fold("new URL('/api/v1/url-ctor', 'http://localhost')"));
    }
}
