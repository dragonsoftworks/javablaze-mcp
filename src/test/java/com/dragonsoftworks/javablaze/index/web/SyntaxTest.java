package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.model.web.WebNode;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The parser boundary: each grammar reads its fixture file with no syntax error. */
class SyntaxTest {

    private static String read(String rel) throws Exception {
        Path root = Path.of(SyntaxTest.class.getResource("/fixtures").toURI());
        try {
            return Files.readString(root.resolve(rel));
        } catch (IOException e) {
            throw new IllegalStateException(rel, e);
        }
    }

    private static WebNode parse(String rel) throws Exception {
        Syntax syntax = Syntax.standard();
        WebNode root = syntax.parse(rel, read(rel));
        assertNotNull(root, rel);
        assertNull(syntax.off());
        return root;
    }

    private static boolean has(WebNode n, String kind) {
        return n.kind().equals(kind) || n.children().stream().anyMatch(c -> has(c, kind));
    }

    @Test
    void tsParses() throws Exception {
        WebNode root = parse("react-shop/src/api.ts");
        assertFalse(root.hasError());
        assertTrue(has(root, "call_expression"));
    }

    @Test
    void tsxParsesAJsxArrowFunction() throws Exception {
        WebNode root = parse("react-shop/src/App.tsx");
        assertFalse(root.hasError());
        assertTrue(has(root, "jsx_self_closing_element"));
        assertTrue(has(root, "template_string"));
    }

    @Test
    void jsParses() throws Exception {
        WebNode root = parse("react-shop/src/legacy.js");
        assertFalse(root.hasError());
        assertTrue(has(root, "string_fragment"));
    }

    @Test
    void htmlParsesAngularAttributes() throws Exception {
        WebNode root = parse("angular-shop/src/app/orders.component.html");
        assertFalse(root.hasError());
        assertTrue(has(root, "attribute_name"));
    }

    @Test
    void spansAreFileLinesAndLeafText() throws Exception {
        WebNode root = Syntax.standard().parse("a.ts", "const a = 1;\nconst é = 'ü';\n");
        WebNode second = root.children().get(1);
        assertEquals(2, second.line());
        assertTrue(has(second, "string_fragment"));
        assertEquals("ü", find(second, "string_fragment").text());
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
    void aBrokenFileShowsTheError() {
        assertTrue(Syntax.standard().parse("a.ts", "const = = (").hasError());
    }

    @Test
    void aFileThatIsNotWebIsNotParsed() {
        assertNull(Syntax.standard().parse("A.java", "class A {}"));
    }

    @Test
    void aMissingNativeTurnsTheFrontendOffOnce() {
        Syntax syntax =
                new Syntax(lang -> {
                    throw new UnsatisfiedLinkError("no native");
                });
        assertNull(syntax.parse("a.ts", "const a = 1;"));
        assertTrue(syntax.off().startsWith("no native for "));
        assertNull(syntax.parse("b.ts", "const b = 1;"));
    }
}
