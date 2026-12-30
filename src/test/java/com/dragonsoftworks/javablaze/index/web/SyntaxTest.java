package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The parser boundary: each grammar answers a query over its fixture file. */
class SyntaxTest {

    private static String read(String rel) throws Exception {
        Path root = Path.of(SyntaxTest.class.getResource("/fixtures").toURI());
        try {
            return Files.readString(root.resolve(rel));
        } catch (IOException e) {
            throw new IllegalStateException(rel, e);
        }
    }

    private static final String ALL = "(_) @n";

    /** Every named node under the root, found by a catch-all query on the top level. */
    private static List<WebNode> top(String rel, String pattern) throws Exception {
        Syntax syntax = Syntax.standard();
        List<WebNode> out = new ArrayList<>();
        for (Map<String, WebNode> m : syntax.query(rel, read(rel), pattern)) {
            out.add(m.get("n"));
        }
        assertNull(syntax.off());
        return out;
    }

    private static boolean has(WebNode n, String kind) {
        return n.kind().equals(kind) || n.children().stream().anyMatch(c -> has(c, kind));
    }

    private static boolean any(List<WebNode> nodes, String kind) {
        return nodes.stream().anyMatch(n -> has(n, kind));
    }

    @Test
    void tsQueryCapturesCalls() throws Exception {
        List<WebNode> calls = top("react-shop/src/api.ts", "(call_expression) @n");
        assertFalse(calls.isEmpty());
        assertFalse(calls.get(0).hasError());
    }

    @Test
    void tsxParsesAJsxArrowFunction() throws Exception {
        List<WebNode> jsx = top("react-shop/src/App.tsx", "(jsx_self_closing_element) @n");
        assertFalse(jsx.isEmpty());
        assertTrue(any(top("react-shop/src/App.tsx", "(template_string) @n"), "template_string"));
        assertFalse(any(top("react-shop/src/App.tsx", "(ERROR) @n"), "ERROR"));
    }

    @Test
    void jsQuery() throws Exception {
        assertTrue(any(top("react-shop/src/legacy.js", "(string) @n"), "string_fragment"));
    }

    @Test
    void htmlQueryReadsAngularAttributes() throws Exception {
        assertTrue(
                any(
                        top("angular-shop/src/app/orders.component.html", "(attribute) @n"),
                        "attribute_name"));
    }

    @Test
    void onlyCapturesAreConvertedWithFileLinesAndLeafText() {
        List<Map<String, WebNode>> rows =
                Syntax.standard().query("a.ts", "const a = 1;\nconst é = 'ü';\n", "(string) @n");
        assertEquals(1, rows.size());
        WebNode str = rows.get(0).get("n");
        assertEquals(2, str.line());
        assertEquals("ü", find(str, "string_fragment").text());
    }

    private static WebNode find(WebNode n, String kind) {
        if (n.kind().equals(kind)) {
            return n;
        }
        for (WebNode c : n.children()) {
            WebNode f = find(c, kind);
            if (f != null) {
                return f;
            }
        }
        return null;
    }

    @Test
    void aBrokenFileStillAnswersAndShowsTheError() {
        List<Map<String, WebNode>> rows =
                Syntax.standard().query("a.ts", "const = = (", "(ERROR) @n");
        assertFalse(rows.isEmpty());
        assertTrue(rows.get(0).get("n").hasError());
    }

    @Test
    void aQueryThatDoesNotCompileGivesNothing() {
        assertTrue(Syntax.standard().query("a.ts", "const a = 1;", "(no_such_kind) @n").isEmpty());
    }

    @Test
    void aFileThatIsNotWebIsNotParsed() {
        assertTrue(Syntax.standard().query("A.java", "class A {}", ALL).isEmpty());
    }

    private static final class NoopVisitor implements Syntax.Visitor {
        @Override
        public void open(
                String kind,
                String field,
                boolean named,
                int start,
                int end,
                int line,
                String text) {
            // no nodes are walked
        }

        @Override
        public void close() {
            // no nodes are walked
        }
    }

    @Test
    void aMissingNativeTurnsAWalkOff() {
        Syntax syntax =
                new Syntax(lang -> {
                    throw new UnsatisfiedLinkError("no native");
                });
        assertFalse(syntax.walk("a.ts", "const a = 1;", new NoopVisitor()));
        assertTrue(syntax.off().startsWith("no native for "));
    }

    @Test
    void aMissingNativeTurnsTheFrontendOffOnce() {
        Syntax syntax =
                new Syntax(lang -> {
                    throw new UnsatisfiedLinkError("no native");
                });
        assertTrue(syntax.query("a.ts", "const a = 1;", ALL).isEmpty());
        assertTrue(syntax.off().startsWith("no native for "));
        assertTrue(syntax.query("b.ts", "const b = 1;", ALL).isEmpty());
    }
}
