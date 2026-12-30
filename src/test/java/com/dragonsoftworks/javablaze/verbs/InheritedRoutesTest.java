package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Routes an abstract controller hands to the controllers that extend it. */
class InheritedRoutesTest {

    private static final String WEB =
            "package p; import org.springframework.web.bind.annotation.*; ";

    @Test
    void anOverloadDoesNotOverrideTheInheritedRoute(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                WEB
                        + "public abstract class Base { @GetMapping(\"/find\") public abstract"
                        + " String find(); }");
        Fixtures.write(
                root,
                "p/Sub.java",
                WEB
                        + "@RestController @RequestMapping(\"/sub\") class Sub extends Base {\n"
                        + "  public String find(int id) { return null; }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = g.answer("entry_points routes");
        assertTrue(out.contains("GET /sub/find"), out);
    }

    @Test
    void eachConcreteControllerServesTheRoutesItDoesNotOverride(@TempDir Path root)
            throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                WEB
                        + "public abstract class Base { @GetMapping public String all() { return"
                        + " x(); } @PutMapping(\"/items/{id}\") public void put() {} String x() {"
                        + " return null; } }");
        Fixtures.write(
                root,
                "p/Logos.java",
                WEB
                        + "@RestController @RequestMapping(\"/api/logos\") class Logos extends Base"
                        + " {}");
        Fixtures.write(
                root,
                "p/Teams.java",
                WEB
                        + "@RestController @RequestMapping(\"/api/teams\") class Teams extends Base"
                        + " { @Override @GetMapping(\"/every\") public String all() { return null;"
                        + " } }");
        Fixtures.write(
                root,
                "p/Lone.java",
                WEB
                        + "@RequestMapping(\"/lone\") abstract class Lone { @GetMapping void one()"
                        + " {} }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = FlatRows.of(g.answer("entry_points routes"));
        assertTrue(out.contains("routes (5)"), out);
        assertTrue(out.contains("p/Base.java:1  GET /api/logos -> Base.all"), out);
        assertTrue(out.contains("PUT /api/logos/items/{id} -> Base.put"), out);
        assertTrue(out.contains("PUT /api/teams/items/{id} -> Base.put"), out);
        assertTrue(out.contains("GET /api/teams/every -> Teams.all"), out);
        assertTrue(out.contains("GET /lone -> Lone.one"), out);
        assertFalse(out.contains("GET / ->"), out);
        assertTrue(FlatRows.of(g.answer("calls GET /api/logos")).contains("Base.x()"));
    }
}
